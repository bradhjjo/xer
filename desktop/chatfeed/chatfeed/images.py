"""Read inline images from known log records, never from paths or URLs."""

from base64 import b64decode
from binascii import Error as Base64Error
from dataclasses import dataclass
from hashlib import sha256
from io import BytesIO
from itertools import islice
import json
import os
import stat

try:
    from PIL import Image, ImageOps
except ImportError:
    Image = ImageOps = None


MAX_IMAGES = 4
MAX_IMAGE_BYTES = 8 * 1024 * 1024
MAX_ENCODED_BYTES = 4 * ((MAX_IMAGE_BYTES + 2) // 3)
MAX_LOG_LINE_BYTES = 48 * 1024 * 1024
MAX_PIXELS = 16 * 1024 * 1024
THUMB_EDGE = 512
MAX_THUMB_BYTES = 2 * 1024 * 1024
FORMATS = {"image/png": "PNG", "image/jpeg": "JPEG", "image/webp": "WEBP", "image/gif": "GIF"}
DECODE_ERRORS = (OSError, ValueError, SyntaxError, OverflowError)
if Image is not None:
    DECODE_ERRORS += (Image.DecompressionBombError,)


def image_mime(data):
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png"
    if data.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if data.startswith((b"GIF87a", b"GIF89a")):
        return "image/gif"
    if data.startswith(b"RIFF") and data[8:12] == b"WEBP":
        return "image/webp"


def jpeg_size(data):
    offset = 2  # Skip SOI; dimensions are in the first Start of Frame segment.
    while offset < len(data) and data[offset] == 0xff:
        offset += 1
        while offset < len(data) and data[offset] == 0xff:
            offset += 1
        if offset + 3 > len(data):
            return ()
        marker = data[offset]
        if marker in (0, 0xd8, 0xd9, 0xda):
            return ()
        length = int.from_bytes(data[offset + 1:offset + 3], "big")
        if 0xc0 <= marker <= 0xcf and marker not in (0xc4, 0xc8, 0xcc):
            if length >= 8 and offset + 8 <= len(data):
                return (int.from_bytes(data[offset + 6:offset + 8], "big"),
                        int.from_bytes(data[offset + 4:offset + 6], "big"))
            return ()
        if length < 2:
            return ()
        offset += 1 + length
    return ()


def image_size(data, mime):
    if mime == "image/png" and len(data) >= 24 and data[8:16] == b"\x00\x00\x00\rIHDR":
        return int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big")
    if mime == "image/gif" and len(data) >= 10:
        return int.from_bytes(data[6:8], "little"), int.from_bytes(data[8:10], "little")
    if mime == "image/jpeg":
        return jpeg_size(data)
    if mime == "image/webp":
        chunk = data[12:16]
        if chunk == b"VP8X" and len(data) >= 30:
            return (1 + int.from_bytes(data[24:27], "little"),
                    1 + int.from_bytes(data[27:30], "little"))
        if chunk == b"VP8L" and len(data) >= 25 and data[20] == 0x2f:
            bits = int.from_bytes(data[21:25], "little")
            return (bits & 0x3fff) + 1, ((bits >> 14) & 0x3fff) + 1
        if chunk == b"VP8 " and len(data) >= 30 and data[23:26] == b"\x9d\x01\x2a":
            return (int.from_bytes(data[26:28], "little") & 0x3fff,
                    int.from_bytes(data[28:30], "little") & 0x3fff)
    return ()


def safe_size(size):
    return size and min(size) > 0 and size[0] * size[1] <= MAX_PIXELS


def blocks(value):
    return (block for block in value if isinstance(block, dict)) if isinstance(value, list) else ()


def data_uri(value):
    if isinstance(value, str) and value.startswith("data:image/"):
        # Bound the search and slice only valid inline data URIs, never remote URLs.
        comma = value.find(",", 0, 32)
        if comma != -1 and value[comma - 7:comma] == ";base64" and len(value) - comma - 1 <= MAX_ENCODED_BYTES:
            return value[5:comma - 7], value[comma + 1:]
    return None, None


def sources(agent, record, group):
    message = record.get("message")
    if agent == "claude" and record.get("type") == "user" and isinstance(message, dict):
        if group is None:
            content = message.get("content")
        else:
            result = next((block for block in blocks(message.get("content"))
                           if block.get("type") == "tool_result" and block.get("tool_use_id") == group), {})
            content = result.get("content")
        for block in blocks(content):
            source = block.get("source")
            if block.get("type") == "image" and isinstance(source, dict) and source.get("type") == "base64":
                yield source.get("media_type"), source.get("data")
    elif (agent in ("pi", "omp") and record.get("type") == "message" and isinstance(message, dict)
          and message.get("role") in ("user", "toolResult")):
        for block in blocks(message.get("content")):
            if block.get("type") == "image":
                yield block.get("mimeType"), block.get("data")
    elif agent == "codex" and isinstance(payload := record.get("payload"), dict):
        if record.get("type") == "event_msg":
            if payload.get("type") == "user_message" and isinstance(images := payload.get("images"), list):
                yield from map(data_uri, images)
            elif payload.get("type") == "item_completed" and isinstance(item := payload.get("item"), dict):
                result = item.get("result")
                yield from codex_images(item.get("content") if item.get("type") == "UserMessage" else
                                       result.get("content") if isinstance(result, dict) else item.get("content_items"))
        elif record.get("type") == "response_item" and payload.get("type") in ("function_call_output", "custom_tool_call_output"):
            output = payload.get("output")
            yield from codex_images(output.get("content") if isinstance(output, dict) else output)
    elif agent == "antigravity" and record.get("type") == "GENERIC":
        yield from codex_images(record.get("content"))
        result = record.get("result")
        if isinstance(result, dict):
            yield from codex_images(result.get("content"))


def codex_images(content):
    for block in blocks(content):
        if block.get("type") in ("Image", "image", "input_image", "output_image", "InputImage"):
            url = block.get("image_url", block.get("url"))
            if isinstance(url, dict):
                url = url.get("url")
            if isinstance(url, str):
                yield data_uri(url)
            else:
                yield block.get("mimeType", block.get("media_type")), block.get("data")


def candidates(agent, record, group):
    return islice(((mime, data) for mime, data in sources(agent, record, group)
                   if isinstance(mime, str) and mime in FORMATS and isinstance(data, str)
                   and 0 < len(data) <= MAX_ENCODED_BYTES and len(data) % 4 == 0 and data.isascii()), MAX_IMAGES)


@dataclass(frozen=True)
class ImageRef:
    offset: int
    index: int
    digest: bytes
    mime: str
    size: tuple
    group: str = None


def image_refs(agent, record, offset, *, group=None):
    refs = []
    for index, (mime, data) in enumerate(candidates(agent, record, group)):
        try:
            prefix = b64decode(data[:16 * 1024], validate=True)
        except Base64Error:
            continue
        if image_mime(prefix) != mime:
            continue
        # A JPEG can have large metadata before its frame header. GET checks the full header.
        size = image_size(prefix, mime)
        if size and not safe_size(size):
            continue
        refs.append(ImageRef(offset, index, sha256(data.encode("ascii")).digest(), mime, size, group))
    return tuple(refs)


def open_log(path):
    # An entry could have been replaced by a FIFO since resolution.
    return open(path, "rb", opener=lambda name, flags: os.open(name, flags | os.O_NONBLOCK))


def read_image(path, identity, agent, ref, original, square=False):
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
        found = next(islice(candidates(agent, record, ref.group), ref.index, None), None)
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
        mime = image_mime(data)
        if mime != ref.mime or not safe_size(image_size(data, mime)):
            return None
        if Image is None:
            return mime, data
        with Image.open(BytesIO(data), formats=[FORMATS[mime]]) as image:
            if not safe_size(image.size):
                return None
            image.load()
            if original:
                return mime, data
            # Resample palette images in color and keep transparency. Never pass source metadata through.
            mode = "RGBA" if "A" in image.getbands() or "transparency" in image.info else "RGB"
            ImageOps.exif_transpose(image, in_place=True)
            if image.mode != mode:
                image = image.convert(mode)
            if square:
                edge = min(*image.size, THUMB_EDGE)
                image = ImageOps.fit(image, (edge, edge), Image.Resampling.LANCZOS)
            else:
                image.thumbnail((THUMB_EDGE, THUMB_EDGE), Image.Resampling.LANCZOS)
            image.info.clear()
            output = BytesIO()
            image.save(output, "PNG")
            if output.tell() <= MAX_THUMB_BYTES:
                return "image/png", output.getvalue()
    except (*DECODE_ERRORS, Base64Error, RecursionError):
        return None
    return None
