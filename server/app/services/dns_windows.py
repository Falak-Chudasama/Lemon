"""
Lemon Windows DNS Integration and Bypass Detection Service.
Coordinates adapter DNS configuration, leak detection, and local DNS enforcement.
"""
import sys
import subprocess
import logging
from typing import Dict, Any, List, Optional

logger = logging.getLogger("lemon.dns_windows")

class WindowsDnsEnforcer:
    def __init__(self):
        self.is_windows = (sys.platform == "win32")

    def get_adapter_dns_status(self) -> List[Dict[str, Any]]:
        """Queries network adapter DNS servers on Windows using PowerShell."""
        if not self.is_windows:
            return [{"interface": "Mock", "dns_servers": ["127.0.0.6"]}]

        cmd = 'powershell.exe -NoProfile -Command "Get-DnsClientServerAddress -AddressFamily IPv4 | Select-Object InterfaceAlias, ServerAddresses | ConvertTo-Json"'
        try:
            res = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=5)
            if res.returncode == 0 and res.stdout.strip():
                import json
                data = json.loads(res.stdout)
                if isinstance(data, dict):
                    data = [data]
                results = []
                for item in data:
                    results.append({
                        "interface": item.get("InterfaceAlias", "Unknown"),
                        "dns_servers": item.get("ServerAddresses", [])
                    })
                return results
        except Exception as e:
            logger.debug(f"Failed to query Windows DNS adapters: {e}")

        return []

    def set_adapter_dns(self, dns_ip: str = "127.0.0.6", secondary_ip: Optional[str] = None) -> bool:
        """Configures the primary network interface DNS to point to the designated DNS servers."""
        if not self.is_windows:
            return True

        if secondary_ip and secondary_ip != dns_ip:
            servers_str = f"'{dns_ip}','{secondary_ip}'"
        else:
            servers_str = f"'{dns_ip}'"

        cmd = f'powershell.exe -NoProfile -Command "Get-NetAdapter | Where-Object {{ $_.Status -eq \'Up\' }} | ForEach-Object {{ Set-DnsClientServerAddress -InterfaceAlias $_.Name -ServerAddresses ({servers_str}) -ErrorAction SilentlyContinue }}"'
        try:
            res = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=8)
            if res.returncode == 0:
                logger.info(f"Windows network adapters configured to use DNS ({servers_str})")
                return True
        except Exception as e:
            logger.warning(f"Could not automatically set adapter DNS (requires Administrator): {e}")
        return False

    def reset_adapter_dns_to_dhcp(self) -> bool:
        """Resets adapter DNS back to DHCP automatic configuration."""
        if not self.is_windows:
            return True

        cmd = 'powershell.exe -NoProfile -Command "Get-NetAdapter | Where-Object { $_.Status -eq \'Up\' } | ForEach-Object { Set-DnsClientServerAddress -InterfaceAlias $_.Name -ResetServerAddresses -ErrorAction SilentlyContinue }"'
        try:
            res = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=8)
            if res.returncode == 0:
                logger.info("Windows network adapters restored to automatic DHCP DNS.")
                return True
        except Exception as e:
            logger.warning(f"Could not reset adapter DNS: {e}")
        return False

windows_dns_enforcer = WindowsDnsEnforcer()
