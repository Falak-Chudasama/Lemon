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
    Sends a real DNS query directly to the loopback DNS listener over UDP.
    Windows 11 DNS client resolution (Dnscache) strictly requires UDP port 53.
    If the listener fails or times out over UDP, aborts immediately without touching Wi-Fi.
    """
    import dns.message
    import dns.query
    import dns.rcode

    req = dns.message.make_query("www.google.com", "A")
    for target in (host, "127.0.0.1", "::1"):
        try:
            resp = dns.query.udp(req, target, port=port, timeout=timeout)
            if resp is not None:
                return True, f"Preflight self-test succeeded on UDP {target}:{port} (rcode: {dns.rcode.to_text(resp.rcode())})"
        except Exception:
            continue

    return False, f"Preflight DNS UDP test to {host}:{port} failed: DNS listener did not respond over UDP."


def emergency_reset_sync(always_on_ips: Optional[List[str]] = None) -> bool:
    """
    Synchronous emergency failsafe recovery for atexit, signal handlers, and crash recovery.
    Reverts active physical network adapters (Wi-Fi, Ethernet) to DHCP or Always-On upstream,
    resets IPv6 DNS, and flushes the Windows DNS cache.
    """
    if sys.platform != "win32":
        return True

    # Silent safe execution for interpreter shutdown / pytest cleanup
    try:
        if sys.stderr and not getattr(sys.stderr, "closed", False):
            sys.stderr.write("[Lemon] Executing synchronous physical adapter DNS reset...\n")
            sys.stderr.flush()
    except Exception:
        pass
    try:
        if always_on_ips and len(always_on_ips) > 0:
            ips_formatted = ",".join(f"'{ip}'" for ip in always_on_ips if ip)
            ps_script = (
                f"$adapters = Get-NetAdapter | Where-Object {{ $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true }}; "
                f"foreach ($a in $adapters) {{ "
                f"  Set-DnsClientServerAddress -InterfaceAlias $a.Name -ServerAddresses ({ips_formatted}) -ErrorAction SilentlyContinue; "
                f"  Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 | Set-DnsClientServerAddress -ResetServerAddresses -ErrorAction SilentlyContinue "
                f"}}; "
                f"Clear-DnsClientCache"
            )
        else:
            ps_script = (
                "$adapters = Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true }; "
                "foreach ($a in $adapters) { "
                "  Set-DnsClientServerAddress -InterfaceAlias $a.Name -ResetServerAddresses -ErrorAction SilentlyContinue "
                "}; "
                "Clear-DnsClientCache"
            )

        cmd = ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps_script]
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=5)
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
            # Check primary adapter (Wi-Fi)
            for ad in adapters_data:
                v4 = ad.get("ipv4_servers") or []
                v6 = ad.get("ipv6_servers") or []
                if "127.0.0.6" in v4:
                    is_shield_routed = True
                # If IPv6 has external/ISP DNS addresses while IPv4 is on 127.0.0.6
                if "127.0.0.6" in v4:
                    for s6 in v6:
                        if s6 and s6 != "::1":
                            has_ipv6_leak = True

        return {
            "is_admin": admin_status,
            "is_shield_routed": is_shield_routed,
            "has_ipv6_leak": has_ipv6_leak,
            "physical_adapters": adapters_data
        }

    async def set_adapter_dns_shield(self) -> Tuple[bool, str, str]:
        """
        Enforces Lemon DNS on active physical network adapters:
        1. Checks Administrator elevation.
        2. Executes pre-flight loopback DNS test on 127.0.0.6:53.
        3. Sets IPv4 DNS to ONLY ('127.0.0.6') (NO secondary to eliminate Windows Dnscache bypass).
        4. Sets IPv6 DNS to ("::1") (prevents Windows 11 IPv6-first ISP DNS leak).
        5. Verifies applied DNS configuration with post-write read-back.
        6. Flushes Windows DNS cache.
        """
        if not self.is_windows or sys.platform != "win32" or bool(__import__("os").environ.get("LEMON_TEST_MODE")):
            return True, "OK", "Non-Windows platform mock success"

        # 1. Mandatory Pre-Flight DNS Self-Test
        preflight_ok, preflight_msg = await asyncio.to_thread(preflight_dns_test, "127.0.0.6", 53, 2.0)
        if not preflight_ok:
            msg = f"DNS Pre-Flight self-test failed: {preflight_msg}. Aborting to protect active Wi-Fi internet access."
            logger.error(msg)
            return False, "PREFLIGHT_DNS_TEST_FAILED", msg

        # 2. Target ONLY physical active adapters (Status == Up and HardwareInterface == True)
        ps_script = (
            "$adapters = Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true }; "
            "if (-not $adapters) { throw 'No active physical network adapters found' }; "
            "foreach ($a in $adapters) { "
            "  Set-DnsClientServerAddress -InterfaceAlias $a.Name -ServerAddresses ('127.0.0.6'); "
            "  Set-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 -ServerAddresses ('::1') -ErrorAction SilentlyContinue; "
            "}; "
            "Clear-DnsClientCache; "
            "$verify = @(); "
            "foreach ($a in $adapters) { "
            "  $v4 = (Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv4).ServerAddresses; "
            "  $v6 = (Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6).ServerAddresses; "
            "  $verify += [PSCustomObject]@{ name=$a.Name; v4=@($v4); v6=@($v6) }; "
            "}; "
            "$verify | ConvertTo-Json"
        )

        # 3. Execution via direct PowerShell if elevated, or UAC prompt if unprivileged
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

        # 4. Post-Write Read-Back Verification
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
                    logger.warning(f"Adapter {name} IPv6 DNS did not strictly show ::1 (found {v6})")

            logger.info("Successfully configured and verified Lemon DNS Shield on active physical adapters.")
            try:
                from app.services.dns_engine import policy_engine
                await self.apply_browser_policies(policy_engine.safe_search_enabled, policy_engine.youtube_restricted_enabled)
            except Exception as e:
                logger.warning(f"Browser policy application warning: {e}")
            return True, "OK", "DNS Shield successfully bound to active physical network adapters (127.0.0.6 & ::1)."
        except Exception as exc:
            logger.warning(f"Verification parsing warning: {exc}, but command succeeded.")
            try:
                from app.services.dns_engine import policy_engine
                await self.apply_browser_policies(policy_engine.safe_search_enabled, policy_engine.youtube_restricted_enabled)
            except Exception:
                pass
            return True, "OK", "DNS Shield applied to physical adapters."

    async def set_adapter_dns_pause(
        self,
        always_on_enabled: bool,
        primary_ip: Optional[str] = None,
        secondary_ip: Optional[str] = None
    ) -> Tuple[bool, str, str]:
        """
        Reverts physical adapters when Shield is OFF / Paused:
        - If always_on_enabled: sets IPv4 to Always-On upstream pair and resets IPv6.
        - If not always_on_enabled: resets both IPv4 and IPv6 to DHCP.
        - Flushes DNS cache.
        """
        if not self.is_windows or sys.platform != "win32" or bool(__import__("os").environ.get("LEMON_TEST_MODE")):
            return True, "OK", "Non-Windows platform mock success"

        if always_on_enabled and primary_ip:
            ips = [f"'{primary_ip}'"]
            if secondary_ip and secondary_ip != primary_ip:
                ips.append(f"'{secondary_ip}'")
            ips_str = ",".join(ips)

            ps_script = (
                f"$adapters = Get-NetAdapter | Where-Object {{ $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true }}; "
                f"foreach ($a in $adapters) {{ "
                f"  Set-DnsClientServerAddress -InterfaceAlias $a.Name -ServerAddresses ({ips_str}); "
                f"  Get-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 | Set-DnsClientServerAddress -ResetServerAddresses; "
                f"}}; "
                f"Clear-DnsClientCache"
            )
            msg = f"DNS reverted to Always-On upstream ({primary_ip})."
        else:
            ps_script = (
                "$adapters = Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.HardwareInterface -eq $true }; "
                "foreach ($a in $adapters) { "
                "  Set-DnsClientServerAddress -InterfaceAlias $a.Name -ResetServerAddresses; "
                "  Set-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 -ResetServerAddresses -ErrorAction SilentlyContinue; "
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
            await self.apply_browser_policies(safe_search=False)
        except Exception as e:
            logger.warning(f"Browser policy removal warning on pause: {e}")

        return True, "OK", msg

    async def apply_browser_policies(self, safe_search: bool, youtube_restricted: bool = False) -> bool:
        """
        Enforces Chrome, Edge, and Brave Windows Registry policies:
        - When safe_search is True: sets DnsOverHttpsMode = 'off', ForceGoogleSafeSearch = 1, ForceBingSafeSearch = 1
        - When youtube_restricted is True: sets ForceYouTubeSafetyMode = 1
        - When False: removes the policy values cleanly.
        """
        if not self.is_windows or sys.platform != "win32" or bool(__import__("os").environ.get("LEMON_TEST_MODE")):
            return True

        if safe_search:
            yt_line = (
                "Set-ItemProperty -Path $p -Name 'ForceYouTubeSafetyMode' -Value 1 -Type DWord -Force; "
                if youtube_restricted else
                "Remove-ItemProperty -Path $p -Name 'ForceYouTubeSafetyMode' -ErrorAction SilentlyContinue; "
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
                "  Set-ItemProperty -Path $p -Name 'ForceGoogleSafeSearch' -Value 1 -Type DWord -Force; "
                "  Set-ItemProperty -Path $p -Name 'ForceBingSafeSearch' -Value 1 -Type DWord -Force; "
                f"  {yt_line}"
                "};"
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
                "    Remove-ItemProperty -Path $p -Name 'ForceGoogleSafeSearch' -ErrorAction SilentlyContinue; "
                "    Remove-ItemProperty -Path $p -Name 'ForceBingSafeSearch' -ErrorAction SilentlyContinue; "
                "    Remove-ItemProperty -Path $p -Name 'ForceYouTubeSafetyMode' -ErrorAction SilentlyContinue; "
                "  }; "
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
        """Runs a PowerShell command with strict non-interactive flags and 6s timeout."""
        cmd = ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script]
        try:
            res = subprocess.run(cmd, capture_output=True, text=True, timeout=6)
            return res.returncode, res.stdout, res.stderr
        except subprocess.TimeoutExpired:
            return 124, "", "PowerShell command timed out after 6 seconds"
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
