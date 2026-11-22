"""
Lemon Desktop — Standalone Wi-Fi DNS Failsafe Watchdog.
Monitors 127.0.0.6:53 health while Wi-Fi DNS is routed to Lemon.
If Lemon DNS fails 2 consecutive probes (>10s total), automatically reverts Wi-Fi DNS
so the laptop NEVER loses internet access.
"""
import sys
import time
import subprocess
import socket
import logging
from pathlib import Path

# Configure logging
LOG_FILE = Path(__file__).resolve().parent / "watchdog.log"
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [WATCHDOG] %(levelname)s: %(message)s",
    handlers=[
        logging.FileHandler(LOG_FILE, encoding="utf-8"),
        logging.StreamHandler(sys.stdout)
    ]
)
logger = logging.getLogger("lemon.dns_watchdog")

TEST_DOMAIN = "cloudflare.com"
LEMON_DNS_IP = "127.0.0.6"
LEMON_DNS_PORT = 53
CHECK_INTERVAL_SECONDS = 5.0
MAX_CONSECUTIVE_FAILURES = 2

def is_lemon_active_on_adapter() -> bool:
    """Checks if any active physical adapter has DNS pointed to 127.0.0.6."""
    cmd = 'powershell.exe -NoProfile -Command "Get-DnsClientServerAddress -AddressFamily IPv4 | Where-Object { $_.ServerAddresses -contains \'127.0.0.6\' } | Select-Object -ExpandProperty InterfaceAlias"'
    try:
        res = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=5)
        if res.returncode == 0 and res.stdout.strip():
            return True
    except Exception:
        pass
    return False

def probe_dns_server(ip: str = LEMON_DNS_IP, port: int = LEMON_DNS_PORT, timeout: float = 2.5) -> bool:
    """Sends a raw DNS query over UDP (and TCP fallback) to verify port 53 responsiveness."""
    header = b"\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00"
    qname = b"\x03\x77\x77\x77\x06\x67\x6f\x6f\x67\x6c\x65\x03\x63\x6f\x6d\x00"
    qtype_qclass = b"\x00\x01\x00\x01"
    query_pkt = header + qname + qtype_qclass

    # 1. Probe UDP
    for target_ip in (ip, "::1", "127.0.0.1"):
        try:
            af = socket.AF_INET6 if ":" in target_ip else socket.AF_INET
            sock = socket.socket(af, socket.SOCK_DGRAM)
            sock.settimeout(timeout)
            sock.sendto(query_pkt, (target_ip, port))
            data, _ = sock.recvfrom(512)
            sock.close()
            if len(data) >= 12 and data[:2] == b"\x12\x34" and (data[2] & 0x80) != 0:
                return True
        except Exception:
            continue

    # 2. Probe TCP Fallback (RFC 7766 DNS over TCP)
    tcp_pkt = len(query_pkt).to_bytes(2, "big") + query_pkt
    for target_ip in (ip, "::1", "127.0.0.1"):
        try:
            af = socket.AF_INET6 if ":" in target_ip else socket.AF_INET
            sock = socket.socket(af, socket.SOCK_STREAM)
            sock.settimeout(timeout)
            sock.connect((target_ip, port))
            sock.sendall(tcp_pkt)
            length_bytes = sock.recv(2)
            if len(length_bytes) == 2:
                resp_len = int.from_bytes(length_bytes, "big")
                data = sock.recv(resp_len)
                sock.close()
                if len(data) >= 12 and data[:2] == b"\x12\x34" and (data[2] & 0x80) != 0:
                    return True
            sock.close()
        except Exception:
            continue

    return False

def revert_adapter_dns_emergency():
    """Failsafe: Reverts physical adapters to DHCP and flushes DNS cache."""
    logger.warning("REVERTING PHYSICAL ADAPTERS TO DHCP DUE TO PERSISTENT LEMON DNS FAILURE!")
    cmd = (
        'powershell.exe -NoProfile -Command "'
        "$adapters = Get-NetAdapter | Where-Object { $_.HardwareInterface -eq $true }; "
        "foreach ($a in $adapters) { "
        "    Set-DnsClientServerAddress -InterfaceAlias $a.Name -ResetServerAddresses; "
        "    Set-DnsClientServerAddress -InterfaceAlias $a.Name -AddressFamily IPv6 -ResetServerAddresses -ErrorAction SilentlyContinue; "
        "}; "
        "Clear-DnsClientCache\""
    )
    try:
        res = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=10)
        logger.info(f"Emergency DNS reset executed (code {res.returncode}).")
    except Exception as e:
        logger.error(f"Failed to execute emergency DNS reset: {e}")

def main():
    logger.info("Lemon DNS Watchdog daemon started. Polling every 5 seconds.")
    consecutive_failures = 0

    while True:
        try:
            if is_lemon_active_on_adapter():
                healthy = probe_dns_server()
                if healthy:
                    if consecutive_failures > 0:
                        logger.info("Lemon DNS server recovered.")
                    consecutive_failures = 0
                else:
                    consecutive_failures += 1
                    logger.warning(f"Probe to {LEMON_DNS_IP}:{LEMON_DNS_PORT} failed ({consecutive_failures}/{MAX_CONSECUTIVE_FAILURES}).")

                    if consecutive_failures >= MAX_CONSECUTIVE_FAILURES:
                        revert_adapter_dns_emergency()
                        consecutive_failures = 0
            else:
                consecutive_failures = 0
        except Exception as e:
            logger.debug(f"Watchdog loop exception: {e}")

        time.sleep(CHECK_INTERVAL_SECONDS)

if __name__ == "__main__":
    main()
