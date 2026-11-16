"""
Lemon Keyset Pagination Utilities.
Provides stable, opaque, URL-safe cursor encoding and decoding for high-throughput
historical activity event and session streams.
"""
import base64
import json
from typing import Tuple, Any, Optional

def encode_cursor(timestamp_utc: float, tiebreaker_id: Any) -> str:
    """
    Encodes a (timestamp_utc, id) tuple into a URL-safe base64 cursor string.
    """
    payload = [float(timestamp_utc), str(tiebreaker_id)]
    raw_bytes = json.dumps(payload).encode("utf-8")
    return base64.urlsafe_b64encode(raw_bytes).decode("ascii")

def decode_cursor(cursor_str: Optional[str]) -> Optional[Tuple[float, str]]:
    """
    Decodes a URL-safe cursor string into (timestamp_utc, tiebreaker_id).
    Raises ValueError if cursor format is invalid.
    """
    if not cursor_str:
        return None

    try:
        raw_bytes = base64.urlsafe_b64decode(cursor_str.encode("ascii"))
        payload = json.loads(raw_bytes.decode("utf-8"))
        if not isinstance(payload, list) or len(payload) != 2:
            raise ValueError("Cursor must be a 2-element array [timestamp, id]")
        timestamp_utc = float(payload[0])
        tiebreaker_id = str(payload[1])
        return timestamp_utc, tiebreaker_id
    except Exception as exc:
        raise ValueError(f"Malformed pagination cursor: {exc}") from exc
