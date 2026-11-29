"""
Lemon DNS Server.
Asynchronous UDP/TCP DNS interceptor with RFC 1035 NXDOMAIN synthesis,
local caching, CNAME cloaking checks, DoH canary domain blocking,
decoupled non-blocking query logging, and upstream failover resolution.
"""
import asyncio
from concurrent.futures import ThreadPoolExecutor
import logging
import os
import socket
import sys
import threading
from typing import Optional, Tuple, List, Dict, Any

import dns.message
import dns.query
import dns.rcode
import dns.rdatatype
import dns.rrset
import dns.flags
import httpx

from app.core.config import settings
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority
from app.models.db_models import DnsQueryLogModel
from app.services.dns_engine import policy_engine, PolicyDecision
from app.services.quarantine_manager import quarantine_manager
from app.services.upstream_manager import upstream_manager, is_valid_ipv4
from app.core.mongo import fire_and_forget_mongo, get_mongo_db

logger = logging.getLogger("lemon.dns_server")

# Windows SIO_UDP_CONNRESET ioctl constant to ignore ICMP Port Unreachable (WSAECONNRESET / 10054)
SIO_UDP_CONNRESET = 0x9800000C

# DoH canary & bootstrap domains to NXDOMAIN so browsers fall back to local DNS
DOH_CANARY_DOMAINS = {
    "use-application-dns.net",   # Firefox DoH Canary
    "mask.icloud.com",           # Apple Private Relay DoH Canary
    "mask-h2.icloud.com",        # Apple Private Relay DoH Canary
}

DOH_BOOTSTRAP_DOMAINS = {
    "dns.google",
    "dns.google.com",
    "cloudflare-dns.com",
    "mozilla.cloudflare-dns.com",
    "chrome.cloudflare-dns.com",
    "security.cloudflare-dns.com",
    "family.cloudflare-dns.com",
    "dns.quad9.net",
    "dns.adguard-dns.com",
    "family.adguard-dns.com",
    "doh.opendns.com",
    "dns.nextdns.io",
}

YOUTUBE_RESTRICT_FALLBACK_IP = "216.239.38.119"
YOUTUBE_RESTRICT_CNAME = "restrictmoderate.youtube.com."


def is_youtube_domain(domain: str) -> bool:
    d = domain.lower().strip().rstrip(".")
    return d in ("www.youtube.com", "m.youtube.com", "youtubei.googleapis.com", "youtube.com", "www.youtube-nocookie.com")


class DnsCache:
    def __init__(self, ttl_seconds: int = 300, max_entries: int = 4096):
        self.ttl = ttl_seconds
        self.max_entries = max_entries
        self.cache: Dict[Tuple[str, int, int], Tuple[bytes, float]] = {}

    def get(self, domain: str, rdtype: int, rdclass: int = 1) -> Optional[dns.message.Message]:
        now = time_authority.now()
        key = (domain.lower(), rdtype, rdclass)
        entry = self.cache.get(key)
        if entry is not None:
            wire_bytes, expiry = entry
            if now < expiry:
                try:
                    return dns.message.from_wire(wire_bytes)
                except Exception:
                    self.cache.pop(key, None)
                    return None
            else:
                self.cache.pop(key, None)
        return None

    def put(self, domain: str, rdtype: int, response: dns.message.Message, rdclass: int = 1):
        # NEVER cache transient failures (SERVFAIL, REFUSED, FORMERR, NOTIMP)
        rcode = response.rcode()
        if rcode not in (dns.rcode.NOERROR, dns.rcode.NXDOMAIN):
            return

        now = time_authority.now()
        if rcode == dns.rcode.NXDOMAIN or not response.answer:
            # Cap negative / NODATA caching to avoid stale blocks or outages
            ttl = 30
            for rrset in response.authority:
                if rrset.ttl > 0:
                    ttl = min(60, max(10, rrset.ttl))
                    break
        else:
            ttl = self.ttl
            for rrset in response.answer:
                if rrset.ttl > 0:
                    ttl = min(ttl, rrset.ttl)
            ttl = max(5, ttl)

        if len(self.cache) >= self.max_entries:
            # Evict oldest inserted entry
            oldest_key = next(iter(self.cache), None)
            if oldest_key is not None:
                self.cache.pop(oldest_key, None)

        try:
            self.cache[(domain.lower(), rdtype, rdclass)] = (response.to_wire(), now + ttl)
        except Exception:
            pass

    def invalidate(self, domain: Optional[str] = None):
        """Invalidates entries matching domain or all entries if domain is None."""
        if not domain:
            self.cache.clear()
            return
        d_lower = domain.lower()
        keys_to_del = [
            k for k in list(self.cache.keys())
            if k[0] == d_lower or k[0].endswith("." + d_lower)
        ]
        for k in keys_to_del:
            self.cache.pop(k, None)


class _UdpSocketWorker:
    """
    Dedicated background worker for high-performance, leak-proof UDP DNS serving on Windows.
    Bypasses asyncio.ProactorEventLoop's _ProactorDatagramTransport which drops loopback UDP datagrams on Windows.
    Uses WinSock synchronous recvfrom/sendto to guarantee immediate reception and exact matching source IP in replies.
    """
    def __init__(self, server: "AsyncDnsServer", host: str, port: int, loop: asyncio.AbstractEventLoop):
        self.server = server
        self.host = host
        self.port = port
        self.loop = loop
        self.running = False
        self.sock: Optional[socket.socket] = None
        self.thread: Optional[threading.Thread] = None

    def start(self):
        af = socket.AF_INET6 if ":" in self.host else socket.AF_INET
        self.sock = socket.socket(af, socket.SOCK_DGRAM)
        if sys.platform == "win32":
            try:
                # SIO_UDP_CONNRESET to ignore WSAECONNRESET (10054) on UDP
                self.sock.ioctl(SIO_UDP_CONNRESET, False)
            except Exception:
                pass
        if af == socket.AF_INET6:
            try:
                self.sock.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 1)
            except Exception:
                pass
        try:
            self.sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        except Exception:
            pass

        self.sock.bind((self.host, self.port))
        self.running = True
        self.thread = threading.Thread(
            target=self._read_loop,
            name=f"lemon-udp-{self.host}:{self.port}",
            daemon=True
        )
        self.thread.start()

    def _read_loop(self):
        while self.running and self.sock:
            try:
                data, addr = self.sock.recvfrom(4096)
            except Exception:
                break
            if not data:
                continue
            try:
                if not self.loop.is_closed():
                    asyncio.run_coroutine_threadsafe(
                        self._process_and_reply(data, addr, addr[0]),
                        self.loop
                    )
            except Exception:
                pass

    async def _process_and_reply(self, data: bytes, addr: Tuple[str, int], client_ip: str):
        try:
            resp_wire = await self.server.handle_query(data, client_ip)
            if resp_wire and self.sock and self.running:
                self.sock.sendto(resp_wire, addr)
        except Exception as e:
            logger.debug(f"Failed to reply to UDP DNS client {addr} from {self.host}:{self.port}: {e}")

    def close(self):
        self.running = False
        if self.sock:
            try:
                self.sock.close()
            except Exception:
                pass
            self.sock = None


class AsyncDnsServer:
    def __init__(self, host: str = settings.DNS_HOST, port: int = settings.DNS_PORT):
        self.host = host
        self.port = port
        self.cache = DnsCache()
        self.is_running = False
        self.total_queries = 0
        self.blocked_queries = 0
        self._udp_workers: List[_UdpSocketWorker] = []
        self._udp_transports: List[asyncio.DatagramTransport] = []
        self._tcp_servers: List[asyncio.Server] = []
        self._log_queue: asyncio.Queue = asyncio.Queue(maxsize=10000)
        self._log_worker_task: Optional[asyncio.Task] = None
        self._upstream_executor: Optional[ThreadPoolExecutor] = None
        self._safesearch_ip_cache: Dict[str, Tuple[List[str], float]] = {}
        self._fallback_dhcp_ips: List[str] = []

    def set_port(self, port: int):
        self.port = port

    def set_fallback_dhcp_ips(self, ips: List[str]):
        self._fallback_dhcp_ips = [ip for ip in ips if is_valid_ipv4(ip) and not ip.startswith("127.")]

    def _get_executor(self) -> ThreadPoolExecutor:
        if self._upstream_executor is None:
            self._upstream_executor = ThreadPoolExecutor(max_workers=32, thread_name_prefix="lemon-dns-up")
        return self._upstream_executor

    async def start(self):
        """Starts dual-stack UDP and TCP DNS listeners on 127.0.0.6, 127.0.0.1, and ::1."""
        if self.is_running:
            return

        loop = asyncio.get_running_loop()
        bind_addresses = [("127.0.0.6", self.port), ("127.0.0.1", self.port), ("::1", self.port)]
        self._udp_workers.clear()
        self._udp_transports.clear()
        self._tcp_servers.clear()
        self._get_executor()

        # Start query logging background batch worker
        if not self._log_worker_task or self._log_worker_task.done():
            self._log_worker_task = asyncio.create_task(self._log_worker())

        success_binds = []
        primary_udp_bound = False
        for host, port in bind_addresses:
            # 1. Bind Native WinSock UDP Worker
            try:
                worker = _UdpSocketWorker(self, host, port, loop)
                worker.start()
                self._udp_workers.append(worker)
                success_binds.append(f"UDP {host}:{port}")
                if host == self.host:
                    primary_udp_bound = True
            except Exception as e:
                logger.warning(f"Could not bind UDP DNS worker on {host}:{port}: {e}")

            # 2. Bind TCP Server
            try:
                tcp_server = await asyncio.start_server(
                    self._handle_tcp_client,
                    host=host,
                    port=port
                )
                self._tcp_servers.append(tcp_server)
                success_binds.append(f"TCP {host}:{port}")
            except Exception as e:
                logger.warning(f"Could not bind TCP DNS on {host}:{port}: {e}")

        is_test = bool(os.environ.get("LEMON_TEST_MODE"))
        if not primary_udp_bound and not is_test:
            await self.stop()
            msg = f"Failed to bind required primary UDP DNS listener on {self.host}:{self.port}"
            logger.error(msg)
            raise RuntimeError(msg)

        if not self._udp_workers and not self._tcp_servers:
            if is_test:
                self.is_running = True
                logger.info("Running in LEMON_TEST_MODE: treating port 53 bind as mock success")
                return
            self.is_running = False
            msg = f"Failed to bind authoritative DNS on both {self.host}:{self.port} and [::1]:{self.port}"
            logger.error(msg)
            raise RuntimeError(msg)

        self.is_running = True
        logger.info(f"Lemon Authoritative DNS Resolver listening on: {', '.join(success_binds)}")

    async def stop(self):
        """Gracefully stops all UDP and TCP listeners and flushes remaining query logs."""
        self.is_running = False

        for worker in self._udp_workers:
            try:
                worker.close()
            except Exception:
                pass
        self._udp_workers.clear()

        for transport in self._udp_transports:
            try:
                transport.close()
            except Exception:
                pass
        self._udp_transports.clear()

        for server in self._tcp_servers:
            try:
                server.close()
                await server.wait_closed()
            except Exception:
                pass
        self._tcp_servers.clear()

        if self._upstream_executor:
            try:
                self._upstream_executor.shutdown(wait=False, cancel_futures=True)
            except Exception:
                pass
            self._upstream_executor = None

        # Stop background log worker after final flush
        if self._log_worker_task:
            self._log_worker_task.cancel()
            try:
                await self._log_worker_task
            except asyncio.CancelledError:
                pass
            self._log_worker_task = None

        # Final synchronous flush of leftover log items
        await self._flush_log_queue_once()
        logger.info("Lemon DNS Resolver stopped.")

    async def handle_query(self, query_data: bytes, client_ip: str) -> Optional[bytes]:
        """
        Core DNS query evaluation and resolution pipeline:
        1. Normalization & Trailing Dot Stripping
        2. DoH Canary & Bootstrap Domain Interception (NXDOMAIN)
        3. Quarantine Evaluation (Highest Behavioral Priority)
        4. Domain Policy Precedence Engine (Threats, Allows, Adult, User Blocks, Ads/Trackers)
        5. Authoritative SafeSearch & YouTube Restricted Mode (independent toggles)
        6. In-Memory DNS Cache Lookup
        7. Resilient Upstream Resolution (UDP -> TC=1 TCP -> Secondary -> DoH -> DHCP fallback)
        8. Full CNAME Cloaking & Quarantine Check
        9. Non-blocking Asynchronous Decoupled Logging
        """
        self.total_queries += 1
        try:
            request = dns.message.from_wire(query_data)
        except Exception as e:
            logger.debug(f"Invalid DNS wire format from {client_ip}: {e}")
            return None

        if not request.question:
            return None

        question = request.question[0]
        raw_name = question.name.to_text()
        domain = policy_engine.normalize_domain(raw_name)
        if not domain:
            domain = raw_name.strip().rstrip(".").lower()
        rdtype = question.rdtype
        rdclass = question.rdclass

        # 0. DoH Canary & Bootstrap Domain Check (prevents Chrome/Edge/Firefox/Apple DoH bypass)
        if (
            domain in DOH_CANARY_DOMAINS
            or any(domain.endswith("." + cd) for cd in DOH_CANARY_DOMAINS)
            or domain in DOH_BOOTSTRAP_DOMAINS
        ):
            self.blocked_queries += 1
            self._enqueue_log(domain, rdtype, "BLOCK_DOH_CANARY", "browser_doh_disabled", client_ip)
            return self._build_nxdomain_response(request).to_wire()

        # 0b. Authoritative Reverse DNS Lookups for Lemon Loopback (prevents upstream timeout on nslookup / system queries)
        if rdtype == dns.rdatatype.PTR and (
            domain in ("6.0.0.127.in-addr.arpa", "1.0.0.127.in-addr.arpa") or
            domain.endswith("1.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.ip6.arpa")
        ):
            ptr_resp = dns.message.make_response(request)
            ptr_resp.flags |= dns.flags.AA | dns.flags.RA
            ptr_resp.set_rcode(dns.rcode.NOERROR)
            ptr_rdata = dns.rdata.from_text(dns.rdataclass.IN, dns.rdatatype.PTR, "lemon.jam.")
            ptr_rrset = dns.rrset.from_rdata(request.question[0].name, 3600, ptr_rdata)
            ptr_resp.answer.append(ptr_rrset)
            self._enqueue_log(domain, rdtype, "ALLOW", "authoritative_ptr", client_ip)
            return ptr_resp.to_wire()

        # 1. Evaluate Quarantine first (Highest behavioral priority)
        if quarantine_manager.is_domain_quarantined(domain):
            self.blocked_queries += 1
            self._enqueue_log(domain, rdtype, "BLOCK_USER", "quarantine_enforced", client_ip)
            return self._build_nxdomain_response(request).to_wire()

        # 2. Evaluate Domain Policy Engine
        decision, reason = policy_engine.evaluate(domain)
        if decision != PolicyDecision.ALLOW:
            self.blocked_queries += 1
            self._enqueue_log(domain, rdtype, decision.value, reason, client_ip)
            return self._build_nxdomain_response(request).to_wire()

        # 2b. Authoritative YouTube Restricted Mode
        if policy_engine.youtube_restricted_enabled:
            yt_resp = await self._handle_youtube_restricted_async(request, domain, rdtype)
            if yt_resp is not None:
                self._enqueue_log(domain, rdtype, "ALLOW_RESTRICTED", "youtube_restricted", client_ip)
                return yt_resp.to_wire()

        # 3. Check Cache
        cached_resp = self.cache.get(domain, rdtype, rdclass)
        if cached_resp:
            cached_resp.id = request.id
            if cached_resp.question:
                cached_resp.question[0].name = request.question[0].name
            self._enqueue_log(domain, rdtype, "ALLOW", "cache_hit", client_ip)
            return cached_resp.to_wire()

        # 4. Resolve via Upstream
        response = await self._resolve_upstream(request)
        if response:
            # 5. CNAME Cloaking & Quarantine Check: Inspect all CNAMEs in answer
            for rrset in response.answer:
                if rrset.rdtype == dns.rdatatype.CNAME:
                    for rdata in rrset:
                        cname_raw = rdata.target.to_text()
                        cname_target = policy_engine.normalize_domain(cname_raw) or cname_raw.strip().rstrip(".").lower()
                        if quarantine_manager.is_domain_quarantined(cname_target):
                            self.blocked_queries += 1
                            self._enqueue_log(domain, rdtype, "BLOCK_USER", "cname_cloaked:quarantine_enforced", client_ip)
                            return self._build_nxdomain_response(request).to_wire()
                        cname_decision, cname_reason = policy_engine.evaluate(cname_target)
                        if cname_decision != PolicyDecision.ALLOW:
                            self.blocked_queries += 1
                            self._enqueue_log(domain, rdtype, cname_decision.value, f"cname_cloaked:{cname_reason}", client_ip)
                            return self._build_nxdomain_response(request).to_wire()

            self.cache.put(domain, rdtype, response, rdclass)
            self._enqueue_log(domain, rdtype, "ALLOW", "upstream_resolved", client_ip)
            return response.to_wire()

        # If upstream resolution fails, synthesize SERVFAIL (never cached)
        servfail = dns.message.make_response(request)
        servfail.set_rcode(dns.rcode.SERVFAIL)
        self._enqueue_log(domain, rdtype, "SERVFAIL", "upstream_timeout", client_ip)
        return servfail.to_wire()

    def _build_nxdomain_response(self, request: dns.message.Message) -> dns.message.Message:
        """RFC 1035 NXDOMAIN response synthesis for blocked domains."""
        response = dns.message.make_response(request)
        response.set_rcode(dns.rcode.NXDOMAIN)
        response.flags |= dns.flags.AA | dns.flags.RA  # Authoritative answer + Recursion Available
        return response

    def _build_safesearch_a_response(
        self,
        request: dns.message.Message,
        ips: Any,
        cname_target: Optional[str] = None
    ) -> dns.message.Message:
        """Synthesizes an authoritative A record response for SafeSearch enforcement."""
        response = dns.message.make_response(request)
        response.flags |= dns.flags.AA | dns.flags.RA
        response.set_rcode(dns.rcode.NOERROR)
        qname = request.question[0].name
        ip_list = [ips] if isinstance(ips, str) else list(ips)

        if cname_target and qname.to_text().rstrip(".").lower() != cname_target.rstrip(".").lower():
            cname_rdata = dns.rdata.from_text(dns.rdataclass.IN, dns.rdatatype.CNAME, cname_target)
            cname_rrset = dns.rrset.from_rdata(qname, 300, cname_rdata)
            response.answer.append(cname_rrset)

            target_name = dns.name.from_text(cname_target)
            a_rdatas = [dns.rdata.from_text(dns.rdataclass.IN, dns.rdatatype.A, ip) for ip in ip_list]
            a_rrset = dns.rrset.from_rdata_list(target_name, 300, a_rdatas)
            response.answer.append(a_rrset)
        else:
            a_rdatas = [dns.rdata.from_text(dns.rdataclass.IN, dns.rdatatype.A, ip) for ip in ip_list]
            a_rrset = dns.rrset.from_rdata_list(qname, 300, a_rdatas)
            response.answer.append(a_rrset)

        return response

    def _build_nodata_response(self, request: dns.message.Message) -> dns.message.Message:
        """Synthesizes an authoritative NOERROR with empty Answer section (NODATA) to block IPv6/QUIC bypass."""
        response = dns.message.make_response(request)
        response.flags |= dns.flags.AA | dns.flags.RA
        response.set_rcode(dns.rcode.NOERROR)
        try:
            qname = request.question[0].name
            soa_rdata = dns.rdata.from_text(
                dns.rdataclass.IN, dns.rdatatype.SOA,
                "ns1.lemon.jam. hostmaster.lemon.jam. 1 7200 3600 1209600 300"
            )
            soa_rrset = dns.rrset.from_rdata(qname, 300, soa_rdata)
            response.authority.append(soa_rrset)
        except Exception:
            pass
        return response

    async def _resolve_youtube_restricted_ips(self) -> List[str]:
        """Dynamically resolves restrictmoderate.youtube.com A records (cached 300s) with verified fallback."""
        if bool(os.environ.get("LEMON_TEST_MODE")):
            return [YOUTUBE_RESTRICT_FALLBACK_IP]

        now = time_authority.now()
        cached = self._safesearch_ip_cache.get(YOUTUBE_RESTRICT_CNAME)
        if cached and now < cached[1]:
            return cached[0]

        try:
            q = dns.message.make_query(YOUTUBE_RESTRICT_CNAME, "A")
            resp = await self._resolve_upstream(q)
            if resp and resp.rcode() == dns.rcode.NOERROR:
                ips = []
                for rrset in resp.answer:
                    if rrset.rdtype == dns.rdatatype.A:
                        for rdata in rrset:
                            ip = str(rdata.address)
                            if is_valid_ipv4(ip):
                                ips.append(ip)
                if ips:
                    self._safesearch_ip_cache[YOUTUBE_RESTRICT_CNAME] = (ips, now + 300.0)
                    return ips
        except Exception as e:
            logger.debug(f"YouTube restricted resolve fallback: {e}")

        return [YOUTUBE_RESTRICT_FALLBACK_IP]

    async def _handle_youtube_restricted_async(
        self,
        request: dns.message.Message,
        domain: str,
        rdtype: int
    ) -> Optional[dns.message.Message]:
        if not (policy_engine.youtube_restricted_enabled and is_youtube_domain(domain)):
            return None
        if rdtype == dns.rdatatype.A:
            ips = await self._resolve_youtube_restricted_ips()
            return self._build_safesearch_a_response(request, ips, YOUTUBE_RESTRICT_CNAME)
        return self._build_nodata_response(request)

    def _handle_youtube_restricted(
        self,
        request: dns.message.Message,
        domain: str,
        rdtype: int
    ) -> Optional[dns.message.Message]:
        """Synchronous YouTube Restricted Mode evaluator."""
        if not (policy_engine.youtube_restricted_enabled and is_youtube_domain(domain)):
            return None
        if rdtype == dns.rdatatype.A:
            return self._build_safesearch_a_response(request, YOUTUBE_RESTRICT_FALLBACK_IP, YOUTUBE_RESTRICT_CNAME)
        return self._build_nodata_response(request)

    async def _resolve_upstream(self, request: dns.message.Message) -> Optional[dns.message.Message]:
        shield_info = upstream_manager.get_shield_upstream_info()
        primary = shield_info.get("primary_ip") or "1.1.1.1"
        secondary = shield_info.get("secondary_ip") or "1.0.0.1"
        doh_url = shield_info.get("doh_url")

        upstreams: List[str] = []
        for candidate in (primary, secondary):
            if candidate and is_valid_ipv4(candidate) and candidate not in upstreams:
                upstreams.append(candidate)
        if not upstreams:
            upstreams = ["1.1.1.1", "1.0.0.1"]

        loop = asyncio.get_running_loop()
        executor = self._get_executor()
        last_error_resp: Optional[dns.message.Message] = None

        # 1. Try configured UDP/53 (with automatic TCP/53 fallback on truncation or error)
        for upstream in upstreams:
            try:
                resp = await loop.run_in_executor(
                    executor,
                    lambda u=upstream: self._sync_resolve_udp(request, u, timeout=1.2)
                )
                if resp:
                    if resp.flags & dns.flags.TC:
                        try:
                            tcp_resp = await loop.run_in_executor(
                                executor,
                                lambda u=upstream: dns.query.tcp(request, u, timeout=1.5)
                            )
                            if tcp_resp:
                                resp = tcp_resp
                        except Exception:
                            pass
                    if resp.rcode() in (dns.rcode.NOERROR, dns.rcode.NXDOMAIN):
                        return resp
                    last_error_resp = resp
                    continue
            except Exception:
                try:
                    resp = await loop.run_in_executor(
                        executor,
                        lambda u=upstream: dns.query.tcp(request, u, timeout=1.5)
                    )
                    if resp and resp.rcode() in (dns.rcode.NOERROR, dns.rcode.NXDOMAIN):
                        return resp
                    if resp:
                        last_error_resp = resp
                except Exception:
                    continue

        # 2. Fallback to DNS-over-HTTPS (port 443) using direct IP if UDP/TCP 53 is blocked by network/ISP
        doh_ip_urls = []
        if primary == "94.140.14.15":
            doh_ip_urls.append("https://94.140.14.15/dns-query")
        elif primary == "94.140.14.14":
            doh_ip_urls.append("https://94.140.14.14/dns-query")
        elif primary in ("1.1.1.1", "1.0.0.1"):
            doh_ip_urls.append("https://1.1.1.1/dns-query")
        elif doh_url and primary:
            # Avoid DNS loop: only use direct-IP DoH endpoints
            pass
        if "https://1.1.1.1/dns-query" not in doh_ip_urls and not shield_info.get("overrides_local_toggles"):
            doh_ip_urls.append("https://1.1.1.1/dns-query")

        wire_q = request.to_wire()
        for url in doh_ip_urls:
            try:
                async with httpx.AsyncClient(timeout=2.0) as client:
                    r = await client.post(
                        url,
                        content=wire_q,
                        headers={
                            "Content-Type": "application/dns-message",
                            "Accept": "application/dns-message",
                        },
                    )
                if r.status_code == 200 and "dns-message" in r.headers.get("content-type", "").lower():
                    doh_resp = dns.message.from_wire(r.content)
                    doh_resp.id = request.id
                    if doh_resp.rcode() in (dns.rcode.NOERROR, dns.rcode.NXDOMAIN):
                        return doh_resp
            except Exception:
                continue

        # 3. Last-resort fallback to captured adapter DHCP DNS (keeps captive portals & local router DNS alive)
        for dhcp_ip in self._fallback_dhcp_ips:
            if dhcp_ip in upstreams:
                continue
            try:
                resp = await loop.run_in_executor(
                    executor,
                    lambda u=dhcp_ip: self._sync_resolve_udp(request, u, timeout=1.2)
                )
                if resp and resp.rcode() in (dns.rcode.NOERROR, dns.rcode.NXDOMAIN):
                    return resp
            except Exception:
                continue

        return last_error_resp

    def _sync_resolve_udp(self, request: dns.message.Message, upstream: str, timeout: float = 1.2) -> Optional[dns.message.Message]:
        """Performs UDP upstream resolution with Windows SIO_UDP_CONNRESET socket protection."""
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            if sys.platform == "win32":
                try:
                    sock.ioctl(SIO_UDP_CONNRESET, False)
                except Exception:
                    pass
            sock.settimeout(timeout)
            return dns.query.udp(request, upstream, timeout=timeout, sock=sock)
        finally:
            try:
                sock.close()
            except Exception:
                pass

    def _enqueue_log(self, domain: str, rdtype: int, decision: str, reason: Optional[str], client_ip: str):
        """Pushes query log to non-blocking bounded queue to decouple logging from packet hot path."""
        try:
            try:
                type_str = dns.rdatatype.to_text(rdtype)
            except Exception:
                type_str = str(rdtype)

            item = {
                "timestamp_utc": time_authority.now(),
                "domain": domain,
                "query_type": type_str,
                "decision": decision,
                "reason": reason,
                "client_ip": client_ip,
            }
            if self._log_queue.full():
                try:
                    self._log_queue.get_nowait()  # Evict oldest log if queue is full
                except asyncio.QueueEmpty:
                    pass
            self._log_queue.put_nowait(item)
        except Exception as e:
            logger.debug(f"Could not enqueue DNS log: {e}")

    async def _log_worker(self):
        """Background worker that flushes queued query logs in batches to SQLite and MongoDB."""
        while True:
            try:
                await asyncio.sleep(1.0)
                await self._flush_log_queue_once()
            except asyncio.CancelledError:
                break
            except Exception as e:
                logger.debug(f"DNS query log worker batch error: {e}")

    async def _flush_log_queue_once(self):
        """Drains up to 100 items from queue and writes them in a single SQLite transaction."""
        batch = []
        while not self._log_queue.empty() and len(batch) < 100:
            try:
                batch.append(self._log_queue.get_nowait())
            except asyncio.QueueEmpty:
                break

        if not batch:
            return

        # 1. Batch insert into SQLite
        try:
            async with AsyncSessionFactory() as session:
                models = [
                    DnsQueryLogModel(
                        timestamp_utc=item["timestamp_utc"],
                        domain=item["domain"],
                        query_type=item["query_type"],
                        decision=item["decision"],
                        reason=item["reason"],
                        client_ip=item["client_ip"],
                    )
                    for item in batch
                ]
                session.add_all(models)
                await session.commit()
        except Exception as e:
            logger.debug(f"Failed to batch write DNS query logs to SQLite: {e}")

        # 2. Fire and forget MongoDB replication
        try:
            async def _mongo_write(items):
                db = get_mongo_db()
                if db is not None:
                    await db.dns_query_logs.insert_many(items, ordered=False)

            fire_and_forget_mongo(_mongo_write(batch))
        except Exception:
            pass

    async def _handle_tcp_client(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter):
        try:
            peer = writer.get_extra_info("peername")
            client_ip = peer[0] if peer else "127.0.0.1"
            while True:
                try:
                    length_bytes = await asyncio.wait_for(reader.readexactly(2), timeout=5.0)
                except asyncio.IncompleteReadError:
                    break
                length = int.from_bytes(length_bytes, "big")
                if length <= 0 or length > 65535:
                    break
                data = await asyncio.wait_for(reader.readexactly(length), timeout=5.0)

                resp_data = await self.handle_query(data, client_ip)
                if resp_data:
                    writer.write(len(resp_data).to_bytes(2, "big") + resp_data)
                    await writer.drain()
        except Exception as e:
            logger.debug(f"TCP DNS error: {e}")
        finally:
            try:
                writer.close()
                await writer.wait_closed()
            except Exception:
                pass


class _DnsUdpProtocol(asyncio.DatagramProtocol):
    def __init__(self, server: AsyncDnsServer):
        self.server = server
        self.transport = None

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data: bytes, addr):
        client_ip = addr[0]
        asyncio.create_task(self._process_datagram(data, addr, client_ip))

    def error_received(self, exc):
        logger.debug(f"UDP datagram error: {exc}")

    def connection_lost(self, exc):
        logger.debug(f"UDP datagram transport closed: {exc}")

    async def _process_datagram(self, data: bytes, addr, client_ip: str):
        response_data = await self.server.handle_query(data, client_ip)
        if response_data and self.transport and not self.transport.is_closing():
            try:
                self.transport.sendto(response_data, addr)
            except Exception as e:
                logger.debug(f"Failed to send UDP DNS response to {addr}: {e}")


dns_server = AsyncDnsServer()
