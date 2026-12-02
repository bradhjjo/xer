"""Read inline user images from known log records, never from paths or URLs."""

from base64 import b64decode
from binascii import Error as Base64Error
from dataclasses import dataclass
from hashlib import sha256
from io import BytesIO
from itertools import islice
import json
import os
import stat

from PIL import Image, ImageOps


MAX_IMAGES = 4
MAX_IMAGE_BYTES = 8 * 1024 * 1024
MAX_ENCODED_BYTES = 4 * ((MAX_IMAGE_BYTES + 2) // 3)
MAX_LOG_LINE_BYTES = 48 * 1024 * 1024
MAX_PIXELS = 16 * 1024 * 1024
THUMB_EDGE = 512
MAX_THUMB_BYTES = 2 * 1024 * 1024
FORMATS = {"image/png": "PNG", "image/jpeg": "JPEG", "image/webp": "WEBP", "image/gif": "GIF"}
DECODE_ERRORS = (OSError, ValueError, SyntaxError, OverflowError, Image.DecompressionBombError)


def blocks(value):
    return (block for block in value if isinstance(block, dict)) if isinstance(value, list) else ()


def data_uri(value):
    if isinstance(value, str) and value.startswith("data:image/"):
        # Bound the search and slice only valid inline data URIs, never remote URLs.
        comma = value.find(",", 0, 32)
        if comma != -1 and value[comma - 7:comma] == ";base64" and len(value) - comma - 1 <= MAX_ENCODED_BYTES:
            return value[5:comma - 7], value[comma + 1:]
    return None, None


def sources(agent, record):
    message = record.get("message")
    if agent == "claude" and record.get("type") == "user" and isinstance(message, dict):
        for block in blocks(message.get("content")):
            source = block.get("source")
            if block.get("type") == "image" and isinstance(source, dict) and source.get("type") == "base64":
                yield source.get("media_type"), source.get("data")
    elif agent == "pi" and record.get("type") == "message" and isinstance(message, dict) and message.get("role") == "user":
        for block in blocks(message.get("content")):
            if block.get("type") == "image":
                yield block.get("mimeType"), block.get("data")
    elif agent == "codex" and record.get("type") == "event_msg" and isinstance(payload := record.get("payload"), dict):
        if payload.get("type") == "user_message" and isinstance(images := payload.get("images"), list):
            yield from map(data_uri, images)
        elif payload.get("type") == "item_completed" and isinstance(item := payload.get("item"), dict) and item.get("type") == "UserMessage":
            for block in blocks(item.get("content")):
                if block.get("type") in ("Image", "image", "input_image"):
                    yield data_uri(block.get("image_url", block.get("url")))


def candidates(agent, record):
    return islice(((mime, data) for mime, data in sources(agent, record)
                   if isinstance(mime, str) and mime in FORMATS and isinstance(data, str)
                   and 0 < len(data) <= MAX_ENCODED_BYTES and len(data) % 4 == 0 and data.isascii()), MAX_IMAGES)


@dataclass(frozen=True)
class ImageRef:
    offset: int
    index: int
    digest: bytes
    mime: str
    size: tuple


def image_refs(agent, record, offset):
    refs = []
    for index, (mime, data) in enumerate(candidates(agent, record)):
        try:
            prefix = b64decode(data[:16 * 1024], validate=True)
        except Base64Error:
            continue
        try:
            # Inspect only the header during tailing; payload validation happens on GET.
            with Image.open(BytesIO(prefix), formats=[FORMATS[mime]]) as image:
                if image.width * image.height > MAX_PIXELS:
                    continue
                size = image.size
        except Image.DecompressionBombError:
            continue
        except DECODE_ERRORS:
            # WebP and files with large metadata may need more than the prefix.
            size = ()
        refs.append(ImageRef(offset, index, sha256(data.encode("ascii")).digest(), mime, size))
    return tuple(refs)


def open_log(path):
    # An entry could have been replaced by a FIFO since resolution.
    return open(path, "rb", opener=lambda name, flags: os.open(name, flags | os.O_NONBLOCK))


def read_image(path, identity, agent, ref, original):
    """Return (content type, bytes) if the referenced entry still supplies a valid image."""
    try:
        with open_log(path) as source:
            info = os.fstat(source.fileno())
            if not stat.S_ISREG(info.st_mode) or (info.st_dev, info.st_ino) != identity:
                return None
            source.seek(ref.offset)
            line = source.readline(MAX_LOG_LINE_BYTES + 1)
        if not line.endswith(b"\n") or len(line) > MAX_LOG_LINE_BYTES:
            return None
        record = json.loads(line)
        if not isinstance(record, dict):
            return None
        found = next(islice(candidates(agent, record), ref.index, None), None)
        if found is None or found[0] != ref.mime:
            return None
        encoded = found[1].encode("ascii")
        if sha256(encoded).digest() != ref.digest:
            return None
        del line, record, found
        data = b64decode(encoded, validate=True)
        del encoded
        if len(data) > MAX_IMAGE_BYTES:
            return None
        with Image.open(BytesIO(data), formats=[FORMATS[ref.mime]]) as image:
            if image.width * image.height > MAX_PIXELS:
                return None
            image.load()
            if original:
                return ref.mime, data
            # Resample palette images in color and keep transparency. Never pass source metadata through.
            mode = "RGBA" if "A" in image.getbands() or "transparency" in image.info else "RGB"
            ImageOps.exif_transpose(image, in_place=True)
            if image.mode != mode:
                image = image.convert(mode)
            image.thumbnail((THUMB_EDGE, THUMB_EDGE), Image.Resampling.LANCZOS)
            image.info.clear()
            output = BytesIO()
            image.save(output, "PNG")
            if output.tell() <= MAX_THUMB_BYTES:
                return "image/png", output.getvalue()
    except (*DECODE_ERRORS, Base64Error, RecursionError):
        return None
    return None
