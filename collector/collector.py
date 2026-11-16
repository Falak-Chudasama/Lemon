"""
Lemon Desktop Activity Monitor (Python Win32 Companion).
Uses ctypes & pywin32 to monitor foreground windows, virtual desktops, and idle state.
Posts activity events to Lemon API.
"""
import time
import json
import urllib.request
import ctypes
from ctypes import wintypes
import sys
import os

API_URL = "http://127.0.0.6:10000/api/v1/activity/ingest"
HEARTBEAT_URL = "http://127.0.0.6:10000/api/v1/activity/heartbeat"

user32 = ctypes.windll.user32
kernel32 = ctypes.windll.kernel32

class LASTINPUTINFO(ctypes.Structure):
    _fields_ = [
        ('cbSize', wintypes.UINT),
        ('dwTime', wintypes.DWORD)
    ]

def get_idle_seconds() -> float:
    lii = LASTINPUTINFO()
    lii.cbSize = ctypes.sizeof(LASTINPUTINFO)
    if user32.GetLastInputInfo(ctypes.byref(lii)):
        millis = kernel32.GetTickCount() - lii.dwTime
        return max(0.0, millis / 1000.0)
    return 0.0

def get_foreground_info():
    hwnd = user32.GetForegroundWindow()
    if not hwnd:
        return None, "", ""

    # Title
    length = user32.GetWindowTextLengthW(hwnd)
    buff = ctypes.create_unicode_buffer(length + 1)
    user32.GetWindowTextW(hwnd, buff, length + 1)
    title = buff.value

    # PID and Process Name
    pid = wintypes.DWORD()
    user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    proc_name = ""

    PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
    h_proc = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid.value)
    if h_proc:
        buf = ctypes.create_unicode_buffer(1024)
        size = wintypes.DWORD(1024)
        if kernel32.QueryFullProcessImageNameW(h_proc, 0, buf, ctypes.byref(size)):
            proc_name = os.path.basename(buf.value)
        kernel32.CloseHandle(h_proc)

    return hwnd, proc_name, title

def clean_app_name(process_name: str, window_title: str) -> str:
    lp = process_name.lower()
    if "chrome" in lp:
        return "Google Chrome"
    if "msedge" in lp:
        return "Microsoft Edge"
    if "code" in lp:
        return "Visual Studio Code"
    if "cursor" in lp:
        return "Cursor IDE"
    if "antigravity" in lp:
        return "Antigravity IDE"
    if "windowsterminal" in lp:
        return "Windows Terminal"
    if "explorer" in lp:
        return "File Explorer"
    if "notepad" in lp:
        return "Notepad"
    if "spotify" in lp:
        return "Spotify"
    if "discord" in lp:
        return "Discord"
    if "mongodbcompass" in lp or "mongod" in lp:
        return "MongoDB Compass"
    return process_name.replace(".exe", "").capitalize()

def post_event(payload: dict):
    try:
        data = json.dumps([payload]).encode('utf-8')
        req = urllib.request.Request(API_URL, data=data, headers={'Content-Type': 'application/json'})
        with urllib.request.urlopen(req, timeout=2.0) as resp:
            pass
    except Exception:
        pass

def post_heartbeat():
    try:
        payload = {
            "collector_id": "native-win32-python",
            "version": "1.0.0",
            "status": "healthy",
            "metrics": {"platform": sys.platform}
        }
        data = json.dumps(payload).encode('utf-8')
        req = urllib.request.Request(HEARTBEAT_URL, data=data, headers={'Content-Type': 'application/json'})
        with urllib.request.urlopen(req, timeout=2.0) as resp:
            pass
    except Exception:
        pass

def main():
    print("Lemon Windows Activity Monitor active...")
    last_proc = ""
    last_title = ""
    was_idle = False
    last_heartbeat_time = 0.0

    while True:
        try:
            now = time.time()

            if now - last_heartbeat_time >= 30.0:
                last_heartbeat_time = now
                post_heartbeat()

            # Idle Detection (180s threshold)
            idle_sec = get_idle_seconds()
            if idle_sec >= 180.0 and not was_idle:
                was_idle = True
                post_event({
                    "event_type": "USER_IDLE",
                    "timestamp_utc": now,
                    "app_name": "System",
                    "process_name": "system.exe",
                    "window_title": "Idle",
                    "virtual_desktop": "Desktop 1"
                })
            elif idle_sec < 180.0 and was_idle:
                was_idle = False
                post_event({
                    "event_type": "USER_ACTIVE",
                    "timestamp_utc": now,
                    "app_name": "System",
                    "process_name": "system.exe",
                    "window_title": "Active",
                    "virtual_desktop": "Desktop 1"
                })

            # Foreground Focus Tracking
            hwnd, proc, title = get_foreground_info()
            if proc:
                if proc != last_proc or title != last_title:
                    last_proc = proc
                    last_title = title
                    app_name = clean_app_name(proc, title)
                    print(f"[{time.strftime('%H:%M:%S')}] Focused: {app_name} | {title}")
                    post_event({
                        "event_type": "WINDOW_FOCUS",
                        "timestamp_utc": now,
                        "app_name": app_name,
                        "process_name": proc,
                        "window_title": title,
                        "virtual_desktop": "Desktop 1"
                    })

        except Exception as e:
            pass

        time.sleep(1.0)

if __name__ == "__main__":
    main()
