import unittest

from chatfeed.detail import LIMIT
from chatfeed.parsers import DETAIL_ROWS, Parser
from tests.test_parsers import lines


def claude_search(parser, ident, metadata, name="WebSearch"):
    return parser.feed(lines(
        {"type": "assistant", "message": {"content": [
            {"type": "tool_use", "id": ident, "name": name, "input": {"query": "example"}},
        ]}},
        {"type": "user", "toolUseResult": metadata, "message": {"content": [
            {"type": "tool_result", "tool_use_id": ident, "content": "Searching completed"},
        ]}},
    ))


def codex_search(parser, ident, results):
    return parser.feed(lines({"type": "event_msg", "payload": {"type": "item_completed", "item": {
        "type": "WebSearch", "id": ident, "query": "example", "results": results,
    }}}))[0]


class SourcesTest(unittest.TestCase):
    def test_claude_uses_structured_content_only_and_caps_count(self):
        parser = Parser("claude")
        valid = [{"title": f"  Example {i}  ", "url": f"https://example.com/{i}"} for i in range(28)]
        malformed = [None, "https://example.com", {"title": 5, "url": "https://example.com"},
                     {"title": " ", "url": "https://example.com"},
                     {"title": "missing URL"}, {"title": "FTP", "url": "ftp://example.com/"}]
        metadata = {"results": ["plain text", {"content": "not an array"},
                                {"content": malformed + valid[:4]}, {"content": valid[4:]}]}
        start, end = claude_search(parser, "search", metadata)
        self.assertNotIn("sources", start["tool"])
        self.assertEqual(end["tool"]["sources"], [
            {"title": f"Example {i}", "url": f"https://example.com/{i}"} for i in range(24)])
        self.assertNotIn("sources", claude_search(parser, "other", metadata, "WebFetch")[-1]["tool"])
        self.assertNotIn("sources", claude_search(parser, "old", "plain output")[-1]["tool"])

    def test_codex_ignores_failed_records_and_bounds_lengths_and_bytes(self):
        parser = Parser("codex")
        url = "http://example.org/" + "a" * 1950
        malformed = [{"title": "Missing URL", "domain": "example.org"}, False,
                     {"title": "Bad port", "url": "https://example.org:99999"},
                     {"title": "Bad percent encoding", "url": "https://example.org/%zz"},
                     {"title": "Embedded credentials", "url": "https://abc@example.org"},
                     {"title": "Too long", "url": url + "한" * 35}]
        results = malformed + [{"title": "a" * 321, "url": url, "domain": "example.org"}] * 10
        sources = codex_search(parser, "search", results)["tool"]["sources"]
        self.assertEqual(sources, [{"title": "a" * 320, "url": url}] * 7)
        self.assertLessEqual(sum(len(s["title"]) + len(s["url"]) + 32 for s in sources), LIMIT)
        self.assertNotIn("sources", codex_search(parser, "old", {"results": []})["tool"])

    def test_omp_uses_only_structured_search_result_sources(self):
        parser = Parser("omp")
        source = {"title": "Guide", "url": "https://example.org/guide"}
        complete, denied = parser.feed(lines(
            {"type": "message", "id": "result", "parentId": None, "message": {
                "role": "toolResult", "toolName": "web_search",
                "details": {"response": {"sources": [source, {"title": "Missing URL"}]}},
            }},
            {"type": "message", "id": "error", "parentId": "result", "message": {
                "role": "toolResult", "toolName": "web_search", "isError": True,
                "details": {"response": {"sources": [source]}},
            }},
        ))
        self.assertEqual(complete["tool"]["sources"], [source])
        self.assertNotIn("sources", denied["tool"])

    def test_sources_count_toward_detail_retention_without_altering_delivered_rows(self):
        parser = Parser("codex")
        result = [{"title": "Example", "url": "https://example.org"}]
        first = codex_search(parser, "first", result)
        for i in range(DETAIL_ROWS):
            codex_search(parser, f"search-{i}", result)
        self.assertNotIn("sources", parser.items["first"]["tool"])
        self.assertEqual(first["tool"]["sources"], result)
