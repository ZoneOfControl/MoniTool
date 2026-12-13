import AppKit

// MoniTool Agent for macOS: a menu bar app (no Dock icon) that serves this Mac's sensors to the MoniTool phone app.
let app = NSApplication.shared
let delegate = AppDelegate()
app.delegate = delegate
app.setActivationPolicy(.accessory)
app.run()
