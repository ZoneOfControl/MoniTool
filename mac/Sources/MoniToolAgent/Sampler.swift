import CMacSys
import Foundation

/// Reads every sensor the Mac exposes without root (SMC, HID, IOReport, IOKit, libproc) once per interval
/// and keeps the latest snapshot serialized, with and without the full sensor list. Format: docs/PROTOCOL.md.
final class Sampler {
    private let cfg: Config
    private let ping: PingMonitor
    private let procs = ProcessMonitor()
    let visuals = VisualsWatcher()

    private let lock = NSLock()
    private var _latest = Data("{}".utf8)
    private var _latestSensors = Data("{}".utf8)
    private var _version: Int64 = 0
    private var _interval = 1000

    var intervalMs: Int {
        get { lock.lock(); defer { lock.unlock() }; return _interval }
        set { lock.lock(); _interval = newValue; lock.unlock() }
    }

    func latest(sensors: Bool) -> (Int64, Data) {
        lock.lock(); defer { lock.unlock() }
        return (_version, sensors ? _latestSensors : _latest)
    }

    // previous counters for rates
    private var cpuPrev: (busy: [UInt64], total: [UInt64])?
    private var netPrev: (rx: UInt64, tx: UInt64, t: TimeInterval)?
    private var diskPrev: [String: (r: UInt64, w: UInt64)] = [:]
    private var diskPrevT: TimeInterval = 0
    private var minMax: [String: (min: Double, max: Double)] = [:]

    private let cpuName: String
    private let osName: String
    private let isAppleSilicon: Bool
    private var smcTemps: [String] = []
    private var fanCount = 0
    private var host = AgentInfo.computerName
    private var hostCheckedAt: TimeInterval = 0

    init(cfg: Config) {
        self.cfg = cfg
        ping = PingMonitor(host: cfg.pingTarget)
        var buf = [CChar](repeating: 0, count: 128)
        mt_cpu_name(&buf, 128)
        cpuName = String(cString: buf).trimmingCharacters(in: .whitespaces).isEmpty ? "Mac CPU" : String(cString: buf)
        mt_os_version(&buf, 128)
        osName = "macOS " + String(cString: buf)
        #if arch(arm64)
        isAppleSilicon = true
        #else
        isAppleSilicon = false
        #endif
        let t = Thread { [weak self] in self?.loop() }
        t.name = "sampler"
        t.qualityOfService = .utility
        t.start()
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

    /// Lists the SMC temperature keys once: which exist differs between every Mac model.
    private func discoverSmc() {
        guard mt_smc_open() == 0 else { Log.write("smc: not available"); return }
        let n = Int(mt_smc_key_count())
        var key = [CChar](repeating: 0, count: 5), type = [CChar](repeating: 0, count: 5)
        var temps: [String] = []
        for i in 0..<n {
            guard mt_smc_key_at(Int32(i), &key, &type) == 0 else { continue }
            let k = String(cString: key)
            guard k.hasPrefix("T") else { continue }
            var v = 0.0
            if mt_smc_read(k, &v) == 0, v > 5, v < 130 { temps.append(k) }
        }
        smcTemps = temps
        var f = 0.0
        fanCount = mt_smc_read("FNum", &f) == 0 ? Int(f) : 0
        Log.write("smc: \(n) keys, \(temps.count) temperatures, \(fanCount) fans")
    }

    /* ================================================================ snapshot */

    private func sample() {
        var sensors: [[String: Any]] = []
        func sensor(_ hw: String, _ type: String, _ name: String, _ value: Double?) {
            guard let v = value, v.isFinite else { return }
            let key = "\(hw)|\(type)|\(name)"
            var mm = minMax[key] ?? (v, v)
            mm = (min(mm.min, v), max(mm.max, v))
            minMax[key] = mm
            sensors.append(["hw": hw, "type": type, "name": name, "value": r2(v) ?? 0, "min": r2(mm.min) ?? 0, "max": r2(mm.max) ?? 0])
        }

        // ---- temperatures (SMC keys + HID sensors) ----
        var smc: [String: Double] = [:]
        for k in smcTemps {
            var v = 0.0
            if mt_smc_read(k, &v) == 0, v > 5, v < 130 { smc[k] = v }
        }
        var hidBuf = [mt_temp_t](repeating: mt_temp_t(), count: 96)
        let hidN = Int(mt_hid_temps(&hidBuf, 96))
        var hid: [(String, Double)] = []
        for i in 0..<hidN {
            var t = hidBuf[i]
            let name = withUnsafePointer(to: &t.name) { $0.withMemoryRebound(to: CChar.self, capacity: 64) { String(cString: $0) } }
            hid.append((name, t.value))
        }
        func avg(_ xs: [Double]) -> Double? { xs.isEmpty ? nil : xs.reduce(0, +) / Double(xs.count) }
        let cpuKeys = smc.filter { isAppleSilicon ? ($0.key.hasPrefix("Tp") || $0.key.hasPrefix("Te")) : $0.key.hasPrefix("TC") }
        let gpuKeys = smc.filter { isAppleSilicon ? $0.key.hasPrefix("Tg") : $0.key.hasPrefix("TG") }
        let cpuTemp = avg(Array(cpuKeys.values))
            ?? avg(hid.filter { $0.0.contains("MTR Temp") && !$0.0.contains("GPU") }.map { $0.1 })
            ?? avg(hid.filter { $0.0.contains("tdie") }.map { $0.1 })
        let gpuTemp = avg(Array(gpuKeys.values)) ?? avg(hid.filter { $0.0.contains("GPU MTR") }.map { $0.1 })
        let nandTemp = hid.filter { $0.0.contains("NAND") }.map { $0.1 }.max()

        // ---- power and clocks (Apple Silicon) ----
        var pw = mt_power_t()
        let havePower = mt_power(&pw) == 0

        // ---- CPU ----
        var busy = [UInt64](repeating: 0, count: 256), total = [UInt64](repeating: 0, count: 256)
        let nCores = Int(mt_cpu_ticks(&busy, &total, 256))
        busy = Array(busy.prefix(nCores)); total = Array(total.prefix(nCores))
        var cores: [Double] = []
        var cpuLoad: Double?
        if let p = cpuPrev, p.busy.count == nCores {
            var sb: UInt64 = 0, st: UInt64 = 0
            for i in 0..<nCores {
                let b = busy[i] &- p.busy[i], t = total[i] &- p.total[i]
                cores.append(t > 0 ? r1(100 * Double(b) / Double(t)) : 0)
                sb &+= b; st &+= t
            }
            cpuLoad = st > 0 ? r1(100 * Double(sb) / Double(st)) : nil
        }
        cpuPrev = (busy, total)
        let cpuClock = havePower && pw.cpu_mhz > 0 ? pw.cpu_mhz.rounded() : nil
        let cpuPower = havePower && pw.cpu_w >= 0 ? pw.cpu_w : nil
        var cpu: [String: Any] = ["name": cpuName, "cores": cores, "coreTemps": [Double]()]
        cpu["load"] = cpuLoad
        cpu["temp"] = r2(cpuTemp)
        cpu["clock"] = cpuClock
        cpu["power"] = r2(cpuPower)
        sensor(cpuName, "Load", "CPU Total", cpuLoad)
        for (i, c) in cores.enumerated() { sensor(cpuName, "Load", "CPU Core #\(i + 1)", c) }
        sensor(cpuName, "Temperature", "CPU (average)", cpuTemp)
        sensor(cpuName, "Power", "CPU Package", cpuPower)
        if havePower {
            if pw.ecpu_mhz > 0 { sensor(cpuName, "Clock", "E-cores", pw.ecpu_mhz) }
            if pw.pcpu_mhz > 0 { sensor(cpuName, "Clock", "P-cores", pw.pcpu_mhz) }
            if pw.ane_w >= 0 { sensor(cpuName, "Power", "Neural Engine", pw.ane_w) }
            if pw.dram_w >= 0 { sensor(cpuName, "Power", "DRAM", pw.dram_w) }
        }

        // ---- GPU ----
        var gpuBuf = [mt_gpu_t](repeating: mt_gpu_t(), count: 4)
        let nGpu = Int(mt_gpus(&gpuBuf, 4))
        var gpus: [[String: Any]] = []
        for i in 0..<nGpu {
            var g = gpuBuf[i]
            var name = withUnsafePointer(to: &g.name) { $0.withMemoryRebound(to: CChar.self, capacity: 96) { String(cString: $0) } }
            if name.isEmpty { name = "GPU" }
            if isAppleSilicon && !name.localizedCaseInsensitiveContains("GPU") {
                name += g.cores > 0 ? " GPU (\(g.cores) cores)" : " GPU"
            }
            var o: [String: Any] = ["name": name]
            let load = g.util >= 0 ? g.util : nil
            let mem = g.mem_used >= 0 ? (g.mem_used / 1_048_576).rounded() : nil
            o["load"] = r2(load)
            o["memUsed"] = mem
            if i == 0 {
                o["temp"] = r2(gpuTemp)
                if havePower && pw.gpu_w >= 0 { o["power"] = r2(pw.gpu_w) }
                sensor(name, "Temperature", "GPU (average)", gpuTemp)
                sensor(name, "Power", "GPU", havePower && pw.gpu_w >= 0 ? pw.gpu_w : nil)
            }
            sensor(name, "Load", "GPU Core", load)
            sensor(name, "SmallData", "GPU Memory Used", mem)
            gpus.append(o)
        }

        // ---- RAM ----
        var used: UInt64 = 0, memTotal: UInt64 = 0
        var ram: [String: Any]?
        if mt_mem(&used, &memTotal) == 0, memTotal > 0 {
            let load = r1(100 * Double(used) / Double(memTotal))
            ram = ["used": used, "total": memTotal, "load": load]
            sensor("Memory", "Load", "Memory", load)
            sensor("Memory", "Data", "Memory Used", Double(used) / 1_073_741_824)
            sensor("Memory", "Data", "Memory Available", Double(memTotal - used) / 1_073_741_824)
        }

        // ---- volumes ----
        let volumes = readVolumes()
        let rootUsedPct: Double? = volumes.first.map { v in
            let u = (v["used"] as? Int64) ?? 0, t = (v["total"] as? Int64) ?? 1
            return r1(100 * Double(u) / Double(max(t, 1)))
        }

        // ---- physical disks ----
        var diskBuf = [mt_disk_t](repeating: mt_disk_t(), count: 16)
        let nDisk = Int(mt_disks(&diskBuf, 16))
        let now = ProcessInfo.processInfo.systemUptime
        let dtDisk = diskPrevT == 0 ? 0 : now - diskPrevT
        var groups: [(name: String, internal: Bool, r: Double, w: Double)] = []
        var newPrev: [String: (r: UInt64, w: UInt64)] = [:]
        for i in 0..<nDisk {
            var d = diskBuf[i]
            let name = withUnsafePointer(to: &d.name) { $0.withMemoryRebound(to: CChar.self, capacity: 96) { String(cString: $0) } }
            let bsd = withUnsafePointer(to: &d.bsd) { $0.withMemoryRebound(to: CChar.self, capacity: 32) { String(cString: $0) } }
            let key = bsd.isEmpty ? name : bsd
            var rr = 0.0, ww = 0.0
            if dtDisk > 0, let p = diskPrev[key], d.read >= p.r, d.write >= p.w {
                rr = Double(d.read - p.r) / dtDisk
                ww = Double(d.write - p.w) / dtDisk
            }
            newPrev[key] = (d.read, d.write)
            // Apple Silicon shows one SSD as several NVMe namespaces: one row per drive
            if let j = groups.firstIndex(where: { $0.name == name }) {
                groups[j].r += rr; groups[j].w += ww
            } else {
                groups.append((name, d.internal != 0, rr, ww))
            }
        }
        diskPrev = newPrev
        diskPrevT = now
        groups.sort { $0.internal && !$1.internal }
        var disks: [[String: Any]] = []
        for (i, g) in groups.enumerated() {
            var o: [String: Any] = ["name": g.name, "read": g.r.rounded(), "write": g.w.rounded()]
            if i == 0 && g.internal {
                o["temp"] = r2(nandTemp)
                o["usedPct"] = rootUsedPct
                sensor(g.name, "Temperature", "Temperature", nandTemp)
            }
            sensor(g.name, "Throughput", "Read Rate", g.r)
            sensor(g.name, "Throughput", "Write Rate", g.w)
            disks.append(o)
        }

        // ---- network ----
        var rx: UInt64 = 0, tx: UInt64 = 0
        var down = 0.0, up = 0.0
        if mt_net_bytes(&rx, &tx) == 0 {
            if let p = netPrev, now > p.t, rx >= p.rx, tx >= p.tx {
                down = Double(rx - p.rx) / (now - p.t)
                up = Double(tx - p.tx) / (now - p.t)
            }
            netPrev = (rx, tx, now)
        }
        let (pingMs, jitter, loss) = ping.stats()
        var net: [String: Any] = ["down": down.rounded(), "up": up.rounded(), "target": cfg.pingTarget]
        net["ping"] = pingMs
        net["jitter"] = jitter
        net["loss"] = loss
        sensor("Network", "Throughput", "Download Speed", down)
        sensor("Network", "Throughput", "Upload Speed", up)

        // whole-Mac power draw as the SMC measures it
        var pstr = 0.0
        if mt_smc_read("PSTR", &pstr) == 0, pstr > 0, pstr < 1000 { sensor("SMC", "Power", "System Total", pstr) }

        // ---- fans ----
        var fans: [[String: Any]] = []
        for i in 0..<fanCount {
            var rpm = 0.0
            guard mt_smc_read("F\(i)Ac", &rpm) == 0, rpm >= 0, rpm < 20000 else { continue }
            let name = fanCount == 2 ? (i == 0 ? "Left Fan" : "Right Fan") : "Fan \(i + 1)"
            fans.append(["name": name, "rpm": rpm.rounded()])
            sensor("SMC", "Fan", name, rpm)
        }

        // ---- battery ----
        var bat = mt_battery_t()
        var battery: [String: Any]?
        if mt_battery(&bat) == 0 {
            var b: [String: Any] = ["percent": bat.percent.rounded(), "plugged": bat.plugged != 0]
            if bat.watts != 0 { b["rate"] = r2(bat.watts) }
            battery = b
            sensor("Battery", "Level", "Charge Level", bat.percent)
            if bat.health > 0 { sensor("Battery", "Level", "Health", bat.health) }
            if bat.watts != 0 { sensor("Battery", "Power", "Charge/Discharge Rate", bat.watts) }
            if bat.temp > -100 { sensor("Battery", "Temperature", "Battery", bat.temp) }
        }

        // ---- all temperature sensors ----
        for (name, v) in hid.sorted(by: { $0.0 < $1.0 }) { sensor("HID sensors", "Temperature", name, v) }
        for k in smc.keys.sorted() { sensor("SMC", "Temperature", k, smc[k]) }

        // ---- top processes ----
        let top = procs.top(8).map { ["name": $0.name, "cpu": $0.cpu, "mem": $0.mem] as [String: Any] }

        // ---- system ----
        if now - hostCheckedAt > 60 { host = AgentInfo.computerName; hostCheckedAt = now }
        let sys: [String: Any] = ["host": host, "os": osName, "uptime": mt_uptime(), "procs": procs.count, "admin": true]

        var snap: [String: Any] = [
            "t": "snap",
            "ts": Int64(Date().timeIntervalSince1970 * 1000),
            "sys": sys, "cpu": cpu, "gpus": gpus, "disks": disks, "volumes": volumes,
            "net": net, "fans": fans, "top": top,
        ]
        snap["ram"] = ram
        snap["battery"] = battery
        snap["wall"] = visuals.wallpaperId
        if let fg = visuals.current {
            var f: [String: Any] = ["kind": fg.kind, "name": fg.name, "full": fg.full, "icon": true]
            f["art"] = fg.art
            snap["fg"] = f
        }

        let plain = (try? JSONSerialization.data(withJSONObject: snap)) ?? Data("{}".utf8)
        snap["sensors"] = sensors
        let full = (try? JSONSerialization.data(withJSONObject: snap)) ?? plain
        lock.lock()
        _latest = plain
        _latestSensors = full
        _version += 1
        lock.unlock()
    }

    /// Local volumes the user sees in Finder, the startup disk first.
    private func readVolumes() -> [[String: Any]] {
        let keys: [URLResourceKey] = [.volumeNameKey, .volumeTotalCapacityKey, .volumeAvailableCapacityKey,
                                      .volumeIsLocalKey, .volumeIsBrowsableKey, .volumeIsRootFileSystemKey,
                                      .volumeIsReadOnlyKey]
        let urls = FileManager.default.mountedVolumeURLs(includingResourceValuesForKeys: keys, options: [.skipHiddenVolumes]) ?? []
        var out: [(root: Bool, v: [String: Any])] = []
        for u in urls {
            guard let rv = try? u.resourceValues(forKeys: Set(keys)), rv.volumeIsLocal == true, rv.volumeIsBrowsable != false,
                  let total = rv.volumeTotalCapacity, total > 1_000_000_000 else { continue }
            let root = rv.volumeIsRootFileSystem == true || u.path == "/"
            if rv.volumeIsReadOnly == true && !root { continue } // mounted installers and disk images
            let avail = rv.volumeAvailableCapacity ?? 0
            let name = rv.volumeName ?? u.lastPathComponent
            out.append((root, ["name": name, "used": Int64(total - avail), "total": Int64(total)]))
        }
        return out.sorted { $0.root && !$1.root }.map { $0.v }
    }
}

func r2(_ v: Double?) -> Double? {
    guard let v, v.isFinite else { return nil }
    return (v * 100).rounded() / 100
}

func r1(_ v: Double) -> Double { v.isFinite ? (v * 10).rounded() / 10 : 0 }
