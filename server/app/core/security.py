"""
Lemon Security & Cryptographic Utilities.
Handles PBKDF2-HMAC-SHA256 passcode hashing, verification, and tamper detection.
"""
import hashlib
import secrets
import time
from typing import Tuple
from app.core.config import settings

def generate_salt(length: int = 16) -> str:
    """Generate a cryptographically secure hex salt."""
    return secrets.token_hex(length)

def hash_passcode(passcode: str, salt_hex: str | None = None) -> Tuple[str, str]:
    """
    Hash a passcode using PBKDF2-HMAC-SHA256.
    Returns (hash_hex, salt_hex).
    """
    if not salt_hex:
        salt_hex = generate_salt(16)
    
    salt_bytes = bytes.fromhex(salt_hex)
    hash_bytes = hashlib.pbkdf2_hmac(
        hash_name="sha256",
        password=passcode.encode("utf-8"),
        salt=salt_bytes,
        iterations=settings.PBKDF2_ITERATIONS,
        dklen=32
    )
    return hash_bytes.hex(), salt_hex

def verify_passcode(passcode: str, stored_hash_hex: str, salt_hex: str) -> bool:
    """Verify an input passcode against a stored hash using constant-time comparison."""
    if not passcode or not stored_hash_hex or not salt_hex:
        return False
    try:
        computed_hash, _ = hash_passcode(passcode, salt_hex)
        return secrets.compare_digest(computed_hash, stored_hash_hex)
    except Exception:
        return False

class TimeAuthority:
    """
    Time authority using UTC wall clock combined with monotonic clock.
    Tracks time deltas to detect backwards system clock manipulation.
    """
    def __init__(self):
        self._last_wall = time.time()
        self._last_monotonic = time.monotonic()

    def now(self) -> float:
        """Returns current UTC timestamp in seconds."""
        current_wall = time.time()
        current_mono = time.monotonic()

        mono_delta = current_mono - self._last_monotonic
        wall_delta = current_wall - self._last_wall

        # If wall clock jumped backward significantly (> 5 seconds), monotonic delta takes precedence
        if wall_delta < -5.0:
            adjusted = self._last_wall + max(0.0, mono_delta)
            self._last_wall = adjusted
            self._last_monotonic = current_mono
            return adjusted

        self._last_wall = current_wall
        self._last_monotonic = current_mono
        return current_wall

    def now_ms(self) -> int:
        return int(self.now() * 1000)

time_authority = TimeAuthority()
