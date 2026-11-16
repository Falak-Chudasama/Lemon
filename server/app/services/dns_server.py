"""
Lemon DNS Server.
Asynchronous UDP/TCP DNS interceptor with RFC 1035 NXDOMAIN synthesis,
local caching, CNAME cloaking checks, and upstream failover resolution.
"""
import asyncio
import logging
import socket
import dns.message
import dns.query
import dns.rcode
import dns.rdatatype
import dns.rrset
from typing import Optional, Tuple
from app.core.config import settings
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority
from app.models.db_models import DnsQueryLogModel
from app.services.dns_engine import policy_engine, PolicyDecision
from app.services.quarantine_manager import quarantine_manager
from app.services.upstream_manager import upstream_manager

logger = logging.getLogger("lemon.dns_server")

class DnsCache:
    def __init__(self, ttl_seconds: int = 300):
        self.ttl = ttl_seconds
        self.cache: dict[Tuple[str, int], Tuple[dns.message.Message, float]] = {}

    def get(self, domain: str, rdtype: int) -> Optional[dns.message.Message]:
        now = time_authority.now()
        key = (domain.lower(), rdtype)
        if key in self.cache:
            msg, expiry = self.cache[key]
            if now < expiry:
                return msg
            else:
                del self.cache[key]
        return None

    def put(self, domain: str, rdtype: int, response: dns.message.Message):
        now = time_authority.now()
        # Find minimum TTL in answer
        min_ttl = self.ttl
        for rrset in response.answer:
            if rrset.ttl > 0:
                min_ttl = min(min_ttl, rrset.ttl)
        self.cache[(domain.lower(), rdtype)] = (response, now + min_ttl)

class AsyncDnsServer:
    def __init__(self, host: str = settings.DNS_HOST, port: int = settings.DNS_PORT):
        self.host = host
        self.port = port
        self.cache = DnsCache()
        self.is_running = False
        self.total_queries = 0
        self.blocked_queries = 0
        self._udp_transport = None
        self._tcp_server = None

    def set_port(self, port: int):
        self.port = port

    async def start(self):
        """Starts both UDP and TCP DNS listeners."""
        if self.is_running:
            return

        loop = asyncio.get_running_loop()
        try:
            # Bind UDP listener
            transport, _ = await loop.create_datagram_endpoint(
                lambda: _DnsUdpProtocol(self),
                local_addr=(self.host, self.port)
            )
            self._udp_transport = transport

            # Bind TCP listener
            self._tcp_server = await asyncio.start_server(
                self._handle_tcp_client,
                host=self.host,
                port=self.port
            )
            self.is_running = True
            logger.info(f"Lemon DNS Resolver successfully listening on {self.host}:{self.port} (UDP & TCP)")
        except Exception as e:
            logger.error(f"Failed to bind authoritative DNS on {self.host}:{self.port}: {e}")
            self.is_running = False
            raise

    async def stop(self):
        self.is_running = False
        if self._udp_transport:
            self._udp_transport.close()
            self._udp_transport = None
        if self._tcp_server:
            self._tcp_server.close()
            await self._tcp_server.wait_closed()
            self._tcp_server = None
        logger.info("Lemon DNS Resolver stopped.")

    async def handle_query(self, query_data: bytes, client_ip: str) -> Optional[bytes]:
        """Core DNS query evaluation and resolution pipeline."""
        self.total_queries += 1
        try:
            request = dns.message.from_wire(query_data)
        except Exception as e:
            logger.debug(f"Invalid DNS wire format from {client_ip}: {e}")
            return None

        if not request.question:
            return None

        question = request.question[0]
        domain = question.name.to_text().rstrip(".")
        rdtype = question.rdtype

        # 1. Evaluate Quarantine first (Highest behavioral priority)
        if quarantine_manager.is_domain_quarantined(domain):
            self.blocked_queries += 1
            await self._log_query(domain, rdtype, "BLOCK_USER", "quarantine_enforced", client_ip)
            return self._build_nxdomain_response(request).to_wire()

        # 2. Evaluate Domain Policy Engine
        decision, reason = policy_engine.evaluate(domain)
        if decision != PolicyDecision.ALLOW:
            self.blocked_queries += 1
            await self._log_query(domain, rdtype, decision.value, reason, client_ip)
            return self._build_nxdomain_response(request).to_wire()

        # 3. Check Cache
        cached_resp = self.cache.get(domain, rdtype)
        if cached_resp:
            resp = dns.message.from_wire(cached_resp.to_wire())
            resp.id = request.id
            return resp.to_wire()

        # 4. Resolve via Upstream
        response = await self._resolve_upstream(request)
        if response:
            # 5. CNAME Cloaking Check: Inspect CNAMEs in answer
            for rrset in response.answer:
                if rrset.rdtype == dns.rdatatype.CNAME:
                    cname_target = rrset[0].target.to_text().rstrip(".")
                    cname_decision, cname_reason = policy_engine.evaluate(cname_target)
                    if cname_decision != PolicyDecision.ALLOW:
                        self.blocked_queries += 1
                        await self._log_query(domain, rdtype, cname_decision.value, f"cname_cloaked:{cname_reason}", client_ip)
                        return self._build_nxdomain_response(request).to_wire()

            self.cache.put(domain, rdtype, response)
            await self._log_query(domain, rdtype, "ALLOW", "upstream_resolved", client_ip)
            return response.to_wire()

        # If upstream fails, synthesize SERVFAIL
        servfail = dns.message.make_response(request)
        servfail.set_rcode(dns.rcode.SERVFAIL)
        return servfail.to_wire()

    def _build_nxdomain_response(self, request: dns.message.Message) -> dns.message.Message:
        """RFC 1035 NXDOMAIN response synthesis for blocked domains."""
        response = dns.message.make_response(request)
        response.set_rcode(dns.rcode.NXDOMAIN)
        response.flags |= dns.flags.AA  # Authoritative answer
        return response

    async def _resolve_upstream(self, request: dns.message.Message) -> Optional[dns.message.Message]:
        shield_info = upstream_manager.get_shield_upstream_info()
        primary = shield_info.get("primary_ip") or "94.140.14.15"
        secondary = shield_info.get("secondary_ip") or "94.140.15.16"

        upstreams = [primary]
        if secondary and secondary not in upstreams:
            upstreams.append(secondary)

        loop = asyncio.get_running_loop()

        for upstream in upstreams:
            try:
                # Resolve via UDP asynchronously in executor
                resp = await loop.run_in_executor(
                    None,
                    lambda u=upstream: dns.query.udp(request, u, timeout=1.5)
                )
                if resp:
                    return resp
            except Exception:
                try:
                    # Fallback to TCP if truncated or UDP error
                    resp = await loop.run_in_executor(
                        None,
                        lambda u=upstream: dns.query.tcp(request, u, timeout=1.5)
                    )
                    if resp:
                        return resp
                except Exception:
                    continue
        return None

    async def _log_query(self, domain: str, rdtype: int, decision: str, reason: Optional[str], client_ip: str):
        try:
            type_str = dns.rdatatype.to_text(rdtype)
        except Exception:
            type_str = str(rdtype)

        try:
            async with AsyncSessionFactory() as session:
                log_entry = DnsQueryLogModel(
                    timestamp_utc=time_authority.now(),
                    domain=domain,
                    query_type=type_str,
                    decision=decision,
                    reason=reason,
                    client_ip=client_ip
                )
                session.add(log_entry)
                await session.commit()
        except Exception as e:
            logger.debug(f"Failed to log DNS query: {e}")

    async def _handle_tcp_client(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter):
        try:
            client_ip = writer.get_extra_info("peername")[0]
            # TCP DNS prefix is 2 bytes length
            length_bytes = await reader.readexactly(2)
            length = int.from_bytes(length_bytes, "big")
            data = await reader.readexactly(length)

            resp_data = await self.handle_query(data, client_ip)
            if resp_data:
                writer.write(len(resp_data).to_bytes(2, "big") + resp_data)
                await writer.drain()
        except Exception as e:
            logger.debug(f"TCP DNS error: {e}")
        finally:
            writer.close()
            await writer.wait_closed()

class _DnsUdpProtocol(asyncio.DatagramProtocol):
    def __init__(self, server: AsyncDnsServer):
        self.server = server
        self.transport = None

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data: bytes, addr):
        client_ip = addr[0]
        asyncio.create_task(self._process_datagram(data, addr, client_ip))

    async def _process_datagram(self, data: bytes, addr, client_ip: str):
        response_data = await self.server.handle_query(data, client_ip)
        if response_data and self.transport:
            self.transport.sendto(response_data, addr)

dns_server = AsyncDnsServer()
