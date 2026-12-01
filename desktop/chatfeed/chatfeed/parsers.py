"""Feed complete JSONL records to the agent parser, even across byte boundaries."""

from collections import OrderedDict
import json

from .detail import DETAIL_KEYS
from .claude import Transcript
from .codex import Rollout
from .pi import Session


# Agent parsers retain rows for correlation. Keep at most 2 MiB of additional
# detail there (64 tools x two 16 KiB fields), independently of wire replay.
DETAIL_ROWS = 64


class Parser:
    def __init__(self, agent):
        self.agent = agent
        self.parser = {"claude": Transcript, "codex": Rollout, "pi": Session}[agent]()
        self.items = {}
        self.detailed = OrderedDict()
        self.pending = b""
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
        if self.agent != "pi" or not self.parser.reset:
            return False
        self.parser.reset = False
        self.reset = True
        self.items.clear()
        self.detailed.clear()
        return True

    def iter_updates(self, data):
        """Yield changed items, or None immediately before a branch reset."""
        lines = (self.pending + data).split(b"\n")
        self.pending = lines.pop()
        self.reset = False
        for line in lines:
            offset = self.offset
            self.offset += len(line) + 1
            try:
                record = json.loads(line)
            except (ValueError, RecursionError):
                continue
            if not isinstance(record, dict):
                continue
            for row in self.parser.consume(record, offset):
                if self.take_reset():
                    yield None
                if not isinstance(row["ts"], str):
                    row["ts"] = None
                if not isinstance(row["turn"], str):
                    row["turn"] = None
                if self.items.get(row["id"]) != row:
                    ident, tool = row["id"], row["tool"]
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
