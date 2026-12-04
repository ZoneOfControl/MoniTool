"""PC Monitor — моніторинг ПК з телефону по Wi-Fi.

Запуск:  python server.py [--port 8765] [--city Київ]
Потім відкрийте на телефоні адресу, яку покаже консоль (телефон і ПК в одній мережі).
"""
import argparse
import json
import os
import platform
import shutil
import socket
import subprocess
import threading
import time
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import psutil

BASE = os.path.dirname(os.path.abspath(__file__))
INTERVAL = 1.0

state_lock = threading.Lock()
state = {}          # останній знімок метрик
weather = {}        # кеш погоди
gpu = {}            # дані з nvidia-smi


# ---------------------------------------------------------------- GPU ----
def gpu_reader():
    """Тримає nvidia-smi запущеним у режимі циклу і читає рядки щосекунди."""
    exe = shutil.which("nvidia-smi")
    if not exe:
        return
    fields = "name,utilization.gpu,temperature.gpu,memory.used,memory.total,power.draw,clocks.gr"
    flags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
    while True:
        try:
            p = subprocess.Popen(
                [exe, f"--query-gpu={fields}", "--format=csv,noheader,nounits", "-lms", "1000"],
                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, creationflags=flags,
            )
            for line in p.stdout:
                parts = [x.strip() for x in line.split(",")]
                if len(parts) < 7:
                    continue

                def num(v):
                    try:
                        return float(v)
                    except ValueError:
                        return None

                gpu.update(
                    name=parts[0], load=num(parts[1]), temp=num(parts[2]),
                    mem_used=num(parts[3]), mem_total=num(parts[4]),
                    power=num(parts[5]), clock=num(parts[6]), ts=time.time(),
                )
        except Exception:
            pass
        time.sleep(5)


# ------------------------------------------------------------ WEATHER ----
WMO = {
    0: ("Ясно", "☀️"), 1: ("Переважно ясно", "🌤️"), 2: ("Мінлива хмарність", "⛅"), 3: ("Хмарно", "☁️"),
    45: ("Туман", "🌫️"), 48: ("Паморозь", "🌫️"), 51: ("Мряка", "🌦️"), 53: ("Мряка", "🌦️"),
    55: ("Сильна мряка", "🌧️"), 56: ("Крижана мряка", "🌧️"), 57: ("Крижана мряка", "🌧️"),
    61: ("Невеликий дощ", "🌦️"), 63: ("Дощ", "🌧️"), 65: ("Злива", "🌧️"), 66: ("Крижаний дощ", "🌧️"),
    67: ("Крижаний дощ", "🌧️"), 71: ("Невеликий сніг", "🌨️"), 73: ("Сніг", "🌨️"), 75: ("Сильний сніг", "❄️"),
    77: ("Снігова крупа", "🌨️"), 80: ("Короткочасний дощ", "🌦️"), 81: ("Зливи", "🌧️"), 82: ("Сильні зливи", "⛈️"),
    85: ("Снігопад", "🌨️"), 86: ("Сильний снігопад", "❄️"), 95: ("Гроза", "⛈️"), 96: ("Гроза з градом", "⛈️"),
    99: ("Гроза з градом", "⛈️"),
}


def http_json(url):
    req = urllib.request.Request(url, headers={"User-Agent": "pc-monitor/1.0"})
    with urllib.request.urlopen(req, timeout=10) as r:
        return json.loads(r.read().decode())


def weather_loop(city):
    loc = None
    while True:
        try:
            if loc is None:
                q = urllib.parse.urlencode({"name": city, "count": 1, "language": "uk"})
                g = http_json(f"https://geocoding-api.open-meteo.com/v1/search?{q}")
                r = g["results"][0]
                loc = (r["latitude"], r["longitude"], r["name"])
            lat, lon, name = loc
            q = urllib.parse.urlencode({
                "latitude": lat, "longitude": lon, "timezone": "auto",
                "current": "temperature_2m,apparent_temperature,weather_code,wind_speed_10m,relative_humidity_2m",
                "daily": "temperature_2m_max,temperature_2m_min,sunrise,sunset",
                "forecast_days": 1,
            })
            w = http_json(f"https://api.open-meteo.com/v1/forecast?{q}")
            c, d = w["current"], w["daily"]
            text, icon = WMO.get(c["weather_code"], ("—", "🌡️"))
            weather.clear()
            weather.update(
                city=name, temp=c["temperature_2m"], feels=c["apparent_temperature"],
                text=text, icon=icon, wind=c["wind_speed_10m"], humidity=c["relative_humidity_2m"],
                tmax=d["temperature_2m_max"][0], tmin=d["temperature_2m_min"][0],
                sunrise=d["sunrise"][0][-5:], sunset=d["sunset"][0][-5:],
            )
            time.sleep(15 * 60)
        except Exception as e:
            print(f"[погода] помилка: {e}")
            time.sleep(60)


# ------------------------------------------------------------ SAMPLER ----
def lan_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"
    finally:
        s.close()


def sampler():
    psutil.cpu_percent(None)
    net0, disk0, t0 = psutil.net_io_counters(), psutil.disk_io_counters(), time.time()
    sys_drive = os.environ.get("SystemDrive", "C:") + "\\" if os.name == "nt" else "/"
    cpu_name = platform.processor() or "CPU"
    try:
        if os.name == "nt":
            import winreg
            k = winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, r"HARDWARE\DESCRIPTION\System\CentralProcessor\0")
            cpu_name = winreg.QueryValueEx(k, "ProcessorNameString")[0].strip()
    except Exception:
        pass

    while True:
        time.sleep(INTERVAL)
        t = time.time()
        dt = max(t - t0, 1e-3)
        net, disk = psutil.net_io_counters(), psutil.disk_io_counters()
        vm = psutil.virtual_memory()
        du = psutil.disk_usage(sys_drive)
        freq = psutil.cpu_freq()
        bat = psutil.sensors_battery() if hasattr(psutil, "sensors_battery") else None
        g = dict(gpu) if gpu and t - gpu.get("ts", 0) < 5 else None

        snap = {
            "ts": t,
            "host": socket.gethostname(),
            "ip": lan_ip(),
            "uptime": int(t - psutil.boot_time()),
            "cpu": {
                "name": cpu_name,
                "load": psutil.cpu_percent(None),
                "cores": psutil.cpu_percent(None, percpu=True),
                "freq": round(freq.current) if freq else None,
                "threads": psutil.cpu_count(),
                "procs": len(psutil.pids()),
            },
            "ram": {
                "load": vm.percent, "used": vm.used, "total": vm.total,
            },
            "gpu": g,
            "net": {
                "down": (net.bytes_recv - net0.bytes_recv) / dt,
                "up": (net.bytes_sent - net0.bytes_sent) / dt,
            },
            "disk": {
                "load": du.percent, "used": du.used, "total": du.total, "drive": sys_drive.rstrip("\\"),
                "read": (disk.read_bytes - disk0.read_bytes) / dt if disk else 0,
                "write": (disk.write_bytes - disk0.write_bytes) / dt if disk else 0,
            },
            "battery": {"percent": bat.percent, "plugged": bat.power_plugged} if bat else None,
            "weather": dict(weather) or None,
        }
        net0, disk0, t0 = net, disk, t
        with state_lock:
            state.clear()
            state.update(snap)
            state_cond.notify_all()


state_cond = threading.Condition(state_lock)


# ------------------------------------------------------------- SERVER ----
class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def send_body(self, code, body, ctype):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = self.path.split("?")[0]
        if path in ("/", "/index.html"):
            with open(os.path.join(BASE, "index.html"), "rb") as f:
                self.send_body(200, f.read(), "text/html; charset=utf-8")
        elif path == "/api/stats":
            with state_lock:
                body = json.dumps(state).encode()
            self.send_body(200, body, "application/json")
        elif path == "/events":
            self.stream()
        else:
            self.send_body(404, b"not found", "text/plain")

    def stream(self):
        """Server-Sent Events: сервер сам штовхає нові дані щосекунди — мінімальна затримка."""
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "keep-alive")
        self.end_headers()
        last = 0
        try:
            while True:
                with state_lock:
                    state_cond.wait_for(lambda: state.get("ts", 0) > last, timeout=15)
                    data = json.dumps(state) if state.get("ts", 0) > last else None
                    last = state.get("ts", last)
                msg = f"data: {data}\n\n" if data else ": ping\n\n"
                self.wfile.write(msg.encode())
                self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, OSError):
            pass


def main():
    ap = argparse.ArgumentParser(description="PC Monitor — моніторинг ПК з телефону")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--city", default="Київ", help="місто для погоди")
    args = ap.parse_args()

    for fn, a in ((sampler, ()), (gpu_reader, ()), (weather_loop, (args.city,))):
        threading.Thread(target=fn, args=a, daemon=True).start()

    srv = ThreadingHTTPServer(("0.0.0.0", args.port), Handler)
    srv.daemon_threads = True
    url = f"http://{lan_ip()}:{args.port}"
    print("=" * 52)
    print("  PC Monitor запущено")
    print(f"  Відкрийте на телефоні:  {url}")
    print("  (телефон має бути в тій самій Wi-Fi мережі)")
    print("  Ctrl+C — зупинити")
    print("=" * 52)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
