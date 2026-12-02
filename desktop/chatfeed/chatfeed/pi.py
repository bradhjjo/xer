"""Normalize Pi session messages."""

from .detail import detail, display_text
from .images import image_refs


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
    return {"name": name, "input": arguments, "output": output, "status": status}


class Conversation:
    def __init__(self):
        self.turn = None
        self.calls = {}

    def ingest(self, entry, images):
        if entry.get("type") != "message":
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
                yield row
        elif role == "assistant" and msg.get("stopReason") != "pending":
            yield from self.assistant(entry, content)
            if msg.get("stopReason") in ("error", "aborted"):
                text = msg.get("errorMessage") or ("Aborted" if msg["stopReason"] == "aborted" else "Assistant error")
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
            if old:
                row = {**old, "tool": tool}
                self.calls[call_id] = row
                yield row
            else:
                yield item(entry, ident, self.turn, "tool", tool=tool)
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
        for index, block in enumerate(blocks(content)):
            kind = block.get("type")
            if kind == "text" and isinstance(block.get("text"), str) and block["text"].strip():
                text_parts.append(block["text"])
            elif kind == "toolCall":
                if text_parts:
                    text_id = ident if not text_index else f"{ident}:text:{text_index}"
                    yield item(entry, text_id, self.turn, "assistant", "\n".join(text_parts))
                    text_parts.clear()
                    text_index += 1
                args = display_text(block.get("arguments", {}), compact=True)
                tool = tool_info(block.get("name", "tool"), summary(args))
                tool.update(detail("input", args))
                row = item(entry, f"{ident}:tool:{index}", self.turn, "tool", tool=tool)
                if isinstance(block.get("id"), str):
                    self.calls[block["id"]] = row
                yield row
        if text_parts:
            text_id = ident if not text_index else f"{ident}:text:{text_index}"
            yield item(entry, text_id, self.turn, "assistant", "\n".join(text_parts))


class Session:
    def __init__(self):
        self.entries = {}
        self.leaf = None
        self.conversation = Conversation()
        self.reset = False

    def consume(self, entry, offset):
        ident = entry.get("id")
        parent = entry.get("parentId")
        if entry.get("type") == "session" or not isinstance(ident, str):
            return
        if ident in self.entries or (parent is not None and
                                     (not isinstance(parent, str) or parent not in self.entries)):
            return
        images = image_refs("pi", entry, offset)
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
        self.conversation = Conversation()
        path = []
        while ident is not None:
            ancestor = self.entries[ident]
            path.append(ancestor)
            ident = ancestor[0].get("parentId")
        for ancestor in reversed(path):
            yield from self.conversation.ingest(*ancestor)
