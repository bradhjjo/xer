"""Optional tool details from the same display fields as the short previews."""

import json
import re

LIMIT = 16 * 1024
DETAIL_KEYS = ("inputDetail", "inputTruncated", "outputDetail", "outputTruncated", "sources")

_DATA_URI = re.compile(
    r"(?<![\w.+-])data:(?:[\w.+-]+/[\w.+-]+)?(?:;[^;,\s\"']+)*;base64,[A-Za-z0-9+/_-]+=*", re.IGNORECASE
)


def display_text(value, *, compact=False):
    """Render already selected display data; never interpret the contents of a string."""
    if value is None:
        return None
    if not isinstance(value, str):
        try:
            value = json.dumps(value, ensure_ascii=False, separators=(",", ":") if compact else None)
        except RecursionError:
            return None
    return _DATA_URI.sub("[attachment omitted]", value)


def utf8_prefix(text, limit):
    # Only the first `limit` code points can fit. Invalid surrogate escapes in a
    # transcript are replaced rather than producing malformed UTF-8 on the wire.
    prefix = text[:limit].encode("utf-8", errors="replace")
    return prefix[:limit].decode("utf-8", errors="ignore"), len(text) > limit or len(prefix) > limit


def detail(field, text):
    if not text:
        return {}
    prefix, truncated = utf8_prefix(text, LIMIT)
    return {field + "Detail": prefix, field + "Truncated": truncated}
