"""Feed complete JSONL records to the agent parser, even across byte boundaries."""

from collections import OrderedDict
import json

from .detail import DETAIL_KEYS
from .sources import fit_source_details
from .claude import Transcript
from .codex import Rollout
from .pi import Session
from .omp import OmpSession
from .antigravity import Antigravity
from .metadata import RecentRows
from .images import MAX_LOG_LINE_BYTES


# Agent parsers retain rows for correlation. Keep at most 2 MiB of additional
# detail there (64 tools x two 16 KiB fields), independently of wire replay.
DETAIL_ROWS = 64


class Parser:
    def __init__(self, agent):
        self.agent = agent
        self.parser = {"claude": Transcript, "codex": Rollout, "pi": Session,
                       "omp": OmpSession, "antigravity": Antigravity}[agent]()
        self.items = RecentRows()
        self.detailed = OrderedDict()
        self.pending = bytearray()
        self.line_size = 0
        self.offset = 0
        self.reset = False

    def feed(self, data):
        """Collect changed items for consumers that want a list."""
        updates = []
        for row in self.iter_updates(data):
            if row is None:
                updates.clear()
            else:
                updates.append(row)
        return updates

    def take_reset(self):
        if not isinstance(self.parser, Session) or not self.parser.reset:
            return False
        self.parser.reset = False
        self.reset = True
        self.items.clear()
        self.detailed.clear()
        return True

    def lines(self, data):
        start = 0
        while start < len(data):
            newline = data.find(b"\n", start)
            end = len(data) if newline == -1 else newline + 1
            self.line_size += end - start
            if self.line_size <= MAX_LOG_LINE_BYTES:
                self.pending.extend(memoryview(data)[start:end])
            else:
                self.pending.clear()
            if newline == -1:
                break
            offset = self.offset
            self.offset += self.line_size
            self.line_size = 0
            if self.pending:
                yield offset, self.pending
                self.pending.clear()
            start = end

    def iter_updates(self, data):
        """Yield changed items, or None immediately before a branch reset."""
        self.reset = False
        for offset, line in self.lines(data):
            try:
                record = json.loads(line)
            except (ValueError, RecursionError):
                continue
            if not isinstance(record, dict):
                continue
            rows = (self.parser.consume(record, offset, len(line)) if isinstance(self.parser, Session)
                    else self.parser.consume(record, offset))
            for row in rows:
                if self.take_reset():
                    yield None
                if not isinstance(row["text"], str):
                    continue
                if not isinstance(row["ts"], str):
                    row["ts"] = None
                if not isinstance(row["turn"], str):
                    row["turn"] = None
                if self.items.get(row["id"]) != row:
                    ident, tool = row["id"], row["tool"]
                    if tool and tool.get("sources"):
                        fit_source_details(tool)
                    self.items[ident] = row
                    self.detailed.pop(ident, None)
                    if self.agent == "claude":
                        self.parser.put(row)
                    if tool is not None:
                        if any(key in tool for key in DETAIL_KEYS):
                            self.detailed[ident] = tool
                            if len(self.detailed) > DETAIL_ROWS:
                                _, expired = self.detailed.popitem(last=False)
                                for key in DETAIL_KEYS:
                                    expired.pop(key, None)
                        # Parser state is shared with the correlator and can lose detail;
                        # previously emitted rows must remain stable.
                        row = {**row, "tool": dict(tool)}
                    yield row
            if self.take_reset():
                yield None
