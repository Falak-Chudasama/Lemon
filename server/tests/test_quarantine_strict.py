"""
Unit tests for Lemon Strict Mode and 30-Day Domain Queue.
"""
import pytest
from app.core.security import hash_passcode, verify_passcode

def test_pbkdf2_passcode_hashing():
    passcode = "SecretFocus2026!"
    hash_hex, salt_hex = hash_passcode(passcode)

    assert hash_hex is not None
    assert salt_hex is not None
    assert len(salt_hex) == 32  # 16 bytes hex

    # Verify matching passcode
    assert verify_passcode(passcode, hash_hex, salt_hex) is True

    # Verify wrong passcode rejected
    assert verify_passcode("WrongGuess", hash_hex, salt_hex) is False
    assert verify_passcode("", hash_hex, salt_hex) is False
