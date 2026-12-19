package com.monitool.app.data

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Demo PC: plausible, slowly changing data without any agent, so the app can be tried (and reviewed
 * in Google Play) with no PC at hand. Never saved to the list of PCs; nothing goes to the network.
 */
object Demo {
    const val ID = "demo"
    val pc = SavedPc(id = ID, name = "Demo PC", host = "demo", port = 0, token = "")

    private const val GB = 1024.0 * 1024 * 1024
    private val start = System.currentTimeMillis()

    /** A smooth wave between [lo] and [hi] with a little noise; [period] in seconds. */
    private fun wave(t: Double, lo: Double, hi: Double, period: Double, phase: Double = 0.0, noise: Double = 0.04): Double {
        val v = 0.5 + 0.5 * sin(2 * PI * t / period + phase) + Random.nextDouble(-noise, noise)
        return lo + (hi - lo) * min(1.0, max(0.0, v))
    }

    fun snapshot(withSensors: Boolean): Snapshot {
        val now = System.currentTimeMillis()
        val t = (now - start) / 1000.0
        val cpuLoad = wave(t, 18.0, 72.0, 40.0)
        val cpuTemp = 44 + cpuLoad * 0.42 + Random.nextDouble(-0.6, 0.6)
        val gpuLoad = wave(t, 35.0, 97.0, 55.0, 1.3)
        val gpuTemp = 48 + gpuLoad * 0.27 + Random.nextDouble(-0.5, 0.5)
        val cores = List(12) { i -> min(100.0, max(0.0, cpuLoad + wave(t, -25.0, 25.0, 7.0 + i, i.toDouble(), 0.1))) }
        val coreTemps = List(6) { i -> cpuTemp + wave(t, -4.0, 4.0, 9.0 + i, i.toDouble()) }
        val ramLoad = wave(t, 52.0, 61.0, 120.0)
        val fans = listOf(
            Fan("CPU Fan", 900 + cpuLoad * 9),
            Fan("Chassis #1", 750 + gpuLoad * 3),
            Fan("Chassis #2", 740 + gpuLoad * 3),
        )
        val gpuPower = 90 + gpuLoad * 1.9
        val cpuPower = 25 + cpuLoad * 1.1
        val sensors = if (!withSensors) emptyList() else buildList {
            val cpu = "AMD Ryzen 5 7600X"
            add(Sensor(cpu, "Temperature", "Core (Tctl/Tdie)", cpuTemp, 38.0, 81.2))
            coreTemps.forEachIndexed { i, v -> add(Sensor(cpu, "Temperature", "Core #${i + 1}", v, 36.0, 79.0)) }
            add(Sensor(cpu, "Load", "CPU Total", cpuLoad, 2.0, 100.0))
            add(Sensor(cpu, "Clock", "Core #1", wave(t, 4400.0, 5300.0, 13.0), 3000.0, 5450.0))
            add(Sensor(cpu, "Power", "Package", cpuPower, 18.0, 128.0))
            add(Sensor(cpu, "Voltage", "Core (SVI3 TFN)", wave(t, 1.05, 1.32, 11.0), 0.9, 1.38))
            val gpu = "NVIDIA GeForce RTX 4070"
            add(Sensor(gpu, "Temperature", "GPU Core", gpuTemp, 35.0, 74.0))
            add(Sensor(gpu, "Temperature", "GPU Hot Spot", gpuTemp + 11, 44.0, 86.0))
            add(Sensor(gpu, "Load", "GPU Core", gpuLoad, 0.0, 100.0))
            add(Sensor(gpu, "Clock", "GPU Core", wave(t, 2500.0, 2790.0, 17.0), 210.0, 2820.0))
            add(Sensor(gpu, "Power", "GPU Package", gpuPower, 12.0, 205.0))
            add(Sensor(gpu, "Fan", "GPU Fan", 900 + gpuLoad * 12, 0.0, 2100.0))
            val board = "ASUS TUF GAMING B650-PLUS"
            fans.forEach { add(Sensor(board, "Fan", it.name, it.rpm, 600.0, 1900.0)) }
            add(Sensor(board, "Temperature", "Motherboard", 36 + cpuLoad * 0.05, 32.0, 41.0))
            add(Sensor(board, "Voltage", "+12V", 12.096, 12.0, 12.19))
            val ssd = "Samsung SSD 990 PRO 2TB"
            add(Sensor(ssd, "Temperature", "Composite", wave(t, 41.0, 47.0, 90.0), 34.0, 58.0))
            add(Sensor(ssd, "Load", "Used Space", 48.0, 48.0, 48.0))
        }
        val down = wave(t, 0.2e6, 9e6, 25.0, 0.0, 0.2)
        return Snapshot(
            ts = now,
            sys = Sys("Demo PC", "Windows 11 Pro", 3 * 3600 + 25 * 60 + t.toLong(), 287, 4120, admin = true),
            cpu = Cpu("AMD Ryzen 5 7600X", cpuLoad, cpuTemp, wave(t, 4400.0, 5300.0, 13.0), cpuPower,
                wave(t, 1.05, 1.32, 11.0), cores, coreTemps),
            gpus = listOf(
                Gpu("NVIDIA GeForce RTX 4070", gpuLoad, gpuTemp, gpuTemp + 11, 5200 + gpuLoad * 30, 12282.0,
                    wave(t, 2500.0, 2790.0, 17.0), 10501.0, gpuPower, 30 + gpuLoad * 0.4, 900 + gpuLoad * 12),
            ),
            ram = Ram(32 * GB * ramLoad / 100, 32 * GB, ramLoad),
            disks = listOf(
                Disk("Samsung SSD 990 PRO 2TB", wave(t, 41.0, 47.0, 90.0), wave(t, 0.0, 180e6, 15.0, 0.0, 0.3),
                    wave(t, 0.0, 60e6, 21.0, 2.0, 0.3), wave(t, 0.0, 35.0, 15.0), 48.0),
                Disk("WD Blue 4TB", 34.0, 0.0, wave(t, 0.0, 4e6, 33.0, 1.0, 0.3), wave(t, 0.0, 6.0, 33.0), 71.0),
            ),
            volumes = listOf(Volume("C:", 0.96e12, 2.0e12), Volume("D:", 2.84e12, 4.0e12)),
            net = Net(down, wave(t, 0.05e6, 1.2e6, 19.0, 1.0, 0.2), wave(t, 9.0, 16.0, 30.0), wave(t, 0.5, 2.5, 12.0), 0.0, "1.1.1.1"),
            fans = fans,
            battery = null,
            top = listOf(
                Proc("Cyberpunk2077.exe", cpuLoad * 0.45, 7.8 * GB),
                Proc("chrome.exe", wave(t, 2.0, 9.0, 23.0), 2.1 * GB),
                Proc("Discord.exe", wave(t, 0.5, 3.0, 17.0), 0.6 * GB),
                Proc("obs64.exe", wave(t, 2.0, 5.0, 29.0), 0.4 * GB),
                Proc("dwm.exe", wave(t, 0.5, 2.0, 11.0), 0.2 * GB),
            ),
            sensors = sensors,
            wall = null,
            fg = null,
        )
    }

    fun deck(vol: Double, mute: Boolean, playing: Boolean): DeckState {
        val t = (System.currentTimeMillis() - start) / 1000.0
        return DeckState(
            allow = true, vol = vol, mute = mute,
            media = NowPlaying("Midnight Drive", "Neon Lights", "Spotify", playing, null, (t + 42) % 214, 214.0),
            pins = listOf(Pin("1", "Chrome", null), Pin("2", "Steam", null), Pin("3", "Discord", null), Pin("4", "Explorer", null)),
        )
    }
}
