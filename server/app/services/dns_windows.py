"""
Lemon Windows DNS Integration, Enforcement, and Leak Prevention Service.
Coordinates physical adapter DNS configuration, leak detection, preflight validation,
and fail-safe crash/exit recovery for Windows 11.
"""
import asyncio
import ctypes
import json
import logging
import subprocess
import sys
from typing import Dict, Any, List, Optional, Tuple

logger = logging.getLogger("lemon.dns_windows")


def is_admin() -> bool:
    """Checks if the current process is running with Windows Administrator privileges."""
    import os
    if os.environ.get("LEMON_TEST_MODE") == "1":
        return True
    if sys.platform != "win32":
        return True
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:
        return False


def preflight_dns_test(host: str = "127.0.0.6", port: int = 53, timeout: float = 2.0) -> Tuple[bool, str]:
    """
    Mandatory Pre-Flight DNS Self-Test:
    Sends a real DNS query directly to the exact target loopback DNS listener (e.g. 127.0.0.6:53) over UDP.
    Windows 11 DNS client resolution (Dnscache) strictly requires UDP port 53 on the exact configured IP.
    Never falls back to 127.0.0.1/::1 to mask a failed 127.0.0.6 bind.
    """
    import dns.message
    import dns.query
    import dns.rcode

    req = dns.message.make_query("example.com", "A")
    try:
        resp = dns.query.udp(req, host, port=port, timeout=timeout)
        if resp is not None:
            return True, f"Preflight self-test succeeded on UDP {host}:{port} (rcode: {dns.rcode.to_text(resp.rcode())})"
    except Exception as exc:
        return False, f"Preflight DNS UDP test to {host}:{port} failed: {exc}"

    return False, f"Preflight DNS UDP test to {host}:{port} failed: DNS listener did not respond over UDP."


def emergency_reset_sync(always_on_ips: Optional[List[str]] = None) -> bool:
    """
    Synchronous emergency failsafe recovery for atexit, signal handlers, and crash recovery.
    Reverts ALL physical network adapters (Wi-Fi, Ethernet, even if temporarily disconnected)
    to DHCP or Always-On upstream, resets IPv6 DNS, removes browser DoH policies, and flushes Windows DNS cache.
    """
    if sys.platform != "win32":
        return True

    import os
    if os.environ.get("LEMON_TEST_MODE") == "1":
        return True

    try:
        if sys.stderr and not getattr(sys.stderr, "closed", False):
            sys.stderr.write("[Lemon] Executing synchronous physical adapter DNS reset...\n")
            sys.stderr.flush()
    except Exception:
        pass
    try:
        policy_cleanup = (
            "$paths = @("
            "  'HKLM:\\SOFTWARE\\Policies\\Google\\Chrome',"
            "  'HKLM:\\SOFTWARE\\Policies\\Microsoft\\Edge',"
            "  'HKLM:\\SOFTWARE\\Policies\\BraveSoftware\\Brave-Browser'"
            "); "
            "foreach ($p in $paths) { "
            "  if (Test-Path $p) { "
            "    Remove-ItemProperty -Path $p -Name 'DnsOverHttpsMode' -ErrorAction SilentlyContinue; "
            "    Remove-ItemProperty -Path $p -Name 'BuiltInDnsClientEnabled' -ErrorAction SilentlyContinue; "
            "    Remove-ItemProperty -Path $p -Name 'ForceGoogleSafeSearch' -ErrorAction SilentlyContinue; "
            "    Remove-ItemProperty -Path $p -Name 'ForceBingSafeSearch' -ErrorAction SilentlyContinue; "
            "    Remove-ItemProperty -Path $p -Name 'ForceYouTubeSafetyMode' -ErrorAction SilentlyContinue; "
            "  } "
            "}; "
            "Remove-ItemProperty -Path 'HKLM:\\SOFTWARE\\Policies\\Mozilla\\Firefox\\DNSOverHTTPS' -Name 'Enabled' -ErrorAction SilentlyContinue; "
            "Remove-ItemProperty -Path 'HKLM:\\SOFTWARE\\Policies\\Mozilla\\Firefox\\DNSOverHTTPS' -Name 'Locked' -ErrorAction SilentlyContinue; "
        )

        if always_on_ips and len(always_on_ips) > 0:
            ips_formatted = ",".join(f"'{ip}'" for ip in always_on_ips if ip)
            ps_script = (
                f"$adapters = Get-NetAdapter | Where-Object {{ $_.HardwareInterface -eq $true }}; "
                f"foreach ($a in $adapters) {{ "
                f"  Set-DnsClientServerAddress -InterfaceAlias $a.Name -ServerAddresses ({ips_formatted}) -ErrorAction SilentlyContinue; "
                f"  Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 -ErrorAction SilentlyContinue | Set-DnsClientServerAddress -ResetServerAddresses -ErrorAction SilentlyContinue "
                f"}}; "
                f"{policy_cleanup}"
                f"Clear-DnsClientCache"
            )
        else:
            ps_script = (
                "$adapters = Get-NetAdapter | Where-Object { $_.HardwareInterface -eq $true }; "
                "foreach ($a in $adapters) { "
                "  Get-DnsClientServerAddress -InterfaceAlias $a.Name -ErrorAction SilentlyContinue | Set-DnsClientServerAddress -ResetServerAddresses -ErrorAction SilentlyContinue "
                "}; "
                f"{policy_cleanup}"
                "Clear-DnsClientCache"
            )

        cmd = ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps_script]
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=12)
        return res.returncode == 0
    except Exception as exc:
        logger.error(f"Synchronous emergency DNS reset failed: {exc}")
        return False


class WindowsDnsEnforcer:
    def __init__(self):
        self.is_windows = (sys.platform == "win32")

    def is_elevated(self) -> bool:
        return is_admin()

    async def get_physical_adapters(self) -> List[Dict[str, Any]]:
        """Queries active physical network adapters (Status == Up and HardwareInterface == True)."""
        if not self.is_windows:
            return [{"name": "Mock Wi-Fi", "interface_alias": "Wi-Fi", "status": "Up"}]

        ps_script = (
            "Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true } | "
            "Select-Object Name, InterfaceAlias, Status, MacAddress | ConvertTo-Json"
        )
        return await asyncio.to_thread(self._run_powershell_json, ps_script)

    async def get_detailed_adapter_status(self) -> Dict[str, Any]:
        """
        Returns full diagnostics on physical adapters, IPv4/IPv6 DNS bindings,
        shield routing state, and IPv6 leak status.
        """
        admin_status = self.is_elevated()
        if not self.is_windows:
            return {
                "is_admin": True,
                "is_shield_routed": True,
                "has_ipv6_leak": False,
                "physical_adapters": [
                    {"name": "Mock Wi-Fi", "ipv4_servers": ["127.0.0.6"], "ipv6_servers": ["::1"], "status": "Up"}
                ]
            }

        ps_script = (
            "$phys = Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true } | Select-Object -ExpandProperty Name; "
            "$results = @(); "
            "foreach ($name in $phys) { "
            "  $v4 = (Get-DnsClientServerAddress -InterfaceAlias $name -AddressFamily IPv4).ServerAddresses; "
            "  $v6 = (Get-DnsClientServerAddress -InterfaceAlias $name -AddressFamily IPv6).ServerAddresses; "
            "  $results += [PSCustomObject]@{ name=$name; ipv4_servers=@($v4); ipv6_servers=@($v6); status='Up' }; "
            "}; "
            "$results | ConvertTo-Json"
        )

        adapters_data = await asyncio.to_thread(self._run_powershell_json, ps_script)
        if not isinstance(adapters_data, list):
            adapters_data = [adapters_data] if adapters_data else []

        is_shield_routed = False
        has_ipv6_leak = False

        if adapters_data:
            routed_count = 0
            for ad in adapters_data:
                v4 = ad.get("ipv4_servers") or []
                v6 = ad.get("ipv6_servers") or []
                if v4 == ["127.0.0.6"] or (len(v4) > 0 and v4[0] == "127.0.0.6"):
                    routed_count += 1
                    for s6 in v6:
                        if s6 and s6 != "::1":
                            has_ipv6_leak = True
            is_shield_routed = (routed_count == len(adapters_data) and routed_count > 0)

        return {
            "is_admin": admin_status,
            "is_shield_routed": is_shield_routed,
            "has_ipv6_leak": has_ipv6_leak,
            "physical_adapters": adapters_data
        }

    def _ensure_watchdog_running(self):
        """Starts standalone DNS watchdog tied to this server PID so Wi-Fi never stays stuck if server dies."""
        import os
        from pathlib import Path
        if not self.is_windows or os.environ.get("LEMON_TEST_MODE") == "1" or not self.is_elevated():
            return
        proc = getattr(self, "_watchdog_proc", None)
        if proc is not None and proc.poll() is None:
            return
        try:
            watchdog_script = Path(__file__).resolve().parent.parent.parent / "scripts" / "dns_watchdog.py"
            if watchdog_script.exists():
                flags = subprocess.CREATE_NO_WINDOW if sys.platform == "win32" else 0
                self._watchdog_proc = subprocess.Popen(
                    [sys.executable, str(watchdog_script), "--parent-pid", str(os.getpid())],
                    creationflags=flags,
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                )
                logger.info(f"Started DNS failsafe watchdog (PID {self._watchdog_proc.pid}) monitoring server PID {os.getpid()}.")
        except Exception as e:
            logger.warning(f"Could not start DNS watchdog: {e}")

    def stop_watchdog(self):
        """Terminates the managed DNS watchdog process cleanly."""
        proc = getattr(self, "_watchdog_proc", None)
        if proc is not None and proc.poll() is None:
            try:
                proc.terminate()
                proc.wait(timeout=2)
            except Exception:
                try:
                    proc.kill()
                except Exception:
                    pass
        self._watchdog_proc = None

    async def _capture_pre_shield_dhcp_dns(self) -> List[str]:
        """Captures current non-loopback IPv4 DNS servers on active adapters for captive-portal fallback."""
        if not self.is_windows:
            return []
        ps_script = (
            "$ips = @(); "
            "$phys = Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true } | Select-Object -ExpandProperty Name; "
            "foreach ($name in $phys) { "
            "  $v4 = (Get-DnsClientServerAddress -InterfaceAlias $name -AddressFamily IPv4).ServerAddresses; "
            "  foreach ($ip in $v4) { if ($ip -and -not $ip.StartsWith('127.')) { $ips += $ip } } "
            "}; "
            "$ips | Select-Object -Unique | ConvertTo-Json"
        )
        data = await asyncio.to_thread(self._run_powershell_json, ps_script)
        if isinstance(data, str):
            return [data]
        if isinstance(data, list):
            return [str(x) for x in data if x]
        return []

    async def set_adapter_dns_shield(self) -> Tuple[bool, str, str]:
        """
        Enforces Lemon DNS on active physical network adapters:
        1. Executes strict pre-flight loopback DNS test on 127.0.0.6:53.
        2. Captures pre-shield DHCP DNS servers as captive-portal fallback.
        3. Sets IPv4 DNS to ONLY ('127.0.0.6') (NO secondary to eliminate Windows Dnscache bypass).
        4. Sets IPv6 DNS to ("::1") (prevents Windows 11 IPv6-first ISP DNS leak).
        5. Verifies applied DNS configuration with post-write read-back.
        6. Enforces browser DoH-off & SafeSearch policies independently.
        7. Launches PID-linked DNS watchdog failsafe when elevated.
        """
        if not self.is_windows or sys.platform != "win32" or bool(__import__("os").environ.get("LEMON_TEST_MODE")):
            return True, "OK", "Non-Windows platform mock success"

        # 1. Mandatory Pre-Flight DNS Self-Test strictly against 127.0.0.6:53
        preflight_ok, preflight_msg = await asyncio.to_thread(preflight_dns_test, "127.0.0.6", 53, 2.0)
        if not preflight_ok:
            msg = f"DNS Pre-Flight self-test failed: {preflight_msg}. Aborting to protect active Wi-Fi internet access."
            logger.error(msg)
            return False, "PREFLIGHT_DNS_TEST_FAILED", msg

        # 2. Capture pre-shield DHCP DNS servers before overwriting adapter DNS
        try:
            dhcp_ips = await self._capture_pre_shield_dhcp_dns()
            if dhcp_ips:
                from app.services.dns_server import dns_server
                dns_server.set_fallback_dhcp_ips(dhcp_ips)
        except Exception:
            pass

        # 3. Target active physical adapters (Status == Up and HardwareInterface == True)
        ps_script = (
            "$ErrorActionPreference = 'Stop'; "
            "$adapters = Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true }; "
            "if (-not $adapters) { throw 'No active physical network adapters found' }; "
            "foreach ($a in $adapters) { "
            "  Set-DnsClientServerAddress -InterfaceAlias $a.Name -ServerAddresses ('127.0.0.6'); "
            "  Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 -ErrorAction SilentlyContinue | Set-DnsClientServerAddress -ServerAddresses ('::1') -ErrorAction SilentlyContinue; "
            "}; "
            "Clear-DnsClientCache; "
            "$verify = @(); "
            "foreach ($a in $adapters) { "
            "  $v4 = (Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv4).ServerAddresses; "
            "  $v6 = (Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 -ErrorAction SilentlyContinue).ServerAddresses; "
            "  $verify += [PSCustomObject]@{ name=$a.Name; v4=@($v4); v6=@($v6) }; "
            "}; "
            "$verify | ConvertTo-Json"
        )

        # 4. Execution via direct PowerShell if elevated, or UAC prompt if unprivileged
        if self.is_elevated():
            res_code, stdout, stderr = await asyncio.to_thread(self._run_powershell_raw, ps_script)
        else:
            res_code, stdout, stderr = await asyncio.to_thread(self._run_powershell_elevated, ps_script)

        if res_code != 0:
            if res_code == 126 or "canceled" in stderr.lower() or "denied" in stderr.lower():
                msg = "Administrator privileges were declined. Please approve the Windows UAC prompt or launch Lemon elevated via run_elevated.bat."
                return False, "ELEVATION_REQUIRED", msg
            err = stderr.strip() or stdout.strip() or f"PowerShell returned exit code {res_code}"
            logger.error(f"Failed to set physical adapter DNS to Lemon Shield: {err}")
            return False, "ADAPTER_UPDATE_FAILED", f"Failed to set adapter DNS: {err}"

        # 5. Post-Write Read-Back Verification
        try:
            verify_data = json.loads(stdout) if stdout.strip() else []
            if isinstance(verify_data, dict):
                verify_data = [verify_data]

            for item in verify_data:
                name = item.get("name", "Unknown")
                v4 = item.get("v4") or []
                v6 = item.get("v6") or []
                if "127.0.0.6" not in v4:
                    return False, "ADAPTER_VERIFICATION_FAILED", f"Adapter {name} IPv4 DNS did not reflect 127.0.0.6 (found {v4})"
                if "::1" not in v6:
                    logger.debug(f"Adapter {name} IPv6 DNS did not show ::1 (found {v6})")

            logger.info("Successfully configured and verified Lemon DNS Shield on active physical adapters.")
        except Exception as exc:
            logger.warning(f"Verification parsing warning: {exc}, but command succeeded.")

        try:
            from app.services.dns_engine import policy_engine
            await self.apply_browser_policies(
                policy_engine.youtube_restricted_enabled,
                shield_active=True,
            )
        except Exception as e:
            logger.warning(f"Browser policy application warning: {e}")

        self._ensure_watchdog_running()
        return True, "OK", "DNS Shield successfully bound to active physical network adapters (127.0.0.6 & ::1)."

    async def set_adapter_dns_pause(
        self,
        always_on_enabled: bool,
        primary_ip: Optional[str] = None,
        secondary_ip: Optional[str] = None
    ) -> Tuple[bool, str, str]:
        """
        Reverts physical adapters when Shield is OFF / Paused:
        - Stops managed DNS watchdog first.
        - If always_on_enabled: sets IPv4 to Always-On upstream pair and resets IPv6.
        - If not always_on_enabled: resets BOTH IPv4 and IPv6 on ALL physical adapters to DHCP.
        - Removes browser DoH & SafeSearch policies and flushes DNS cache.
        """
        self.stop_watchdog()

        if not self.is_windows or sys.platform != "win32" or bool(__import__("os").environ.get("LEMON_TEST_MODE")):
            return True, "OK", "Non-Windows platform mock success"

        if always_on_enabled and primary_ip:
            ips = [f"'{primary_ip}'"]
            if secondary_ip and secondary_ip != primary_ip:
                ips.append(f"'{secondary_ip}'")
            ips_str = ",".join(ips)

            ps_script = (
                f"$adapters = Get-NetAdapter | Where-Object {{ $_.HardwareInterface -eq $true }}; "
                f"foreach ($a in $adapters) {{ "
                f"  Set-DnsClientServerAddress -InterfaceAlias $a.Name -ServerAddresses ({ips_str}) -ErrorAction SilentlyContinue; "
                f"  Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 -ErrorAction SilentlyContinue | Set-DnsClientServerAddress -ResetServerAddresses -ErrorAction SilentlyContinue; "
                f"}}; "
                f"Clear-DnsClientCache"
            )
            msg = f"DNS reverted to Always-On upstream ({primary_ip})."
        else:
            ps_script = (
                "$adapters = Get-NetAdapter | Where-Object { $_.HardwareInterface -eq $true }; "
                "foreach ($a in $adapters) { "
                "  Get-DnsClientServerAddress -InterfaceAlias $a.Name -ErrorAction SilentlyContinue | Set-DnsClientServerAddress -ResetServerAddresses -ErrorAction SilentlyContinue; "
                "}; "
                "Clear-DnsClientCache"
            )
            msg = "DNS restored to automatic DHCP."

        if self.is_elevated():
            res_code, stdout, stderr = await asyncio.to_thread(self._run_powershell_raw, ps_script)
        else:
            res_code, stdout, stderr = await asyncio.to_thread(self._run_powershell_elevated, ps_script)

        if res_code != 0:
            if res_code == 126 or "canceled" in stderr.lower() or "denied" in stderr.lower():
                return False, "ELEVATION_REQUIRED", "Administrator privileges were declined to restore network adapter DNS."
            err = stderr.strip() or stdout.strip() or f"PowerShell returned exit code {res_code}"
            return False, "ADAPTER_UPDATE_FAILED", f"Failed to revert adapter DNS: {err}"

        try:
            await self.apply_browser_policies(youtube_restricted=False, shield_active=False)
        except Exception as e:
            logger.warning(f"Browser policy removal warning on pause: {e}")

        return True, "OK", msg

    async def apply_browser_policies(
        self,
        youtube_restricted: bool = False,
        shield_active: Optional[bool] = None,
    ) -> bool:
        """
        Enforces Chrome, Edge, Brave, and Firefox Windows Registry policies:
        - When shield_active is True: disables browser DoH & built-in async DNS so domains cannot bypass Lemon DNS.
        - Removes any legacy SafeSearch registry policies cleanly.
        - When youtube_restricted is True (and shield_active is True): enforces ForceYouTubeSafetyMode=1.
        - When shield_active is False: cleanly removes all policy values.
        """
        if not self.is_windows or sys.platform != "win32" or bool(__import__("os").environ.get("LEMON_TEST_MODE")):
            return True

        if shield_active is None:
            try:
                import app.routes.dns as dns_routes
                shield_active = bool(dns_routes.MANUAL_DNS_ENABLED)
            except Exception:
                shield_active = False

        if shield_active:
            yt_line = (
                "  Set-ItemProperty -Path $p -Name 'ForceYouTubeSafetyMode' -Value 1 -Type DWord -Force; "
                if youtube_restricted else
                "  Remove-ItemProperty -Path $p -Name 'ForceYouTubeSafetyMode' -ErrorAction SilentlyContinue; "
            )
            ps_script = (
                "$paths = @("
                "  'HKLM:\\SOFTWARE\\Policies\\Google\\Chrome',"
                "  'HKLM:\\SOFTWARE\\Policies\\Microsoft\\Edge',"
                "  'HKLM:\\SOFTWARE\\Policies\\BraveSoftware\\Brave-Browser'"
                "); "
                "foreach ($p in $paths) { "
                "  if (-not (Test-Path $p)) { New-Item -Path $p -Force | Out-Null }; "
                "  Set-ItemProperty -Path $p -Name 'DnsOverHttpsMode' -Value 'off' -Type String -Force; "
                "  Set-ItemProperty -Path $p -Name 'BuiltInDnsClientEnabled' -Value 0 -Type DWord -Force; "
                "  Remove-ItemProperty -Path $p -Name 'ForceGoogleSafeSearch' -ErrorAction SilentlyContinue; "
                "  Remove-ItemProperty -Path $p -Name 'ForceBingSafeSearch' -ErrorAction SilentlyContinue; "
                f"{yt_line}"
                "}; "
                "$ff = 'HKLM:\\SOFTWARE\\Policies\\Mozilla\\Firefox\\DNSOverHTTPS'; "
                "if (-not (Test-Path $ff)) { New-Item -Path $ff -Force | Out-Null }; "
                "Set-ItemProperty -Path $ff -Name 'Enabled' -Value 0 -Type DWord -Force; "
                "Set-ItemProperty -Path $ff -Name 'Locked' -Value 1 -Type DWord -Force;"
            )
        else:
            ps_script = (
                "$paths = @("
                "  'HKLM:\\SOFTWARE\\Policies\\Google\\Chrome',"
                "  'HKLM:\\SOFTWARE\\Policies\\Microsoft\\Edge',"
                "  'HKLM:\\SOFTWARE\\Policies\\BraveSoftware\\Brave-Browser'"
                "); "
                "foreach ($p in $paths) { "
                "  if (Test-Path $p) { "
                "    Remove-ItemProperty -Path $p -Name 'DnsOverHttpsMode' -ErrorAction SilentlyContinue; "
                "    Remove-ItemProperty -Path $p -Name 'BuiltInDnsClientEnabled' -ErrorAction SilentlyContinue; "
                "    Remove-ItemProperty -Path $p -Name 'ForceGoogleSafeSearch' -ErrorAction SilentlyContinue; "
                "    Remove-ItemProperty -Path $p -Name 'ForceBingSafeSearch' -ErrorAction SilentlyContinue; "
                "    Remove-ItemProperty -Path $p -Name 'ForceYouTubeSafetyMode' -ErrorAction SilentlyContinue; "
                "  }; "
                "}; "
                "$ff = 'HKLM:\\SOFTWARE\\Policies\\Mozilla\\Firefox\\DNSOverHTTPS'; "
                "if (Test-Path $ff) { "
                "  Remove-ItemProperty -Path $ff -Name 'Enabled' -ErrorAction SilentlyContinue; "
                "  Remove-ItemProperty -Path $ff -Name 'Locked' -ErrorAction SilentlyContinue; "
                "};"
            )

        if self.is_elevated():
            code, _, _ = await asyncio.to_thread(self._run_powershell_raw, ps_script)
        else:
            code, _, _ = await asyncio.to_thread(self._run_powershell_elevated, ps_script)
        return code == 0

    async def flush_dns_cache(self) -> bool:
        """Flushes the Windows DNS client resolver cache."""
        if not self.is_windows:
            return True
        cmd = ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", "Clear-DnsClientCache"]
        try:
            res = await asyncio.to_thread(subprocess.run, cmd, capture_output=True, text=True, timeout=5)
            return res.returncode == 0
        except Exception:
            return False

    def _run_powershell_elevated(self, script: str) -> Tuple[int, str, str]:
        """
        Executes a PowerShell script with UAC Administrator elevation.
        Invoked when Lemon is running as a non-elevated user process.
        """
        import os
        import tempfile
        temp_dir = tempfile.gettempdir()
        script_file = os.path.join(temp_dir, f"lemon_dns_elevated_{os.getpid()}.ps1")
        out_file = os.path.join(temp_dir, f"lemon_dns_out_{os.getpid()}.json")
        err_file = os.path.join(temp_dir, f"lemon_dns_err_{os.getpid()}.txt")

        for f in (script_file, out_file, err_file):
            try:
                if os.path.exists(f):
                    os.remove(f)
            except Exception:
                pass

        wrapper = (
            f"$res = & {{\n{script}\n}} 2> '{err_file}';\n"
            f"if ($res) {{ $res | Out-File -FilePath '{out_file}' -Encoding utf8 }}\n"
        )
        try:
            with open(script_file, "w", encoding="utf-8") as f:
                f.write(wrapper)
        except Exception as e:
            return 1, "", f"Failed to write elevation wrapper script: {e}"

        launcher_cmd = (
            f"try {{ "
            f"  $proc = Start-Process powershell.exe -ArgumentList '-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', '{script_file}' -Verb RunAs -Wait -PassThru -WindowStyle Hidden; "
            f"  exit $proc.ExitCode "
            f"}} catch {{ exit 126 }}"
        )

        cmd = ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", launcher_cmd]
        try:
            res = subprocess.run(cmd, capture_output=True, text=True, timeout=30)
            exit_code = res.returncode
        except subprocess.TimeoutExpired:
            return 124, "", "Elevated PowerShell command timed out waiting for approval (30s)"
        except Exception as exc:
            return 1, "", str(exc)

        out_content = ""
        err_content = ""
        if os.path.exists(out_file):
            try:
                with open(out_file, "r", encoding="utf-8") as f:
                    out_content = f.read()
            except Exception:
                pass
        if os.path.exists(err_file):
            try:
                with open(err_file, "r", encoding="utf-8") as f:
                    err_content = f.read()
            except Exception:
                pass

        for f in (script_file, out_file, err_file):
            try:
                if os.path.exists(f):
                    os.remove(f)
            except Exception:
                pass

        return exit_code, out_content, err_content

    def _run_powershell_raw(self, script: str) -> Tuple[int, str, str]:
        """Runs a PowerShell command with strict non-interactive flags and 15s timeout."""
        cmd = ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script]
        try:
            res = subprocess.run(cmd, capture_output=True, text=True, timeout=15)
            return res.returncode, res.stdout, res.stderr
        except subprocess.TimeoutExpired:
            return 124, "", "PowerShell command timed out after 15 seconds"
        except Exception as exc:
            return 1, "", str(exc)

    def _run_powershell_json(self, script: str) -> Any:
        code, out, _ = self._run_powershell_raw(script)
        if code == 0 and out.strip():
            try:
                return json.loads(out)
            except Exception:
                pass
        return []


windows_dns_enforcer = WindowsDnsEnforcer()
