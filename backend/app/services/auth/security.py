"""Password hashing, password policy, email normalization and opaque session tokens.

Password hashing is Argon2id via ``argon2-cffi`` with library-generated salts. The
parameters are the OWASP baseline (19 MiB, 2 iterations, 1 lane) — deliberately mild,
because this runs on a laptop next to the development server.

Nothing here logs or returns a password or a token in clear text beyond the moment a
token is minted for the caller.
"""

from __future__ import annotations

import asyncio
import hashlib
import hmac
import re
import secrets
import unicodedata

from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerifyMismatchError, VerificationError

from app.core.errors import ApiError, ErrorCode

#: Policy. Minimum length does the work; there are no composition rules, so passphrases
#: and Unicode passwords are both fine. Passwords are never truncated.
MIN_PASSWORD_LENGTH = 15
MAX_PASSWORD_LENGTH = 128
MAX_EMAIL_LENGTH = 254

#: 32 bytes of CSPRNG output, URL-safe: 43 characters, ~256 bits of entropy.
TOKEN_BYTES = 32
SESSION_LIFETIME_DAYS = 30

#: Concurrent hashing is bounded so a burst of logins cannot saturate the process.
MAX_CONCURRENT_HASHES = 2
_hash_semaphore = asyncio.Semaphore(MAX_CONCURRENT_HASHES)

_hasher = PasswordHasher(
    time_cost=2,
    memory_cost=19 * 1024,  # KiB: 19 MiB
    parallelism=1,
    hash_len=32,
    salt_len=16,
)

#: A fixed hash used to spend the same work on an unknown account as on a real one, so
#: login timing does not reveal whether an email exists.
_DUMMY_HASH = _hasher.hash("dummy-password-for-timing-equalization")

#: Common and leaked passwords. Not a full breach corpus — a short, honest denylist of
#: the patterns real users pick. Comparison is case-insensitive and exact.
_COMMON_PASSWORDS: frozenset[str] = frozenset(
    {
        "password", "password1", "password123", "password1234", "passw0rd",
        "123456789012345", "123456789012345678", "12345678901234567890",
        "qwertyuiopasdfgh", "qwertyuiop123456", "letmeinletmein", "iloveyouiloveyou",
        "welcomewelcome", "adminadminadmin", "changemechangeme", "correcthorsebatterystaple",
        "thisisapassword", "mypassword12345", "wanderlenspassword", "wanderlens123456",
        "thequickbrownfox", "abcdefghijklmnop", "aaaaaaaaaaaaaaa", "1111111111111111",
    }
)

_EMAIL_PATTERN = re.compile(r"^[^@\s]+@[^@\s.]+(\.[^@\s.]+)+$")


# ------------------------------------------------------------------------------ email

def normalize_email(raw: str) -> str:
    """Canonical form used for both storage and lookup.

    trim -> NFC -> casefold. Storing only the canonical form means a "duplicate" can be
    refused by the schema's UNIQUE constraint instead of by a race-prone code check.
    """
    value = unicodedata.normalize("NFC", raw.strip()).casefold()
    if not value:
        raise invalid_request("An email address is required.")
    if len(value) > MAX_EMAIL_LENGTH or not _EMAIL_PATTERN.match(value):
        raise invalid_request("That email address does not look valid.")
    return value


# --------------------------------------------------------------------------- password

def validate_password(password: str) -> str:
    """Return the password unchanged, or raise a typed 422.

    Length is counted in code points, and the value is never trimmed or truncated: a
    space is a legitimate character.
    """
    if len(password) < MIN_PASSWORD_LENGTH:
        raise invalid_request(
            f"Choose a password of at least {MIN_PASSWORD_LENGTH} characters."
        )
    if len(password) > MAX_PASSWORD_LENGTH:
        raise invalid_request(
            f"Passwords are limited to {MAX_PASSWORD_LENGTH} characters."
        )
    if password.strip().casefold() in _COMMON_PASSWORDS:
        raise invalid_request("That password is too common. Choose something less guessable.")
    return password


async def hash_password(password: str) -> str:
    """Hash off the event loop, with bounded concurrency."""
    async with _hash_semaphore:
        return await asyncio.to_thread(_hasher.hash, password)


def hash_password_sync(password: str) -> str:
    """Synchronous hash, for seeding test fixtures and offline tooling only."""
    return _hasher.hash(password)


async def verify_password(password_hash: str, password: str) -> bool:
    """Constant-time-ish verification. Never raises for a wrong password."""
    async with _hash_semaphore:
        try:
            return await asyncio.to_thread(_hasher.verify, password_hash, password)
        except (VerifyMismatchError, VerificationError, InvalidHashError):
            return False


async def spend_dummy_verification(password: str) -> None:
    """Burn the same work for an unknown account, then fail.

    Keeps the response time of "no such user" indistinguishable from "wrong password"
    and stops an attacker from enumerating emails by stopwatch.
    """
    async with _hash_semaphore:
        try:
            await asyncio.to_thread(_hasher.verify, _DUMMY_HASH, password)
        except (VerifyMismatchError, VerificationError, InvalidHashError):
            return


def needs_rehash(password_hash: str) -> bool:
    """True when the stored hash predates the current hasher parameters."""
    try:
        return _hasher.check_needs_rehash(password_hash)
    except (InvalidHashError, VerificationError):
        return False


# --------------------------------------------------------------------------- sessions

def mint_token() -> str:
    """A new opaque bearer token. Only its hash is ever stored."""
    return secrets.token_urlsafe(TOKEN_BYTES)


def token_hash(token: str) -> str:
    """SHA-256 of the token: enough, because the token is 256 bits of CSPRNG output."""
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def same_secret(left: str, right: str) -> bool:
    return hmac.compare_digest(left, right)


# ----------------------------------------------------------------------------- errors

def invalid_request(message: str) -> ApiError:
    return ApiError(422, ErrorCode.INVALID_REQUEST, message)
