"""Normalize Pi session messages."""

from .detail import detail, display_text
from .images import image_refs
from .metadata import millis, notice_text, settings, tool_metadata


SUMMARY_LIMIT = 240


def summary(value):
    value = value.strip() if isinstance(value, str) else ""
    if len(value) <= SUMMARY_LIMIT:
        return value
    return value[:SUMMARY_LIMIT - 1] + "…"


def blocks(content):
    if isinstance(content, str):
        return [{"type": "text", "text": content}]
    if isinstance(content, list):
        return [block for block in content if isinstance(block, dict)]
    return []


def text_content(content):
    return "\n".join(block["text"] for block in blocks(content)
                     if block.get("type") == "text" and isinstance(block.get("text"), str))


def item(entry, ident, turn, role, text="", tool=None):
    return {"id": ident, "turn": turn, "role": role, "text": text, "tool": tool,
            "ts": entry.get("timestamp"), "partial": False}


def tool_info(name, arguments="", output=None, status="running"):
    return {"name": name, "input": arguments, "output": output, "status": status, **tool_metadata(name)}


class Conversation:
    def __init__(self):
        self.turn = None
        self.calls = {}
        self.user = None

    def assistant_settings(self, entry):
        msg = entry["message"]
        return settings(msg.get("model"), msg.get("effort"))

    def call_metadata(self, block):
        return tool_metadata(block.get("name"))

    def result_metadata(self, msg, tool):
        return {}

    def notice(self, entry, kind, text):
        return {**item(entry, f"{entry['id']}:notice", self.turn, "notice", text), "noticeKind": kind}

    def ingest(self, entry, images):
        kind = entry.get("type")
        if kind == "compaction":
            yield self.notice(entry, "context_compacted", notice_text("context_compacted",
                              entry.get("tokensBefore"), entry.get("tokensAfter")))
        elif kind in ("context_cleared", "turn_interrupted"):
            yield self.notice(entry, kind, notice_text(kind))
        if kind != "message":
            return
        ident = entry["id"]
        msg = entry.get("message")
        if not isinstance(msg, dict):
            return
        role = msg.get("role")
        content = msg.get("content")
        if role == "user":
            text = text_content(content)
            if text.strip() or images:
                self.turn = ident
                row = item(entry, ident, ident, "user", text)
                if images:
                    row["_images"] = images
                self.user = row
                yield row
        elif role == "assistant" and msg.get("stopReason") != "pending":
            if self.user:
                timing = {key: value for key in ("durationMs", "thinkingDurationMs")
                          if (value := millis(msg.get(key))) is not None}
                if timing:
                    self.user = {**self.user, **timing}
                    yield self.user
            yield from self.assistant(entry, content)
            if msg.get("stopReason") in ("error", "aborted"):
                text = msg.get("errorMessage") or ("Aborted" if msg["stopReason"] == "aborted" else "Assistant error")
                if msg["stopReason"] == "aborted":
                    yield self.notice(entry, "turn_interrupted", text)
                else:
                    yield item(entry, f"{ident}:notice", self.turn, "notice", text)
        elif role == "toolResult":
            output = text_content(content)
            status = "completed"
            if msg.get("isError"):
                status = "denied" if output.strip() == "Blocked by user" else "error"
            call_id = msg.get("toolCallId")
            old = self.calls.get(call_id) if isinstance(call_id, str) else None
            tool = dict(old["tool"]) if old else tool_info(msg.get("toolName", "tool"))
            output = display_text(output)
            tool.pop("outputDetail", None)
            tool.pop("outputTruncated", None)
            tool.update(output=summary(output) or None, status=status, **detail("output", output))
            tool.update(self.result_metadata(msg, tool))
            row = {**old, "tool": tool} if old else item(entry, ident, self.turn, "tool", tool=tool)
            if images:
                row["_images"] = images
            if old:
                self.calls.pop(call_id, None)
            yield row
        elif role == "bashExecution":
            status = "error" if msg.get("cancelled") or msg.get("exitCode") not in (None, 0) else "completed"
            command, output = (display_text(msg[key]) if isinstance(msg.get(key), str) else None
                               for key in ("command", "output"))
            tool = tool_info("bash", summary(command), summary(output) or None, status)
            tool.update(detail("input", command), **detail("output", output))
            yield item(entry, ident, None, "tool", tool=tool)

    def assistant(self, entry, content):
        ident = entry["id"]
        text_parts = []
        text_index = 0
        settings = self.assistant_settings(entry)
        for index, block in enumerate(blocks(content)):
            kind = block.get("type")
            if kind == "text" and isinstance(block.get("text"), str) and block["text"].strip():
                text_parts.append(block["text"])
            elif kind == "toolCall":
                if text_parts:
                    text_id = ident if not text_index else f"{ident}:text:{text_index}"
                    yield {**item(entry, text_id, self.turn, "assistant", "\n".join(text_parts)), **settings}
                    text_parts.clear()
                    text_index += 1
                args = display_text(block.get("arguments", {}), compact=True)
                tool = tool_info(block.get("name", "tool"), summary(args))
                tool.update(self.call_metadata(block), **detail("input", args))
                row = {**item(entry, f"{ident}:tool:{index}", self.turn, "tool", tool=tool), **settings}
                if isinstance(block.get("id"), str):
                    self.calls[block["id"]] = row
                    if len(self.calls) > 256:
                        del self.calls[next(iter(self.calls))]
                yield row
        if text_parts:
            text_id = ident if not text_index else f"{ident}:text:{text_index}"
            yield {**item(entry, text_id, self.turn, "assistant", "\n".join(text_parts)), **settings}


class TreeLimit(ValueError):
    pass


class Session:
    agent = "pi"
    conversation_type = Conversation

    def __init__(self):
        self.entries = {}
        self.retained = 0
        self.leaf = None
        self.conversation = self.conversation_type()
        self.reset = False

    def prepare(self, entry):
        return entry

    def consume(self, entry, offset, size):
        ident = entry.get("id")
        parent = entry.get("parentId")
        if entry.get("type") == "session" or not isinstance(ident, str):
            return
        if ident in self.entries or (parent is not None and
                                     (not isinstance(parent, str) or parent not in self.entries)):
            return
        self.retained += max(256, size)
        if self.retained > 64 * 1024 * 1024 or len(self.entries) >= 32768:
            raise TreeLimit("Session tree exceeds the chat feed limit")
        images = image_refs(self.agent, entry, offset)
        entry = self.prepare(entry)
        msg = entry.get("message")
        if isinstance(msg, dict) and isinstance(content := msg.get("content"), list):
            # Branch replay retains entries, but only their text, tools and image references.
            content = [block for block in content if not isinstance(block, dict) or block.get("type") != "image"]
            entry = {**entry, "message": {**msg, "content": content}}
        self.entries[ident] = entry, images
        if parent == self.leaf:
            self.leaf = ident
            yield from self.conversation.ingest(entry, images)
            return

        # The new leaf diverges from the displayed history. Replay its ancestors.
        self.reset = True
        self.leaf = ident
        self.conversation = self.conversation_type()
        path = []
        while ident is not None:
            ancestor = self.entries[ident]
            path.append(ancestor)
            ident = ancestor[0].get("parentId")
        for ancestor in reversed(path):
            yield from self.conversation.ingest(*ancestor)
