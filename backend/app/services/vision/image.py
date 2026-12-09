"""Server-side image validation and sanitisation (P6.3).

The client already resizes and strips metadata, but the server cannot trust that: a
different client, a bug, or a hostile caller all reach the same endpoint. Everything here
therefore re-derives the facts instead of believing the upload.

Order matters. The size check comes first (cheap, and it rejects a giant body before any
decoder allocates), then PIL verifies the *decoded* format, then the pixel ceiling is
checked, and only then is the image re-encoded -- which drops EXIF, ICC and XMP in one step
because a fresh image carries no metadata.
"""

from __future__ import annotations

import io
import logging

from PIL import Image, UnidentifiedImageError

from app.core.errors import ApiError, ErrorCode
from app.schemas.vision import (
    ALLOWED_IMAGE_MIME_TYPES,
    MAX_IMAGE_BYTES,
    MAX_IMAGE_PIXELS,
    MAX_IMAGE_SIDE,
)

logger = logging.getLogger(__name__)

#: Pillow's own bomb guard. Raised above our ceiling so we produce the error envelope
#: ourselves instead of Pillow's exception text.
Image.MAX_IMAGE_PIXELS = MAX_IMAGE_PIXELS

#: Format re-encode quality. Metadata is dropped regardless of quality.
JPEG_QUALITY = 85

def _reject(code: str, message: str) -> ApiError:
    """Caller error: never fallback-eligible, because a retry cannot fix the file."""
    return ApiError(400, code, message)

def validate_upload(*, data: bytes, content_type: str | None) -> tuple[bytes, str]:
    """Validate and sanitise an uploaded image.

    Returns ``(sanitised_bytes, mime_type)`` where the bytes are a JPEG with no metadata.
    Raises :class:`ApiError` describing the caller's mistake.
    """
    if not data:
        raise _reject(ErrorCode.INVALID_REQUEST, "The uploaded image is empty.")
    if len(data) > MAX_IMAGE_BYTES:
        raise _reject(
            ErrorCode.INVALID_REQUEST,
            f"The image is larger than the {MAX_IMAGE_BYTES // (1024 * 1024)} MiB limit.",
        )

    declared = (content_type or "").split(";")[0].strip().lower()
    if declared not in ALLOWED_IMAGE_MIME_TYPES:
        raise _reject(
            ErrorCode.INVALID_REQUEST,
            "Only JPEG, PNG or WebP images are accepted.",
        )

    # Bounded decode: the size and pixel ceilings above are the real guard, and Pillow's
    # MAX_IMAGE_PIXELS turns a bomb into a DecompressionBombError before allocation.
    try:
        with Image.open(io.BytesIO(data)) as probe:
            probe.verify()
    except Image.DecompressionBombError as exc:
        raise _reject(ErrorCode.INVALID_REQUEST, "The image dimensions are too large.") from exc
    except (UnidentifiedImageError, OSError, ValueError) as exc:
        raise _reject(ErrorCode.INVALID_REQUEST, "The file is not a decodable image.") from exc

    # verify() consumes the stream, so a second open is required to actually use the image.
    try:
        with Image.open(io.BytesIO(data)) as image:
            actual = (image.format or "").upper()
            if actual not in _ALLOWED_FORMATS:
                raise _reject(
                    ErrorCode.INVALID_REQUEST,
                    "Only JPEG, PNG or WebP images are accepted.",
                )
            width, height = image.size
            if width <= 0 or height <= 0:
                raise _reject(ErrorCode.INVALID_REQUEST, "The image has no pixels.")
            if width > MAX_IMAGE_SIDE or height > MAX_IMAGE_SIDE:
                raise _reject(ErrorCode.INVALID_REQUEST, "The image dimensions are too large.")
            if width * height > MAX_IMAGE_PIXELS:
                raise _reject(ErrorCode.INVALID_REQUEST, "The image dimensions are too large.")

            # Re-encode in memory: a new image object carries no EXIF/GPS/ICC/XMP at all.
            flat = _flatten(image)
            buffer = io.BytesIO()
            flat.save(buffer, format="JPEG", quality=JPEG_QUALITY, optimize=True)
    except Image.DecompressionBombError as exc:
        raise _reject(ErrorCode.INVALID_REQUEST, "The image dimensions are too large.") from exc
    except (UnidentifiedImageError, OSError, ValueError) as exc:
        raise _reject(ErrorCode.INVALID_REQUEST, "The file is not a decodable image.") from exc

    sanitised = buffer.getvalue()
    logger.info(
        "vision.image accepted %dx%d %s -> %d bytes jpeg (no metadata kept)",
        width,
        height,
        actual,
        len(sanitised),
    )
    return sanitised, "image/jpeg"

#: Formats Pillow is allowed to have decoded. Anything else is a caller error.
_ALLOWED_FORMATS = {"JPEG", "MPO", "PNG", "WEBP"}

def _flatten(image: Image.Image) -> Image.Image:
    """Convert to RGB, discarding alpha and any colour profile.

    Transparency is composited onto white rather than flattened to black, so a PNG with an
    alpha channel stays recognisable after the JPEG re-encode.
    """
    if image.mode in ("RGBA", "LA") or (image.mode == "P" and "transparency" in image.info):
        rgba = image.convert("RGBA")
        background = Image.new("RGB", rgba.size, (255, 255, 255))
        background.paste(rgba, mask=rgba.split()[-1])
        return background
    if image.mode == "RGB":
        # A copy is required: the original keeps its EXIF and we must not carry it over.
        return image.copy()
    return image.convert("RGB")

def strip_metadata(data: bytes) -> bytes:
    """Remove EXIF, GPS, ICC and XMP from an already-validated image.

    Re-encoding is the only reliable removal: dropping the ``exif=`` argument alone leaves
    ICC and XMP chunks in place for PNG/WebP.
    """
    with Image.open(io.BytesIO(data)) as image:
        buffer = io.BytesIO()
        _flatten(image).save(buffer, format="JPEG", quality=JPEG_QUALITY, optimize=True)
    return buffer.getvalue()

def image_facts(*, data: bytes, original_bytes: int) -> dict[str, object]:
    """Server-computed image facts for the response. Never model-authored."""
    with Image.open(io.BytesIO(data)) as image:
        width, height = image.size
    return {
        "width": width,
        "height": height,
        "bytes": len(data),
        "uploaded_bytes": original_bytes,
        "mime_type": "image/jpeg",
        # Stated explicitly so the client never has to assume it.
        "metadata_removed": True,
        "exif_present": False,
    }
