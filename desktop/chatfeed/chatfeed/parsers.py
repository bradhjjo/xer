"""Feed complete JSONL records to the agent parser, even across byte boundaries."""

import json

from .claude import Transcript
from .codex import Rollout
from .pi import Session


class Parser:
    def __init__(self, agent):
        self.agent = agent
        self.parser = {"claude": Transcript, "codex": Rollout, "pi": Session}[agent]()
        self.items = {}
        self.pending = b""
        self.offset = 0
        self.reset = False

    def feed(self, data):
        """Return changed items. On reset, return the new branch's replay."""
        lines = (self.pending + data).split(b"\n")
        self.pending = lines.pop()
        updates = []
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
            rows = list(self.parser.consume(record, offset))
            if self.agent == "pi" and self.parser.reset:
                self.parser.reset = False
                self.reset = True
                self.items.clear()
                updates.clear()
            for row in rows:
                if not isinstance(row["ts"], str):
                    row["ts"] = None
                if not isinstance(row["turn"], str):
                    row["turn"] = None
                if self.items.get(row["id"]) != row:
                    self.items[row["id"]] = row
                    updates.append(row)
                    if self.agent == "claude":
                        self.parser.put(row)
        return updates
