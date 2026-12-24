"""Normalize a Claude Code 2.1.332 transcript into chat JSONL."""

from collections import deque
from dataclasses import dataclass
import re

from .detail import detail, display_text
from .images import image_refs
from .sources import claude_sources
from .metadata import (NOTICES, RecentRows, answered_questions, fields, millis, notice_text,
                       questions_for_join, settings, structured_counts, tool_metadata)


_COMMAND_TAG = r"command-(?:name|message|args)|local-command-[\w-]+"
_INJECTED_TAG = r"system-reminder|claude-code-hook[\w-]*|user-prompt-submit-hook[\w-]*"
_INTERRUPTIONS = {"[Request interrupted by user]", "[Request interrupted by user for tool use]"}
_TASK_NOTIFICATION = re.compile(r"\s*<task-notification>.*</task-notification>\s*", re.DOTALL)
_TASK_ID = re.compile(r"<task-id>([^<]+)</task-id>")
_TASK_ENDED = re.compile(r"<status>[^<]+</status>")


def _compacted_text(record):
    meta = fields(record.get("compactMetadata"))
    return notice_text("context_compacted", meta.get("preTokens"), meta.get("postTokens"),
                       saved=meta.get("cumulativeDroppedTokens"))


def _wrappers(tags):
    # Match complete wrappers only. A second opening tag of the same kind must not
    # let the first, unclosed tag consume everything up to the second one's close.
    return re.compile(
        rf"<(?P<tag>{tags})(?:\s+[^<>]*?)?(?:\s*/>|>"
        r"(?P<body>(?:(?!<(?P=tag)(?=[\s/>])).)*?)</(?P=tag)\s*>)", re.DOTALL
    )


_INJECTED_TEXT = _wrappers(_INJECTED_TAG)
_USER_WRAPPER = _wrappers(f"{_COMMAND_TAG}|{_INJECTED_TAG}")
_APPENDED_WRAPPER = re.compile(rf"\r?\n\r?\n(?=<(?:{_INJECTED_TAG})(?=[\s/>]))")


def _whole_message_wrappers(text, pattern=_USER_WRAPPER):
    """Recognize a transcript envelope, not XML-like text embedded in a prompt."""
    wrappers = []
    pos = 0
    while pos < len(text):
        if text[pos].isspace():
            pos += 1
            continue
        match = pattern.match(text, pos)
        if not match:
            return []
        wrappers.append(match)
        pos = match.end()
    return wrappers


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


def _without_appended_reminders(text):
    # Claude appends its own wrapper after a blank line, outside the result.
    # Do not scan inline or numbered Read lines, or accept an incomplete tag.
    for separator in _APPENDED_WRAPPER.finditer(text):
        if _whole_message_wrappers(text[separator.end():], _INJECTED_TEXT):
            return text[:separator.start()]
    return text


def tool_result_text(content):
    if isinstance(content, list):
        blocks = [block['text'] for block in content if isinstance(block, dict)
                  and block.get('type') == 'text' and isinstance(block.get('text'), str)]
        # Separate trailing text blocks can carry Claude's injected context. Keep
        # wrapper-looking strings when they occur inside the actual result text.
        while len(blocks) > 1 and _whole_message_wrappers(blocks[-1], _INJECTED_TEXT):
            blocks.pop()
        if blocks:
            blocks[-1] = _without_appended_reminders(blocks[-1])
        return '\n'.join(blocks)
    return _without_appended_reminders(content) if isinstance(content, str) else ''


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
            return display_text(preferred)
    return display_text(value)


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
    text = _without_appended_reminders(result) if denied and isinstance(result, str) else tool_result_text(block.get("content"))
    if not text:
        if isinstance(result, str):
            text = _without_appended_reminders(result)
        elif isinstance(result, dict):
            text = "\n".join(
                _without_appended_reminders(result[key]) for key in ("stdout", "stderr")
                if isinstance(result.get(key), str)
            )
    text = display_text(text) or ""
    return {"status": status, "output": summary(text, 200) or None, **detail("output", text)}


@dataclass
class QueuedPrompt:
    text: str
    before: str = None


class Transcript:
    def __init__(self):
        self.items = RecentRows()
        self.questions = {}
        self.turn = None
        self.turn_user = None
        self.thinking = {}
        self.last_notice = None
        self.queued = deque()
        self.dequeued = None
        self.background = {}

    def put(self, item):
        if item["role"] in ("assistant", "tool") and item["id"] not in self.items:
            for prompt in (*self.queued, self.dequeued):
                if prompt is not None and prompt.before is None:
                    prompt.before = item["id"]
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

    def end_background(self, task_id):
        # A shell's own call completes when it moves to the background, so its end updates that same row.
        item = self.items.get(self.background.pop(task_id, None)) if isinstance(task_id, str) else None
        if item:
            yield {**item, "tool": {**item["tool"], "background": "ended"}}

    def task_notification(self, text):
        # Notifications without a status report progress from a task that is still running.
        if isinstance(text, str) and _TASK_NOTIFICATION.fullmatch(text) and _TASK_ENDED.search(text):
            if match := _TASK_ID.search(text):
                yield from self.end_background(match[1])

    def queue_operation(self, record):
        operation = record.get("operation")
        text = text_content(record.get("content")).strip()
        if operation == "enqueue" and text:
            self.queued.append(QueuedPrompt(text))
            if len(self.queued) > 32:
                self.queued.popleft()
        elif operation == "dequeue":
            self.dequeued = self.queued.popleft() if self.queued else None
            if text and self.dequeued and text != self.dequeued.text:
                self.dequeued = None
        elif operation in ("clear", "remove"):
            if operation == "remove" and text:
                self.queued = deque(prompt for prompt in self.queued if prompt.text != text)
                if self.dequeued and self.dequeued.text == text:
                    self.dequeued = None
            else:
                self.queued.clear()
                self.dequeued = None

    def notice(self, kind, record, offset, text=None):
        # The same clear or interruption can be logged in two different record formats.
        if kind == self.last_notice and kind != "context_compacted":
            return
        self.last_notice = kind
        uuid = record.get("uuid")
        item_id = uuid if isinstance(uuid, str) and uuid else f"claude-notice:{offset}"
        item = self.item(item_id, record, "notice", text or NOTICES[kind])
        item["noticeKind"] = kind
        self.finish_turn()
        yield item

    def consume(self, record, offset):
        if record.get("isSidechain") is True or record.get("isCompactSummary") is True:
            return
        kind = record.get("type")
        if kind == "queue-operation":
            self.queue_operation(record)
            yield from self.task_notification(text_content(record.get("content")))
            return
        if kind == "system" and record.get("subtype") == "turn_duration":
            user = self.items.get(self.turn_user)
            duration = record.get("durationMs")
            self.finish_turn()
            if user and millis(duration) is not None:
                yield {**user, "durationMs": duration}
            return
        if kind == "system":
            subtype = record.get("subtype")
            if subtype == "compact_boundary":
                yield from self.notice("context_compacted", record, offset, _compacted_text(record))
            elif subtype == "local_command":
                command = record.get("commandRun")
                if isinstance(command, dict) and command.get("command") in ("clear", "/clear"):
                    yield from self.notice("context_cleared", record, offset)
                elif record.get("isMeta") is not True:
                    content = record.get("content")
                    if isinstance(content, str):
                        match = re.fullmatch(r"\s*<local-command-stdout>(.*?)</local-command-stdout>\s*", content, re.DOTALL)
                        text = _INJECTED_TEXT.sub("", match[1]).strip() if match else ""
                        if text and not _whole_message_wrappers(text) and isinstance(record.get("uuid"), str):
                            yield self.item(record["uuid"], record, "notice", text)
            return

        if kind == "attachment":
            yield from self.mid_turn_prompt(record)
            return

        message = record.get("message")
        if kind not in ("user", "assistant") or not isinstance(message, dict):
            return
        content = message.get("content")
        blocks = content if isinstance(content, list) else []
        record_id = record.get("uuid") or None

        if kind == "user":
            yield from self.user(record, record_id, content, blocks, offset)
            return
        if record.get("isMeta") is True:
            return

        model = message.get("model")
        meta = settings(model if isinstance(model, str) and model != "<synthetic>" else None, record.get("effort"))

        thinking = record.get("thinkingDurationMs")
        user = self.items.get(self.turn_user)
        if user and isinstance(record_id, str) and millis(thinking) is not None and len(self.thinking) < 4096:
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
                if previous and previous["tool"] is None:
                    continue
                tool = dict(previous["tool"]) if previous else {"output": None, "status": "running"}
                value = block.get("input")
                text = tool_input(name, value) or ""
                description = value.get("description") if isinstance(value, dict) else None
                tool.pop("description", None)
                tool.update(tool_metadata(name, description))
                if tool["kind"] == "question" and isinstance(questions := fields(value).get("questions"), list):
                    self.questions[tool_id] = questions_for_join(questions)
                    if len(self.questions) > 64:
                        self.questions.pop(next(iter(self.questions)))
                tool.pop("inputDetail", None)
                tool.pop("inputTruncated", None)
                tool.update(name=name, input=summary(text, 160), **detail("input", text))
                item = self.item(tool_id, record, "tool", tool=tool)
                if previous:
                    item["turn"], item["ts"] = previous["turn"], previous["ts"]
                yield {**item, **meta}
            elif block.get("type") == "text" and isinstance(record_id, str):
                text = block.get("text")
                if isinstance(text, str) and text:
                    role = "notice" if record.get("isApiErrorMessage") is True else "assistant"
                    item_id = f"{record_id}:{index}" if index else record_id
                    yield {**self.item(item_id, record, role, text), **meta}
            elif (block.get("type") == "thinking" and record.get("thinkingDisplay") == "updates"
                  and isinstance(record_id, str)):
                # Progress updates Claude Code shows as conversation. Every other display mode is thinking.
                text = block.get("thinking")
                if isinstance(text, str) and (text := text.strip()):
                    item_id = f"{record_id}:{index}" if index else record_id
                    yield {**self.item(item_id, record, "assistant", text), **meta}

    def mid_turn_prompt(self, record):
        # A message the user sent while Claude was working is handed to it mid-turn and logged as a
        # queued_command attachment, not a user record. Show it where it arrived, inside the same turn,
        # so the turn's timing stays with the prompt that opened it.
        attachment = record.get("attachment")
        record_id = record.get("uuid")
        if not isinstance(attachment, dict) or attachment.get("type") != "queued_command":
            return
        if attachment.get("commandMode", "prompt") != "prompt" or not isinstance(record_id, str):
            return
        origin = attachment.get("origin")
        if isinstance(origin, dict) and origin.get("kind") not in (None, "human"):
            return
        text = attachment.get("prompt")
        text = text_content(text) if not isinstance(text, str) else text
        if not text.strip() or _whole_message_wrappers(text) or record_id in self.items:
            return
        yield self.item(record_id, record, "user", text)

    def user(self, record, record_id, content, blocks, offset):
        is_meta = record.get("isMeta") is True
        synthetic = is_meta or record.get("rowSource") == "harness"
        has_results = interrupted = False
        # Claude emits a separate harness notice on abort, including aborts during tools.
        # A result can also carry the interrupted message ID; is_error alone is just a tool failure.
        interrupted_id = record.get("interruptedMessageId")
        marked_interrupt = isinstance(interrupted_id, str) and bool(interrupted_id)
        for block in blocks:
            if not isinstance(block, dict) or block.get("type") != "tool_result":
                continue
            has_results = True
            if is_meta:
                continue
            result = tool_result(record, block)
            interrupted |= (marked_interrupt and result["status"] != "completed"
                            and text_content(block.get("content")).strip() in _INTERRUPTIONS)
            tool_id = block.get("tool_use_id")
            item = self.items.get(tool_id) if isinstance(tool_id, str) else None
            if item and item["role"] == "tool":
                tool = {key: value for key, value in item["tool"].items()
                        if key not in ("outputDetail", "outputTruncated")}
                metadata = fields(record.get("toolUseResult"))
                task_id = metadata.get("backgroundTaskId")
                if isinstance(task_id, str) and task_id:
                    self.background[task_id] = tool_id
                    if len(self.background) > 256:
                        self.background.pop(next(iter(self.background)))
                    result["background"] = "running"
                questions = self.questions.pop(tool_id, None)
                if result["status"] == "completed":
                    if tool["name"] == "WebSearch" and (sources := claude_sources(metadata)):
                        result["sources"] = sources
                    if tool["kind"] == "edit":
                        result.update(structured_counts(metadata.get("structuredPatch")))
                    elif tool["kind"] == "question":
                        result.update(answered_questions(metadata.get("questions", questions), metadata))
                row = {**item, "tool": {**tool, **result}}
                if images := image_refs("claude", record, offset, group=tool_id):
                    row["_images"] = images
                yield row
                if tool["name"] in ("TaskStop", "KillShell") and result["status"] == "completed":
                    yield from self.end_background(metadata.get("task_id") or metadata.get("shell_id"))
        if has_results:
            if interrupted:
                yield from self.notice("turn_interrupted", record, offset)
            return

        text = text_content(content)
        wrappers = _whole_message_wrappers(text)
        if any(match["tag"] == "command-name" and (match["body"] or "").strip() == "/clear" for match in wrappers):
            yield from self.notice("context_cleared", record, offset)
            return
        if synthetic and _INJECTED_TEXT.sub("", text).strip() in _INTERRUPTIONS:
            yield from self.notice("turn_interrupted", record, offset)
            return
        origin = record.get("origin")
        task_notification = isinstance(origin, dict) and origin.get("kind") == "task-notification"
        if task_notification:
            yield from self.task_notification(text)
        if synthetic or wrappers or task_notification or not isinstance(record_id, str):
            return
        images = image_refs("claude", record, offset)
        if not text.strip() and not images:
            return

        self.turn = next(
            value for value in (record.get("turnPromptId"), record.get("promptId"), record_id)
            if isinstance(value, str) and value
        )
        self.turn_user = record_id
        self.last_notice = None
        self.thinking.clear()
        item = self.item(record_id, record, "user", text)
        if images:
            item["_images"] = images
        prompt, self.dequeued = self.dequeued, None
        # Only a logged user message confirms that a dequeued prompt actually ran.
        # Keep SSE sequence in append order and give the client its presentation anchor.
        if prompt and prompt.before and prompt.text == text.strip():
            item["before"] = prompt.before
        yield item
