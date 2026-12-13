import Foundation
import Darwin
import IOKit
import IOKit.ps
import CMacSys

/// Reads the Mac's counters and sensors once per interval and keeps the latest snapshot serialized
/// (with and without the full sensor list) for the WebSocket clients.
final class Sampler {
    private let cfg: Config
    private let ping: PingMonitor
    private let procs = ProcessMonitor()
    private let temps = TempSensors()
    private let smc = SMC()
    let visuals: Visuals
    private let lock = NSLock()
    private var version = 0
    private var plain = Data("{}".utf8)
    private var full = Data("{}".utf8)
    var intervalMs = 1000

    private var prevTicks: [[UInt32]] = []
    private var prevNet: (rx: UInt64, tx: UInt64, at: TimeInterval)?
    private var netRaw: [String: (UInt32, UInt32)] = [:]
    private var netTotal: (UInt64, UInt64) = (0, 0)
    private var prevDisk: (r: UInt64, w: UInt64, at: TimeInterval)?
    /// SMC temperature keys of this model, listed once (which exist differs between every Mac).
    private var smcTemps: [String] = []
    private var minMax: [String: (min: Double, max: Double)] = [:]

    init(cfg: Config, visuals: Visuals) {
        self.cfg = cfg
        self.visuals = visuals
        ping = PingMonitor(host: cfg.pingTarget)
        let t = Thread { [weak self] in self?.loop() }
        t.name = "sampler"
        t.start()
    }

    /// (version, snapshot, snapshot with every sensor)
    func latest() -> (Int, Data, Data) {
        lock.lock(); defer { lock.unlock() }
        return (version, plain, full)
    }

    private func loop() {
        discoverSmc()
        while true {
            let start = Date()
            autoreleasepool { sample() }
            let wait = Double(intervalMs) / 1000 - Date().timeIntervalSince(start)
            if wait > 0 { Thread.sleep(forTimeInterval: wait) }
        }
    }

    private func discoverSmc() {
        guard mt_smc_open() == 0 else { return }
        var key = [CChar](repeating: 0, count: 5), type = [CChar](repeating: 0, count: 5)
        for i in 0..<Int(mt_smc_key_count()) {
            guard mt_smc_key_at(Int32(i), &key, &type) == 0 else { continue }
            let k = String(cString: key)
            var v = 0.0
            if k.hasPrefix("T"), mt_smc_read(k, &v) == 0, v > 5, v < 130 { smcTemps.append(k) }
        }
        Log.write("smc: \(smcTemps.count) temperature keys")
    }

    private func sample() {
        let hid = temps.read()
        // Apple Silicon clocks and power (libIOReport); on macOS 27 / M3 only the GPU's energy counts
        var pw = mt_power_t()
        let havePower = mt_power(&pw) == 0
        var smcT: [String: Double] = [:]
        for k in smcTemps {
            var v = 0.0
            if mt_smc_read(k, &v) == 0, v > 5, v < 130 { smcT[k] = v }
        }
        let fans = smc.fans()
        let (cores, total) = cpuLoad()
        let (cpuTemp, coreTemps) = cpuTemps(hid)
        let top = procs.top(8)

        var snap: [String: Any] = [
            "t": "snap",
            "ts": Int(Date().timeIntervalSince1970 * 1000),
            "sys": [
                "host": cfg.name, "os": Sampler.osName, "uptime": uptime(),
                "procs": procs.count, "threads": procs.threads, "admin": true,
            ] as [String: Any],
        ]
        var cpu: [String: Any] = ["name": Sampler.cpuName, "cores": cores, "coreTemps": coreTemps]
        if let total = total { cpu["load"] = r1(total) }
        if let t = cpuTemp { cpu["temp"] = r1(t) }
        if havePower && pw.cpu_mhz > 0 { cpu["clock"] = pw.cpu_mhz.rounded() }
        if havePower && pw.cpu_w >= 0 { cpu["power"] = r2(pw.cpu_w) }
        snap["cpu"] = cpu
        if var g = gpu(hid) {
            if havePower && pw.gpu_w >= 0 { g["power"] = r2(pw.gpu_w) }
            snap["gpus"] = [g]
        }
        if let ram = ram() { snap["ram"] = ram }
        let vols = volumes()
        var dks = disks(hid)
        if let root = vols.first, let u = root["used"] as? Int, let t = root["total"] as? Int, t > 0, !dks.isEmpty {
            dks[0]["usedPct"] = r1(100 * Double(u) / Double(t))
        }
        snap["disks"] = dks
        snap["volumes"] = vols
        snap["net"] = net()
        snap["fans"] = fans.map { ["name": $0.name, "rpm": $0.rpm.rounded()] }
        if let b = battery() { snap["battery"] = b }
        snap["top"] = top.map { ["name": $0.name, "cpu": $0.cpu, "mem": $0.mem] }
        let (wall, fg) = visuals.current()
        if let wall = wall { snap["wall"] = wall }
        if let fg = fg { snap["fg"] = fg }

        let p = (try? JSONSerialization.data(withJSONObject: snap)) ?? Data("{}".utf8)
        var sensors: [[String: Any]] = hid.map { ["hw": $0.group, "type": "Temperature", "name": $0.name, "value": r1($0.value)] }
        sensors += fans.map { ["hw": "SMC", "type": "Fan", "name": $0.name, "value": $0.rpm.rounded()] }
        sensors += cores.enumerated().map { ["hw": Sampler.cpuName, "type": "Load", "name": "CPU Core #\($0.offset + 1)", "value": $0.element] }
        sensors += extraSensors(snap, pw: havePower ? pw : nil, smc: smcT)
        for i in sensors.indices {
            guard let v = sensors[i]["value"] as? Double else { continue }
            let key = "\(sensors[i]["hw"] ?? "")|\(sensors[i]["type"] ?? "")|\(sensors[i]["name"] ?? "")"
            let mm = minMax[key].map { (min($0.min, v), max($0.max, v)) } ?? (v, v)
            minMax[key] = mm
            sensors[i]["min"] = mm.0
            sensors[i]["max"] = mm.1
        }
        snap["sensors"] = sensors
        let f = (try? JSONSerialization.data(withJSONObject: snap)) ?? p

        lock.lock()
        plain = p; full = f; version += 1
        lock.unlock()
    }

    private func r1(_ v: Double) -> Double { (v * 10).rounded() / 10 }
    private func r2(_ v: Double) -> Double { (v * 100).rounded() / 100 }

    /// Sensors besides HID temperatures, fans and core loads: what the phone's sensor list shows on Windows too.
    private func extraSensors(_ snap: [String: Any], pw: mt_power_t?, smc: [String: Double]) -> [[String: Any]] {
        var out: [[String: Any]] = []
        func add(_ hw: String, _ type: String, _ name: String, _ v: Double?) {
            if let v, v.isFinite { out.append(["hw": hw, "type": type, "name": name, "value": r2(v)]) }
        }
        let cpu = snap["cpu"] as? [String: Any]
        add(Sampler.cpuName, "Load", "CPU Total", cpu?["load"] as? Double)
        add(Sampler.cpuName, "Temperature", "CPU", cpu?["temp"] as? Double)
        if let pw {
            if pw.ecpu_mhz > 0 { add(Sampler.cpuName, "Clock", "E-cores", pw.ecpu_mhz) }
            if pw.pcpu_mhz > 0 { add(Sampler.cpuName, "Clock", "P-cores", pw.pcpu_mhz) }
            if pw.cpu_w >= 0 { add(Sampler.cpuName, "Power", "CPU Package", pw.cpu_w) }
            if pw.ane_w >= 0 { add(Sampler.cpuName, "Power", "Neural Engine", pw.ane_w) }
            if pw.dram_w >= 0 { add(Sampler.cpuName, "Power", "DRAM", pw.dram_w) }
        }
        if let g = (snap["gpus"] as? [[String: Any]])?.first {
            let n = g["name"] as? String ?? "GPU"
            add(n, "Load", "GPU Core", g["load"] as? Double)
            add(n, "Power", "GPU", g["power"] as? Double)
            add(n, "SmallData", "GPU Memory Used", g["memUsed"] as? Double)
        }
        if let ram = snap["ram"] as? [String: Any], let u = ram["used"] as? UInt64, let t = ram["total"] as? UInt64 {
            add("Memory", "Load", "Memory", ram["load"] as? Double)
            add("Memory", "Data", "Memory Used", Double(u) / 1_073_741_824)
            add("Memory", "Data", "Memory Available", Double(t > u ? t - u : 0) / 1_073_741_824)
        }
        for d in snap["disks"] as? [[String: Any]] ?? [] {
            let n = d["name"] as? String ?? "SSD"
            add(n, "Throughput", "Read Rate", d["read"] as? Double)
            add(n, "Throughput", "Write Rate", d["write"] as? Double)
            add(n, "Load", "Used Space", d["usedPct"] as? Double)
        }
        if let net = snap["net"] as? [String: Any] {
            add("Network", "Throughput", "Download Speed", net["down"] as? Double)
            add("Network", "Throughput", "Upload Speed", net["up"] as? Double)
        }
        if let b = snap["battery"] as? [String: Any] {
            add("Battery", "Level", "Charge Level", b["percent"] as? Double)
            add("Battery", "Power", "Charge/Discharge Rate", b["rate"] as? Double)
        }
        var pstr = 0.0
        if mt_smc_read("PSTR", &pstr) == 0, pstr > 0, pstr < 1000 { add("SMC", "Power", "System Total", pstr) }
        for k in smc.keys.sorted() { add("SMC", "Temperature", k, smc[k]) }
        return out
    }

    /* ---------------- CPU ---------------- */

    static let cpuName: String = sysctlString("machdep.cpu.brand_string") ?? "Mac CPU"

    private func cpuLoad() -> ([Double], Double?) {
        var n: natural_t = 0
        var info: processor_info_array_t?
        var count: mach_msg_type_number_t = 0
        guard host_processor_info(mach_host_self(), PROCESSOR_CPU_LOAD_INFO, &n, &info, &count) == KERN_SUCCESS,
              let info = info else { return ([], nil) }
        defer { vm_deallocate(mach_task_self_, vm_address_t(bitPattern: info), vm_size_t(Int(count) * MemoryLayout<integer_t>.stride)) }
        var ticks: [[UInt32]] = []
        for i in 0..<Int(n) {
            let b = Int(CPU_STATE_MAX) * i
            ticks.append([
                UInt32(bitPattern: info[b + Int(CPU_STATE_USER)]), UInt32(bitPattern: info[b + Int(CPU_STATE_SYSTEM)]),
                UInt32(bitPattern: info[b + Int(CPU_STATE_NICE)]), UInt32(bitPattern: info[b + Int(CPU_STATE_IDLE)]),
            ])
        }
        defer { prevTicks = ticks }
        guard prevTicks.count == ticks.count else { return ([], nil) }
        var loads: [Double] = []
        var busyAll: UInt64 = 0, totalAll: UInt64 = 0
        for (a, b) in zip(prevTicks, ticks) {
            let d = (0..<4).map { UInt64(b[$0] &- a[$0]) }
            let busy = d[0] + d[1] + d[2], total = busy + d[3]
            busyAll += busy; totalAll += total
            loads.append(total == 0 ? 0 : r1(100 * Double(busy) / Double(total)))
        }
        return (loads, totalAll == 0 ? nil : 100 * Double(busyAll) / Double(totalAll))
    }

    /// Apple Silicon: the hottest of the CPU die sensors; Intel Macs: the SMC's CPU proximity sensor.
    private func cpuTemps(_ hid: [TempSensors.Reading]) -> (Double?, [Double]) {
        let cpu = hid.filter { $0.group == "CPU" }
        if !cpu.isEmpty { return (cpu.map { $0.value }.max(), cpu.map { r1($0.value) }) }
        return (smc.cpuTemp(), [])
    }

    /* ---------------- GPU ---------------- */

    private func gpu(_ hid: [TempSensors.Reading]) -> [String: Any]? {
        var result: [String: Any]?
        var it: io_iterator_t = 0
        guard IOServiceGetMatchingServices(kIOMainPortDefault, IOServiceMatching("IOAccelerator"), &it) == KERN_SUCCESS else { return nil }
        defer { IOObjectRelease(it) }
        while case let s = IOIteratorNext(it), s != 0 {
            defer { IOObjectRelease(s) }
            guard result == nil,
                  let stats = IORegistryEntryCreateCFProperty(s, "PerformanceStatistics" as CFString, kCFAllocatorDefault, 0)?
                    .takeRetainedValue() as? [String: Any] else { continue }
            var g: [String: Any] = ["name": (ioString(s, "model") ?? Sampler.cpuName + " GPU")]
            if let u = stats["Device Utilization %"] as? Int { g["load"] = Double(u) }
            else if let u = stats["GPU Activity(%)"] as? Int { g["load"] = Double(u) }
            if let m = stats["In use system memory"] as? Int { g["memUsed"] = (Double(m) / 1_048_576).rounded() }
            else if let m = stats["vramUsedBytes"] as? Int { g["memUsed"] = (Double(m) / 1_048_576).rounded() }
            let t = hid.filter { $0.group == "GPU" }.map { $0.value }.max()
            if let t = t { g["temp"] = r1(t) }
            result = g
        }
        return result
    }

    /* ---------------- RAM ---------------- */

    /// "Memory used" the way Activity Monitor counts it: app memory + wired + compressed.
    private func ram() -> [String: Any]? {
        var stats = vm_statistics64()
        var count = mach_msg_type_number_t(MemoryLayout<vm_statistics64_data_t>.size / MemoryLayout<integer_t>.size)
        let r = withUnsafeMutablePointer(to: &stats) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { host_statistics64(mach_host_self(), HOST_VM_INFO64, $0, &count) }
        }
        guard r == KERN_SUCCESS else { return nil }
        var pageSize: vm_size_t = 0
        host_page_size(mach_host_self(), &pageSize)
        let page = UInt64(pageSize)
        let app = UInt64(stats.internal_page_count) - UInt64(min(stats.purgeable_count, stats.internal_page_count))
        let used = (app + UInt64(stats.wire_count) + UInt64(stats.compressor_page_count)) * page
        let total = ProcessInfo.processInfo.physicalMemory
        return ["used": used, "total": total, "load": r1(100 * Double(used) / Double(total))]
    }

    /* ---------------- disks ---------------- */

    /// Total read/write of the internal drives (IOBlockStorageDriver statistics), named after the SSD.
    private func disks(_ hid: [TempSensors.Reading]) -> [[String: Any]] {
        var it: io_iterator_t = 0
        guard IOServiceGetMatchingServices(kIOMainPortDefault, IOServiceMatching("IOBlockStorageDriver"), &it) == KERN_SUCCESS else { return [] }
        defer { IOObjectRelease(it) }
        var rd: UInt64 = 0, wr: UInt64 = 0
        var name: String?
        while case let s = IOIteratorNext(it), s != 0 {
            defer { IOObjectRelease(s) }
            if let st = IORegistryEntryCreateCFProperty(s, "Statistics" as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue() as? [String: Any] {
                rd += (st["Bytes (Read)"] as? UInt64) ?? UInt64((st["Bytes (Read)"] as? Int) ?? 0)
                wr += (st["Bytes (Write)"] as? UInt64) ?? UInt64((st["Bytes (Write)"] as? Int) ?? 0)
            }
            if name == nil {
                var parent: io_registry_entry_t = 0
                if IORegistryEntryGetParentEntry(s, kIOServicePlane, &parent) == KERN_SUCCESS {
                    if let dc = IORegistryEntryCreateCFProperty(parent, "Device Characteristics" as CFString, kCFAllocatorDefault, 0)?
                        .takeRetainedValue() as? [String: Any], let p = dc["Product Name"] as? String {
                        name = p.trimmingCharacters(in: .whitespaces)
                    }
                    IOObjectRelease(parent)
                }
            }
        }
        let now = Date().timeIntervalSince1970
        var read = 0.0, write = 0.0
        if let p = prevDisk, now > p.at, rd >= p.r, wr >= p.w {
            read = Double(rd - p.r) / (now - p.at)
            write = Double(wr - p.w) / (now - p.at)
        }
        prevDisk = (rd, wr, now)
        var d: [String: Any] = ["name": name ?? "SSD", "read": read.rounded(), "write": write.rounded()]
        if let t = hid.filter({ $0.group == "SSD" }).map({ $0.value }).max() { d["temp"] = r1(t) }
        return [d]
    }

    private func volumes() -> [[String: Any]] {
        let keys: [URLResourceKey] = [.volumeLocalizedNameKey, .volumeTotalCapacityKey, .volumeAvailableCapacityForImportantUsageKey,
                                      .volumeAvailableCapacityKey, .volumeIsInternalKey, .volumeIsRootFileSystemKey]
        let urls = FileManager.default.mountedVolumeURLs(includingResourceValuesForKeys: keys, options: [.skipHiddenVolumes]) ?? []
        var list: [(root: Bool, v: [String: Any])] = []
        for u in urls {
            guard let r = try? u.resourceValues(forKeys: Set(keys)), r.volumeIsInternal == true || r.volumeIsRootFileSystem == true,
                  let total = r.volumeTotalCapacity, total > 0 else { continue }
            let free = r.volumeAvailableCapacityForImportantUsage.map { Int($0) } ?? r.volumeAvailableCapacity ?? 0
            list.append((r.volumeIsRootFileSystem == true,
                         ["name": r.volumeLocalizedName ?? u.lastPathComponent, "used": max(0, total - free), "total": total]))
        }
        return list.sorted { $0.root && !$1.root }.map { $0.v }
    }

    /* ---------------- network ---------------- */

    private func net() -> [String: Any] {
        var ifs: UnsafeMutablePointer<ifaddrs>?
        if getifaddrs(&ifs) == 0, let first = ifs {
            var p: UnsafeMutablePointer<ifaddrs>? = first
            while let a = p {
                defer { p = a.pointee.ifa_next }
                guard let sa = a.pointee.ifa_addr, sa.pointee.sa_family == UInt8(AF_LINK), let data = a.pointee.ifa_data else { continue }
                let name = String(cString: a.pointee.ifa_name)
                if ["lo", "utun", "awdl", "llw", "bridge", "anpi", "ap", "gif", "stf"].contains(where: { name.hasPrefix($0) }) { continue }
                let d = data.assumingMemoryBound(to: if_data.self).pointee
                // the counters are 32-bit: add up the deltas so a wrap does not show as a huge spike
                if let old = netRaw[name] {
                    netTotal.0 += UInt64(d.ifi_ibytes &- old.0)
                    netTotal.1 += UInt64(d.ifi_obytes &- old.1)
                }
                netRaw[name] = (d.ifi_ibytes, d.ifi_obytes)
            }
            freeifaddrs(ifs)
        }
        let now = Date().timeIntervalSince1970
        var down = 0.0, up = 0.0
        if let p = prevNet, now > p.at {
            down = Double(netTotal.0 - p.rx) / (now - p.at)
            up = Double(netTotal.1 - p.tx) / (now - p.at)
        }
        prevNet = (netTotal.0, netTotal.1, now)
        var n: [String: Any] = ["down": down.rounded(), "up": up.rounded(), "target": cfg.pingTarget]
        let s = ping.stats()
        if let v = s.ping { n["ping"] = v }
        if let v = s.jitter { n["jitter"] = v }
        if let v = s.loss { n["loss"] = v }
        return n
    }

    /* ---------------- battery ---------------- */

    private func battery() -> [String: Any]? {
        guard let blob = IOPSCopyPowerSourcesInfo()?.takeRetainedValue(),
              let list = IOPSCopyPowerSourcesList(blob)?.takeRetainedValue() as? [CFTypeRef] else { return nil }
        for ps in list {
            guard let d = IOPSGetPowerSourceDescription(blob, ps)?.takeUnretainedValue() as? [String: Any],
                  (d[kIOPSTypeKey] as? String) == kIOPSInternalBatteryType,
                  let cur = d[kIOPSCurrentCapacityKey] as? Int, let max = d[kIOPSMaxCapacityKey] as? Int, max > 0 else { continue }
            let plugged = (d[kIOPSPowerSourceStateKey] as? String) == kIOPSACPowerValue
            var b: [String: Any] = ["percent": (100 * Double(cur) / Double(max)).rounded(), "plugged": plugged]
            if let w = batteryWatts() { b["rate"] = w }
            return b
        }
        return nil
    }

    /// Charge (+) or discharge (−) power from AppleSmartBattery, in W.
    private func batteryWatts() -> Double? {
        let s = IOServiceGetMatchingService(kIOMainPortDefault, IOServiceMatching("AppleSmartBattery"))
        guard s != 0 else { return nil }
        defer { IOObjectRelease(s) }
        func num(_ k: String) -> Int? {
            IORegistryEntryCreateCFProperty(s, k as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue() as? Int
        }
        guard let mv = num("Voltage"), let ma = num("InstantAmperage") ?? num("Amperage") else { return nil }
        let amps = Double(Int16(truncatingIfNeeded: ma)) / 1000
        return r1(Double(mv) / 1000 * amps)
    }

    /* ---------------- system ---------------- */

    static let osName: String = {
        let v = ProcessInfo.processInfo.operatingSystemVersion
        return "macOS \(v.majorVersion).\(v.minorVersion)" + (v.patchVersion > 0 ? ".\(v.patchVersion)" : "")
    }()

    private func uptime() -> Int {
        var tv = timeval()
        var size = MemoryLayout<timeval>.size
        guard sysctlbyname("kern.boottime", &tv, &size, nil, 0) == 0 else { return 0 }
        return Int(Date().timeIntervalSince1970) - tv.tv_sec
    }
}

func sysctlString(_ name: String) -> String? {
    var size = 0
    guard sysctlbyname(name, nil, &size, nil, 0) == 0, size > 0 else { return nil }
    var buf = [CChar](repeating: 0, count: size)
    guard sysctlbyname(name, &buf, &size, nil, 0) == 0 else { return nil }
    return String(cString: buf)
}

func ioString(_ s: io_registry_entry_t, _ key: String) -> String? {
    guard let v = IORegistryEntryCreateCFProperty(s, key as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue() else { return nil }
    if let str = v as? String { return str }
    if let d = v as? Data { return String(decoding: d.prefix { $0 != 0 }, as: UTF8.self) }
    return nil
}

/* ======================================================================= ping */

/// Pings a host once per second with /sbin/ping; average latency, jitter and loss over the last 30 tries.
final class PingMonitor {
    private let host: String
    private var hist: [Double?] = []
    private let lock = NSLock()

    init(host: String) {
        self.host = host
        let t = Thread { [weak self] in
            while let self = self {
                let rtt = self.once()
                self.lock.lock()
                self.hist.append(rtt)
                if self.hist.count > 30 { self.hist.removeFirst() }
                self.lock.unlock()
                Thread.sleep(forTimeInterval: rtt == nil ? 0.5 : 1)
            }
        }
        t.name = "ping"
        t.start()
    }

    private func once() -> Double? {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/sbin/ping")
        p.arguments = ["-c", "1", "-t", "1", "-q", host]
        let out = Pipe()
        p.standardOutput = out
        p.standardError = FileHandle.nullDevice
        do { try p.run() } catch { return nil }
        let data = out.fileHandleForReading.readDataToEndOfFile()
        p.waitUntilExit()
        // "round-trip min/avg/max/stddev = 12.345/12.345/12.345/0.000 ms"
        let s = String(decoding: data, as: UTF8.self)
        guard p.terminationStatus == 0, let eq = s.range(of: "= ", options: .backwards) else { return nil }
        let first = s[eq.upperBound...].split(separator: "/").first
        return first.flatMap { Double($0) }
    }

    func stats() -> (ping: Double?, jitter: Double?, loss: Double?) {
        lock.lock(); defer { lock.unlock() }
        guard !hist.isEmpty else { return (nil, nil, nil) }
        let ok = hist.compactMap { $0 }
        let loss = (1000 * Double(hist.count - ok.count) / Double(hist.count)).rounded() / 10
        guard !ok.isEmpty else { return (nil, nil, loss) }
        let recent = ok.suffix(5)
        let avg = (recent.reduce(0, +) / Double(recent.count) * 10).rounded() / 10
        var jitter: Double?
        if ok.count > 1 {
            let diffs = zip(ok, ok.dropFirst()).map { abs($0 - $1) }
            jitter = (diffs.reduce(0, +) / Double(diffs.count) * 10).rounded() / 10
        }
        return (avg, jitter, loss)
    }
}

/* ======================================================================= processes */

/// Top processes by CPU (grouped by name) and the process / thread counts, refreshed every 2 s.
/// Without root only this user's processes report CPU time, which is what matters for "who loads the Mac".
final class ProcessMonitor {
    struct Proc { let name: String; let cpu: Double; let mem: Int }
    private var prev: [Int32: UInt64] = [:]
    private var prevAt: TimeInterval = 0
    private var cached: [Proc] = []
    private var nextRefresh: TimeInterval = 0
    private(set) var count = 0
    private(set) var threads = 0
    private let timebase: Double = {
        var tb = mach_timebase_info_data_t()
        mach_timebase_info(&tb)
        return Double(tb.numer) / Double(tb.denom)
    }()
    private let cores = Double(ProcessInfo.processInfo.activeProcessorCount)

    func top(_ n: Int) -> [Proc] {
        let now = Date().timeIntervalSince1970
        if now >= nextRefresh { refresh(now); nextRefresh = now + 2 }
        return Array(cached.prefix(n))
    }

    private func refresh(_ now: TimeInterval) {
        let n = proc_listallpids(nil, 0)
        guard n > 0 else { return }
        var pids = [pid_t](repeating: 0, count: Int(n) + 32)
        let got = pids.withUnsafeMutableBufferPointer { proc_listallpids($0.baseAddress, Int32($0.count * MemoryLayout<pid_t>.size)) }
        pids = Array(pids.prefix(Int(max(0, got))))
        count = pids.count
        let dt = prevAt == 0 ? 0 : now - prevAt
        var groups: [String: (cpu: Double, mem: Int)] = [:]
        var seen: [Int32: UInt64] = [:]
        var thr = 0
        var nameBuf = [CChar](repeating: 0, count: 256)
        for pid in pids where pid > 0 {
            var ti = proc_taskinfo()
            let size = Int32(MemoryLayout<proc_taskinfo>.size)
            guard proc_pidinfo(pid, PROC_PIDTASKINFO, 0, &ti, size) == size else { continue }
            thr += Int(ti.pti_threadnum)
            guard proc_name(pid, &nameBuf, UInt32(nameBuf.count)) > 0 else { continue }
            let name = String(cString: nameBuf)
            let t = ti.pti_total_user + ti.pti_total_system
            seen[pid] = t
            var cpu = 0.0
            if dt > 0, let old = prev[pid], t >= old {
                cpu = Double(t - old) * timebase / 1e9 / dt / cores * 100
            }
            let g = groups[name] ?? (0, 0)
            groups[name] = (g.cpu + cpu, g.mem + Int(ti.pti_resident_size))
        }
        threads = thr
        prev = seen
        prevAt = now
        cached = groups.map { Proc(name: $0.key, cpu: (max(0, $0.value.cpu) * 10).rounded() / 10, mem: $0.value.mem) }
            .sorted { $0.cpu != $1.cpu ? $0.cpu > $1.cpu : $0.mem > $1.mem }
    }
}
