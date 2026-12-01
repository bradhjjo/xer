"""Optional tool details from the same display fields as the short previews."""

import json
import re

LIMIT = 16 * 1024
DETAIL_KEYS = ("inputDetail", "inputTruncated", "outputDetail", "outputTruncated")

# These are transcript/structured content envelopes, not arbitrary tool text.
_PRIVATE = re.compile(
    r"<(?P<tag>system-reminder|claude-code-hook[\w-]*|user-prompt-submit-hook[\w-]*)\b[^<>]*?"
    r"(?:/>|>.*?(?:</(?P=tag)\s*>|\Z))", re.DOTALL
)
_DATA_URI = re.compile(r"data:[\w.+/-]+(?:;[^;,\s\"']+)*;base64,[A-Za-z0-9+/=_-]+", re.IGNORECASE)
_PRIVATE_TYPES = {
    "image", "imageurl", "inputimage", "outputimage", "inlineimage", "document", "file", "inputfile", "attachment",
    "audio", "inputaudio", "outputaudio", "resource", "resourcelink", "embeddedresource", "blob",
    "base64", "thinking", "redactedthinking", "reasoning", "system", "systemprompt",
}
_PRIVATE_KEYS = {"attachments", "images", "base64", "blob", "b64_json", "image_url", "system_prompt",
                 "systemPrompt", "system_reminder", "thinking", "reasoning", "_meta"}


def _clean(value):
    if isinstance(value, str):
        return _DATA_URI.sub("[attachment omitted]", _PRIVATE.sub("", value))
    if isinstance(value, list):
        return [part for raw in value if (part := _clean(raw)) is not None or raw is None]
    if isinstance(value, dict):
        kind = value.get("type")
        if ((isinstance(kind, str) and kind.lower().replace("_", "") in _PRIVATE_TYPES) or
                value.get("role") in ("system", "developer") or
                ((value.get("mimeType") or value.get("mime_type")) and "data" in value)):
            return None
        return {key: clean for key, raw in value.items() if key not in _PRIVATE_KEYS
                if (clean := _clean(raw)) is not None or raw is None}
    return value


def display_text(value, *, compact=False):
    """Keep literal formatting; inspect serialized structured payloads for non-text blocks too."""
    separators = (",", ":") if compact else None
    try:
        if isinstance(value, str):
            if value.lstrip().startswith(("{", "[")):
                try:
                    parsed = json.loads(value)
                except ValueError:
                    pass
                else:
                    safe = _clean(parsed)
                    if safe != parsed:
                        return json.dumps(safe, ensure_ascii=False, separators=separators) if safe else None
            return _clean(value)
        safe = _clean(value)
        if safe is None or (not safe and safe != value):
            return None
        return json.dumps(safe, ensure_ascii=False, separators=separators)
    except RecursionError:
        return None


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
