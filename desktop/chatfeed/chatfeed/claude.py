"""Normalize a Claude Code 2.1.332 transcript into chat JSONL."""

import json
import re


def text_content(content):
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        return "\n".join(
            block["text"] for block in content
            if isinstance(block, dict) and block.get("type") == "text"
            and isinstance(block.get("text"), str)
        )
    return ""


def summary(text, limit):
    text = " ".join(text.split())
    return text if len(text) <= limit else text[:limit - 1].rstrip() + "…"


def tool_input(name, value):
    if isinstance(value, dict):
        if name in {"Bash", "PowerShell"}:
            preferred = value.get("command")
        elif name in {"Read", "Edit", "Write", "MultiEdit", "NotebookEdit"}:
            preferred = value.get("file_path") or value.get("notebook_path")
        elif name in {"Grep", "Glob"}:
            preferred = value.get("pattern")
        elif name in {"WebFetch", "WebSearch"}:
            preferred = value.get("url") or value.get("query")
        elif name in {"Agent", "Task"}:
            preferred = value.get("description")
        else:
            preferred = None
        if isinstance(preferred, str) and preferred:
            return summary(preferred, 160)
    if value is None:
        return ""
    return summary(value if isinstance(value, str) else json.dumps(value, ensure_ascii=False), 160)


def tool_result(record, block):
    decision = record.get("permissionDecision")
    result = record.get("toolUseResult")
    denied = (
        bool(record.get("toolDenialKind"))
        or record.get("toolDenialBeforeRun") is True
        or result == "User rejected tool use"
        or (isinstance(decision, dict) and decision.get("decision") == "deny")
    )
    status = "denied" if denied else "error" if block.get("is_error") is True else "completed"
    text = result if denied and isinstance(result, str) else text_content(block.get("content"))
    if not text.strip():
        if isinstance(result, str):
            text = result
        elif isinstance(result, dict):
            text = "\n".join(
                result[key] for key in ("stdout", "stderr") if isinstance(result.get(key), str)
            )
    return {"status": status, "output": summary(text, 200) or None}


class Transcript:
    def __init__(self):
        self.items = {}
        self.turn = None
        self.turn_user = None
        self.thinking = {}

    def put(self, item):
        self.items[item["id"]] = item

    def item(self, item_id, record, role, text="", tool=None):
        timestamp = record.get("timestamp")
        return {
            "id": item_id,
            "turn": self.turn,
            "role": role,
            "text": text,
            "tool": tool,
            "ts": timestamp if isinstance(timestamp, str) else None,
            "partial": False,
        }

    def finish_turn(self):
        self.turn = self.turn_user = None
        self.thinking.clear()

    def consume(self, record, _offset):
        if record.get("isSidechain") is True:
            return
        kind = record.get("type")
        if kind == "system" and record.get("subtype") == "turn_duration":
            user = self.items.get(self.turn_user)
            duration = record.get("durationMs")
            self.finish_turn()
            if user and type(duration) is int and duration >= 0:
                yield {**user, "durationMs": duration}
            return
        if record.get("isMeta") is True or record.get("isCompactSummary") is True:
            return

        if kind == "system" and record.get("subtype") == "local_command":
            command = record.get("commandRun")
            if isinstance(command, dict) and command.get("command") == "clear":
                self.finish_turn()
                return
            content = record.get("content")
            if isinstance(content, str):
                match = re.fullmatch(r"\s*<local-command-stdout>(.*?)</local-command-stdout>\s*", content, re.DOTALL)
                if match and match[1].strip() and isinstance(record.get("uuid"), str):
                    yield self.item(record["uuid"], record, "notice", match[1])
            return

        message = record.get("message")
        if kind not in ("user", "assistant") or not isinstance(message, dict):
            return
        content = message.get("content")
        blocks = content if isinstance(content, list) else []
        record_id = record.get("uuid") or None

        if kind == "user":
            yield from self.user(record, record_id, content, blocks)
            return

        thinking = record.get("thinkingDurationMs")
        user = self.items.get(self.turn_user)
        if user and isinstance(record_id, str) and type(thinking) is int and thinking >= 0:
            self.thinking[record_id] = thinking
            yield {**user, "thinkingDurationMs": sum(self.thinking.values())}

        for index, block in enumerate(blocks):
            if not isinstance(block, dict):
                continue
            if block.get("type") == "tool_use":
                tool_id = block.get("id")
                name = block.get("name")
                if not isinstance(tool_id, str) or not isinstance(name, str):
                    continue
                previous = self.items.get(tool_id)
                tool = dict(previous["tool"]) if previous else {"output": None, "status": "running"}
                tool.update(name=name, input=tool_input(name, block.get("input")))
                item = self.item(tool_id, record, "tool", tool=tool)
                if previous:
                    item["turn"], item["ts"] = previous["turn"], previous["ts"]
                yield item
            elif block.get("type") == "text" and isinstance(record_id, str):
                text = block.get("text")
                if isinstance(text, str) and text:
                    role = "notice" if record.get("isApiErrorMessage") is True else "assistant"
                    item_id = f"{record_id}:{index}" if index else record_id
                    yield self.item(item_id, record, role, text)

    def user(self, record, record_id, content, blocks):
        results = [block for block in blocks if isinstance(block, dict) and block.get("type") == "tool_result"]
        for block in results:
            tool_id = block.get("tool_use_id")
            item = self.items.get(tool_id) if isinstance(tool_id, str) else None
            if item and item["role"] == "tool":
                yield {**item, "tool": {**item["tool"], **tool_result(record, block)}}
        if results or not isinstance(record_id, str):
            return

        text = text_content(content)
        if not text.strip():
            return
        source = record.get("rowSource")
        if source == "harness":
            if text.strip() == "[Request interrupted by user]":
                yield self.item(record_id, record, "notice", text)
            return
        if text.lstrip().startswith(("<command-name>", "<local-command-",
                                    "<system-reminder>", "<claude-code-hook",
                                    "<user-prompt-submit-hook>")):
            return

        self.turn = next(
            value for value in (record.get("turnPromptId"), record.get("promptId"), record_id)
            if isinstance(value, str) and value
        )
        self.turn_user = record_id
        self.thinking.clear()
        yield self.item(record_id, record, "user", text)
