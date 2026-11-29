"""
Lemon Desktop — Standalone Wi-Fi DNS Failsafe Watchdog.
Monitors 127.0.0.6:53 health and parent Lemon server process while Wi-Fi DNS is routed to Lemon.
If the Lemon server process dies OR 127.0.0.6:53 fails 2 consecutive probes (>5s total),
automatically reverts ALL physical adapter DNS (IPv4 & IPv6) to DHCP and clears DoH browser policies
so the laptop NEVER loses internet access.
"""
import argparse
import sys
import time
import subprocess
import socket
import logging
from pathlib import Path
import psutil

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

LEMON_DNS_IP = "127.0.0.6"
LEMON_DNS_PORT = 53
CHECK_INTERVAL_SECONDS = 2.5
MAX_CONSECUTIVE_FAILURES = 2


def is_lemon_active_on_adapter() -> bool:
    """Checks if any physical adapter has DNS pointed to 127.0.0.6."""
    cmd = (
        'powershell.exe -NoProfile -NonInteractive -Command '
        '"Get-DnsClientServerAddress -AddressFamily IPv4 | '
        "Where-Object { $_.ServerAddresses -contains '127.0.0.6' } | "
        'Select-Object -ExpandProperty InterfaceAlias"'
    )
    try:
        res = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=5)
        if res.returncode == 0 and res.stdout.strip():
            return True
    except Exception:
        pass
    return False


def probe_dns_server(ip: str = LEMON_DNS_IP, port: int = LEMON_DNS_PORT, timeout: float = 2.0) -> bool:
    """
    Sends a raw DNS query for example.com (NOT SafeSearch-rewritten google.com)
    strictly to 127.0.0.6:53 over UDP (with TCP fallback on 127.0.0.6:53 only).
    """
    header = b"\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00"
    qname = b"\x07example\x03com\x00"
    qtype_qclass = b"\x00\x01\x00\x01"
    query_pkt = header + qname + qtype_qclass

    # 1. Probe UDP strictly on 127.0.0.6
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.settimeout(timeout)
        sock.sendto(query_pkt, (ip, port))
        data, _ = sock.recvfrom(512)
        sock.close()
        if len(data) >= 12 and data[:2] == b"\x12\x34" and (data[2] & 0x80) != 0:
            rcode = data[3] & 0x0F
            # RCODE 2 (SERVFAIL) means upstream resolution failed
            if rcode != 2:
                return True
    except Exception:
        pass

    # 2. Probe TCP Fallback strictly on 127.0.0.6
    tcp_pkt = len(query_pkt).to_bytes(2, "big") + query_pkt
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        sock.settimeout(timeout)
        sock.connect((ip, port))
        sock.sendall(tcp_pkt)
        length_bytes = sock.recv(2)
        if len(length_bytes) == 2:
            resp_len = int.from_bytes(length_bytes, "big")
            data = sock.recv(resp_len)
            sock.close()
            if len(data) >= 12 and data[:2] == b"\x12\x34" and (data[2] & 0x80) != 0:
                rcode = data[3] & 0x0F
                if rcode != 2:
                    return True
        sock.close()
    except Exception:
        pass

    return False


def revert_adapter_dns_emergency():
    """Failsafe: Reverts ALL physical adapters (IPv4 & IPv6) to DHCP, cleans DoH policies, and flushes DNS cache."""
    logger.warning("REVERTING PHYSICAL ADAPTERS TO DHCP DUE TO LEMON DNS FAILURE OR SERVER EXIT!")
    cmd = (
        'powershell.exe -NoProfile -NonInteractive -Command "'
        "$adapters = Get-NetAdapter | Where-Object { $_.HardwareInterface -eq $true }; "
        "foreach ($a in $adapters) { "
        "    Get-DnsClientServerAddress -InterfaceAlias $a.Name -ErrorAction SilentlyContinue | Set-DnsClientServerAddress -ResetServerAddresses -ErrorAction SilentlyContinue; "
        "}; "
        "$paths = @('HKLM:\\SOFTWARE\\Policies\\Google\\Chrome','HKLM:\\SOFTWARE\\Policies\\Microsoft\\Edge','HKLM:\\SOFTWARE\\Policies\\BraveSoftware\\Brave-Browser'); "
        "foreach ($p in $paths) { "
        "    if (Test-Path $p) { "
        "        Remove-ItemProperty -Path $p -Name 'DnsOverHttpsMode' -ErrorAction SilentlyContinue; "
        "        Remove-ItemProperty -Path $p -Name 'BuiltInDnsClientEnabled' -ErrorAction SilentlyContinue; "
        "        Remove-ItemProperty -Path $p -Name 'ForceGoogleSafeSearch' -ErrorAction SilentlyContinue; "
        "        Remove-ItemProperty -Path $p -Name 'ForceBingSafeSearch' -ErrorAction SilentlyContinue; "
        "        Remove-ItemProperty -Path $p -Name 'ForceYouTubeSafetyMode' -ErrorAction SilentlyContinue; "
        "    } "
        "}; "
        "Remove-ItemProperty -Path 'HKLM:\\SOFTWARE\\Policies\\Mozilla\\Firefox\\DNSOverHTTPS' -Name 'Enabled' -ErrorAction SilentlyContinue; "
        "Remove-ItemProperty -Path 'HKLM:\\SOFTWARE\\Policies\\Mozilla\\Firefox\\DNSOverHTTPS' -Name 'Locked' -ErrorAction SilentlyContinue; "
        "Clear-DnsClientCache\""
    )
    try:
        res = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=10)
        logger.info(f"Emergency DNS reset executed (code {res.returncode}).")
    except Exception as e:
        logger.error(f"Failed to execute emergency DNS reset: {e}")


def main():
    parser = argparse.ArgumentParser(description="Lemon DNS Watchdog")
    parser.add_argument("--parent-pid", type=int, default=None, help="Parent Lemon server PID to monitor")
    args = parser.parse_args()

    logger.info(f"Lemon DNS Watchdog started (parent_pid={args.parent_pid}). Polling every {CHECK_INTERVAL_SECONDS}s.")
    consecutive_failures = 0

    while True:
        try:
            # If bound to a specific server PID and that PID died, immediately restore Wi-Fi DNS and exit
            if args.parent_pid is not None and not psutil.pid_exists(args.parent_pid):
                logger.warning(f"Parent Lemon server PID {args.parent_pid} exited.")
                if is_lemon_active_on_adapter():
                    revert_adapter_dns_emergency()
                break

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
