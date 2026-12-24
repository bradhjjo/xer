"""Extract bounded, structured web search links from agent records."""

import re
from urllib.parse import urlsplit

from .detail import LIMIT, utf8_prefix

_INVALID_URL = re.compile(r'%(?![0-9a-fA-F]{2})|[<>{}"|\\^`]')


def _array(value):
    return value if isinstance(value, list) else ()


def claude_sources(result):
    groups = _array(result.get("results")) if isinstance(result, dict) else ()
    return _web_sources(entry for group in groups if isinstance(group, dict)
                       for entry in _array(group.get("content")))


def _web_sources(results):
    sources = []
    remaining = LIMIT
    for entry in results:
        if not isinstance(entry, dict):
            continue
        title, url = entry.get("title"), entry.get("url")
        if not isinstance(title, str) or not isinstance(url, str):
            continue
        title = " ".join(title.strip()[:320].split())
        if (not title or not url or len(url) > 2048
                or _INVALID_URL.search(url) or any(c.isspace() or ord(c) < 32 or ord(c) == 127 for c in url)):
            continue
        try:
            parsed = urlsplit(url)
            if (parsed.scheme not in ("http", "https") or not parsed.hostname
                    or parsed.username is not None or "%" in parsed.netloc
                    or parsed.netloc.endswith(":") or parsed.port == 0):
                continue
            url_size = len(url.encode())
            size = len(title.encode()) + url_size + 32
            if url_size > 2048:
                continue
        except ValueError:
            continue
        if size > remaining:
            break
        sources.append({"title": title, "url": url})
        remaining -= size
        if len(sources) == 24:
            break
    return sources


def codex_sources(item):
    return _web_sources(_array(item.get("results")))


def omp_sources(details):
    response = details.get("response")
    return _web_sources(_array(response.get("sources"))) if isinstance(response, dict) else []


def fit_source_details(tool):
    used = sum(len(source["title"].encode()) + len(source["url"].encode()) + 32
               for source in tool["sources"])
    remaining = 2 * LIMIT - used - len(tool.get("inputDetail", "").encode())
    if "outputDetail" in tool:
        prefix, clipped = utf8_prefix(tool["outputDetail"], remaining)
        tool["outputDetail"] = prefix
        tool["outputTruncated"] |= clipped
