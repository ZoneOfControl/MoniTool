import Foundation
import IOKit

/* ======================================================================= HID temperatures (Apple Silicon) */

// IOHIDEventSystemClient is how Apple Silicon Macs expose die temperatures without root. It is not in the SDK
// headers, so the C functions are looked up at run time; monitoring tools (Stats, iStat) use the same calls.
private let hid = dlopen("/System/Library/Frameworks/IOKit.framework/IOKit", RTLD_NOW)
private func sym<T>(_ name: String, _: T.Type) -> T? {
    guard let p = dlsym(hid, name) else { return nil }
    return unsafeBitCast(p, to: T.self)
}
private let clientCreate = sym("IOHIDEventSystemClientCreate", (@convention(c) (CFAllocator?) -> Unmanaged<AnyObject>?).self)
private let clientSetMatching = sym("IOHIDEventSystemClientSetMatching", (@convention(c) (AnyObject, CFDictionary) -> Int32).self)
private let clientCopyServices = sym("IOHIDEventSystemClientCopyServices", (@convention(c) (AnyObject) -> Unmanaged<CFArray>?).self)
private let serviceCopyProperty = sym("IOHIDServiceClientCopyProperty", (@convention(c) (AnyObject, CFString) -> Unmanaged<AnyObject>?).self)
private let serviceCopyEvent = sym("IOHIDServiceClientCopyEvent", (@convention(c) (AnyObject, Int64, Int32, Int64) -> Unmanaged<AnyObject>?).self)
private let eventGetFloat = sym("IOHIDEventGetFloatValue", (@convention(c) (AnyObject, Int32) -> Double).self)

/// Temperature sensors of the SoC: CPU dies, GPU, SSD, battery. Names differ per chip, so they are grouped by
/// name pattern ("PMU tdie*" are the CPU dies, "PMU tdev*" / "GPU" the graphics, "NAND" the SSD).
final class TempSensors {
    struct Reading { let group: String; let name: String; let value: Double }

    private let kIOHIDEventTypeTemperature: Int64 = 15
    private var client: AnyObject?

    init() {
        guard let create = clientCreate, let setMatching = clientSetMatching,
              let c = create(kCFAllocatorDefault)?.takeRetainedValue() else { return }
        // usage page 0xff00 / usage 5: temperature sensors
        let match = ["PrimaryUsagePage": 0xff00, "PrimaryUsage": 5] as CFDictionary
        _ = setMatching(c, match)
        client = c
    }

    func read() -> [Reading] {
        guard let c = client, let copyServices = clientCopyServices, let copyProp = serviceCopyProperty,
              let copyEvent = serviceCopyEvent, let getFloat = eventGetFloat,
              let services = copyServices(c)?.takeRetainedValue() as? [AnyObject] else { return [] }
        var out: [Reading] = []
        for svc in services {
            guard let name = copyProp(svc, "Product" as CFString)?.takeRetainedValue() as? String,
                  let ev = copyEvent(svc, kIOHIDEventTypeTemperature, 0, 0)?.takeRetainedValue() else { continue }
            let v = getFloat(ev, Int32(kIOHIDEventTypeTemperature << 16))
            guard v > 0, v < 130 else { continue }
            out.append(Reading(group: TempSensors.group(name), name: name, value: v))
        }
        return out.sorted { $0.name < $1.name }
    }

    private static func group(_ n: String) -> String {
        let l = n.lowercased()
        if l.contains("tdie") || l.contains("cpu") || l.contains("soc") && l.contains("die") { return "CPU" }
        if l.contains("gpu") || l.contains("tdev") { return "GPU" }
        if l.contains("nand") || l.contains("ssd") { return "SSD" }
        if l.contains("batt") || l.contains("gas gauge") { return "Battery" }
        return "SoC"
    }
}

/* ======================================================================= SMC (fans, Intel temperatures) */

/// The System Management Controller: fan speeds on every Mac that has fans (a MacBook Air has none),
/// and the CPU temperature on Intel Macs. Read-only, no root needed.
final class SMC {
    private var conn: io_connect_t = 0

    // SMCKeyData_t as the AppleSMC user client expects it (80 bytes)
    private struct KeyData {
        var key: UInt32 = 0
        var vers = (UInt8(0), UInt8(0), UInt8(0), UInt8(0), UInt16(0))
        var pLimit = (UInt16(0), UInt16(0), UInt32(0), UInt32(0), UInt32(0))
        var dataSize: UInt32 = 0
        var dataType: UInt32 = 0
        var dataAttributes: UInt8 = 0
        var pad = (UInt8(0), UInt8(0), UInt8(0)) // keyInfo is a 12-byte C struct
        var result: UInt8 = 0
        var status: UInt8 = 0
        var data8: UInt8 = 0
        var data32: UInt32 = 0
        var bytes: (UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8,
                    UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8, UInt8) =
            (0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    }

    init() {
        let s = IOServiceGetMatchingService(kIOMainPortDefault, IOServiceMatching("AppleSMC"))
        guard s != 0 else { return }
        if IOServiceOpen(s, mach_task_self_, 0, &conn) != KERN_SUCCESS { conn = 0 }
        IOObjectRelease(s)
    }

    private static func fourCC(_ s: String) -> UInt32 { s.utf8.reduce(0) { $0 << 8 | UInt32($1) } }

    private func call(_ input: inout KeyData) -> KeyData? {
        var output = KeyData()
        var outSize = MemoryLayout<KeyData>.stride
        let r = IOConnectCallStructMethod(conn, 2, &input, MemoryLayout<KeyData>.stride, &output, &outSize)
        return r == KERN_SUCCESS && output.result == 0 ? output : nil
    }

    /// Raw bytes and type of a key.
    private func read(_ key: String) -> (type: String, bytes: [UInt8])? {
        guard conn != 0 else { return nil }
        var inp = KeyData()
        inp.key = SMC.fourCC(key)
        inp.data8 = 9 // kSMCGetKeyInfo
        guard let info = call(&inp) else { return nil }
        var rd = KeyData()
        rd.key = SMC.fourCC(key)
        rd.dataSize = info.dataSize
        rd.data8 = 5 // kSMCReadKey
        guard let out = call(&rd) else { return nil }
        let size = Int(min(info.dataSize, 32))
        let all = withUnsafeBytes(of: out.bytes) { Array($0) }
        let t = info.dataType
        let type = String(bytes: [UInt8(t >> 24 & 0xFF), UInt8(t >> 16 & 0xFF), UInt8(t >> 8 & 0xFF), UInt8(t & 0xFF)], encoding: .ascii) ?? ""
        return (type, Array(all.prefix(size)))
    }

    private func number(_ key: String) -> Double? {
        guard let (type, b) = read(key), !b.isEmpty else { return nil }
        switch type {
        case "flt ":
            guard b.count >= 4 else { return nil }
            return Double(b.withUnsafeBytes { $0.loadUnaligned(as: Float.self) })
        case "fpe2":
            guard b.count >= 2 else { return nil }
            return Double(UInt16(b[0]) << 8 | UInt16(b[1])) / 4
        case "sp78":
            guard b.count >= 2 else { return nil }
            return Double(Int16(bitPattern: UInt16(b[0]) << 8 | UInt16(b[1]))) / 256
        case "ui8 ":
            return Double(b[0])
        case "ui16":
            guard b.count >= 2 else { return nil }
            return Double(UInt16(b[0]) << 8 | UInt16(b[1]))
        default:
            return nil
        }
    }

    func fans() -> [(name: String, rpm: Double)] {
        guard let n = number("FNum"), n > 0 else { return [] }
        return (0..<min(Int(n), 4)).compactMap { i in
            guard let rpm = number("F\(i)Ac"), rpm >= 0 else { return nil }
            return (n > 1 ? "Fan #\(i + 1)" : "Fan", rpm)
        }
    }

    /// Intel Macs: CPU proximity / die.
    func cpuTemp() -> Double? {
        for k in ["TC0P", "TC0D", "TC0E", "TC0F"] {
            if let t = number(k), t > 0, t < 130 { return t }
        }
        return nil
    }
}
