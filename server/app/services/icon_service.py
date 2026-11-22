"""
Lemon Windows Icon Extraction Service.
Locates Windows application executables and extracts 32-bit PNG icons via .NET System.Drawing.
Runs all Win32 / PowerShell inspection in threadpools/async workers with strict timeouts
to ensure icon resolution never stalls the FastAPI event loop or DNS packet processing.
"""
import os
import shutil
import subprocess
import winreg
import ctypes
import ctypes.wintypes
import asyncio
import logging
from typing import Optional
from pathlib import Path
from app.core.config import settings

logger = logging.getLogger("lemon.icon_service")

kernel32 = ctypes.windll.kernel32 if os.name == "nt" else None
PROCESS_QUERY_LIMITED_INFORMATION = 0x1000

CACHE_DIR = str(settings.ICONS_DIR)
CLIENT_ICONS_DIR = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..", "client", "public", "icons", "apps")
)
BASKET_ICONS_DIR = r"C:\Users\ADMIN\OneDrive\CODES\Projects\Projects\Basket\client\dist\icons\apps"

os.makedirs(CACHE_DIR, exist_ok=True)
os.makedirs(CLIENT_ICONS_DIR, exist_ok=True)
if os.path.exists(os.path.dirname(BASKET_ICONS_DIR)):
    os.makedirs(BASKET_ICONS_DIR, exist_ok=True)

class WindowsIconService:
    @staticmethod
    def normalize_name(name: str) -> str:
        clean = name.strip()
        if clean.lower().endswith(".exe"):
            clean = clean[:-4]
        return clean

    @classmethod
    def find_executable(cls, app_or_proc_name: str) -> Optional[str]:
        if os.name != "nt" or not kernel32:
            return None

        name = app_or_proc_name.strip()
        if not name:
            return None

        base = cls.normalize_name(name)
        exe_name = base + ".exe"

        # 1. Search running processes via tasklist & QueryFullProcessImageNameW
        try:
            out = subprocess.check_output(
                ['tasklist', '/FO', 'CSV'],
                stderr=subprocess.DEVNULL,
                timeout=2
            ).decode('latin1', errors='ignore')
            for line in out.splitlines()[1:]:
                parts = [p.strip('\"') for p in line.split('\",\"')]
                if len(parts) >= 2:
                    pname, pid_str = parts[0], parts[1]
                    if base.lower() in pname.lower():
                        try:
                            pid = int(pid_str)
                            h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
                            if h:
                                buf = ctypes.create_unicode_buffer(1024)
                                size = ctypes.wintypes.DWORD(1024)
                                if kernel32.QueryFullProcessImageNameW(h, 0, buf, ctypes.byref(size)):
                                    path = buf.value
                                    kernel32.CloseHandle(h)
                                    if os.path.exists(path):
                                        return path
                                kernel32.CloseHandle(h)
                        except Exception:
                            pass
        except Exception:
            pass

        # 2. Check Windows Registry App Paths
        for root_key in (winreg.HKEY_CURRENT_USER, winreg.HKEY_LOCAL_MACHINE):
            sub_key = f"SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths\\{exe_name}"
            try:
                with winreg.OpenKey(root_key, sub_key) as k:
                    val, _ = winreg.QueryValueEx(k, "")
                    val = val.strip('\"')
                    if os.path.exists(val):
                        return val
            except Exception:
                pass

        # 3. Check Start Menu Programs shortcuts (.lnk)
        start_dirs = [
            os.path.expandvars(r"%APPDATA%\Microsoft\Windows\Start Menu\Programs"),
            os.path.expandvars(r"%PROGRAMDATA%\Microsoft\Windows\Start Menu\Programs")
        ]
        for sdir in start_dirs:
            if os.path.exists(sdir):
                for root, _, files in os.walk(sdir):
                    for f in files:
                        if f.lower().endswith('.lnk') and base.lower() in f.lower():
                            return os.path.join(root, f)

        # 4. Check WindowsApps (for UWP apps like Notepad, Snipping Tool, Terminal)
        winapps = r"C:\Program Files\WindowsApps"
        if os.path.exists(winapps):
            try:
                for entry in os.scandir(winapps):
                    if entry.is_dir() and base.lower() in entry.name.lower():
                        target_exe = os.path.join(entry.path, exe_name)
                        if os.path.exists(target_exe):
                            return target_exe
                        sub_target = os.path.join(entry.path, base, exe_name)
                        if os.path.exists(sub_target):
                            return sub_target
            except Exception:
                pass

        # 5. Check System32 / Windows
        for folder in [r"C:\Windows\System32", r"C:\Windows"]:
            p = os.path.join(folder, exe_name)
            if os.path.exists(p):
                return p

        # 6. Check where.exe
        try:
            res = subprocess.check_output(
                ['where.exe', exe_name],
                stderr=subprocess.DEVNULL,
                timeout=2
            ).decode('latin1', errors='ignore').splitlines()
            if res and os.path.exists(res[0].strip()):
                return res[0].strip()
        except Exception:
            pass

        return None

    @classmethod
    def get_or_extract_icon(cls, app_or_proc_name: str) -> Optional[str]:
        if not app_or_proc_name:
            return None

        base = cls.normalize_name(app_or_proc_name)
        cached_file = os.path.join(CACHE_DIR, f"{base}.png")

        # 1. Return cached file if exists and valid
        if os.path.exists(cached_file) and os.path.getsize(cached_file) > 100:
            return cached_file

        # 2. Check if already present in CLIENT_ICONS_DIR
        client_file = os.path.join(CLIENT_ICONS_DIR, f"{base}.png")
        if os.path.exists(client_file) and os.path.getsize(client_file) > 100:
            try:
                shutil.copy(client_file, cached_file)
            except Exception:
                pass
            return cached_file

        client_lower_file = os.path.join(CLIENT_ICONS_DIR, f"{base.lower()}.png")
        if os.path.exists(client_lower_file) and os.path.getsize(client_lower_file) > 100:
            try:
                shutil.copy(client_lower_file, cached_file)
            except Exception:
                pass
            return cached_file

        # 3. Locate executable or shortcut on Windows
        exe_path = cls.find_executable(app_or_proc_name)
        if not exe_path or not os.path.exists(exe_path):
            return None

        # 4. Extract icon via .NET System.Drawing.Icon
        ps_cmd = f"""
Add-Type -AssemblyName System.Drawing
$ico = [System.Drawing.Icon]::ExtractAssociatedIcon('{exe_path}')
if ($ico) {{
    $bmp = $ico.ToBitmap()
    $bmp.Save('{cached_file}', [System.Drawing.Imaging.ImageFormat]::Png)
    $ico.Dispose()
    $bmp.Dispose()
    Write-Output "OK"
}}
"""
        try:
            proc = subprocess.run(
                ["powershell", "-NoProfile", "-Command", ps_cmd],
                capture_output=True,
                text=True,
                timeout=4
            )
            if "OK" in proc.stdout and os.path.exists(cached_file) and os.path.getsize(cached_file) > 100:
                try:
                    shutil.copy(cached_file, client_file)
                    shutil.copy(cached_file, os.path.join(CLIENT_ICONS_DIR, f"{base.lower()}.png"))
                    if os.path.exists(BASKET_ICONS_DIR):
                        shutil.copy(cached_file, os.path.join(BASKET_ICONS_DIR, f"{base}.png"))
                        shutil.copy(cached_file, os.path.join(BASKET_ICONS_DIR, f"{base.lower()}.png"))
                except Exception:
                    pass
                return cached_file
        except Exception:
            pass

        return None

    @classmethod
    async def async_get_or_extract_icon(cls, app_or_proc_name: str) -> Optional[str]:
        """Asynchronously extracts icon using asyncio.to_thread with a strict 3-second timeout."""
        try:
            return await asyncio.wait_for(
                asyncio.to_thread(cls.get_or_extract_icon, app_or_proc_name),
                timeout=3.0
            )
        except Exception:
            return None
