"""Read a Codex CLI rollout, not exec --json or app-server notifications."""
from datetime import datetime, timezone
import re

from .detail import detail, display_text
from .images import image_refs


TEXT_TYPES = {'Text', 'text', 'input_text', 'output_text', 'InputText', 'OutputText'}
CALL_TYPES = {'custom_tool_call', 'function_call', 'local_shell_call'}
OUTPUT_TYPES = {'custom_tool_call_output', 'function_call_output'}
TYPED_TOOLS = {'CommandExecution', 'McpToolCall', 'DynamicToolCall'}
# Match exactly the model's standalone discovery expression, not arbitrary JS.
DISCOVERY = re.compile(r'text\(ALL_TOOLS\.filter\(x=>/[^/\n]+/\.test\(x\.name\)\)\);?')
ESCALATION = re.compile(r'''["']?\bsandbox_permissions["']?\s*:\s*["']require_escalated["']''')
# Only coalesce the simple single-call code-mode wrapper observed in the sample.
DELEGATE = re.compile(r'^text\(await tools\.([\w]+)\(')
STATUS = {'in_progress': 'running', 'inProgress': 'running', 'completed': 'completed',
          'failed': 'error', 'error': 'error', 'declined': 'denied', 'denied': 'denied'}


def fragments(value):
    if isinstance(value, str):
        return value
    if isinstance(value, list):
        return ''.join(part['text'] for part in value if isinstance(part, dict)
                       and part.get('type') in TEXT_TYPES and isinstance(part.get('text'), str))
    return ''


def short(value):
    if value is None:
        return None
    value = ' '.join(value.split())
    return value if len(value) <= 240 else value[:239] + '…'


def output_text(value):
    if isinstance(value, dict):
        # MCP results carry protocol blocks in `content`. Do not fall back to
        # serializing the envelope (including attachments and other metadata).
        content = value.get('content')
        if isinstance(content, list):
            value = content
        elif isinstance(content, str) and content:
            return content
        else:
            return value.get('message') or value
    if isinstance(value, list):
        # Codex's structured output variant is an array of content blocks;
        # strings (including strings that look like JSON arrays) are separate.
        text = '\n'.join(block['text'] for block in value if isinstance(block, dict)
                         and block.get('type') in TEXT_TYPES and isinstance(block.get('text'), str))
        return text or None
    return value


def outcome(value, *, approval=False, flags=None):
    flags = flags if isinstance(flags, dict) else {}
    text = output_text(value)
    text = text.strip().lower() if isinstance(text, str) else ''
    if re.match(r'^(?:exec command rejected by user|rejected by user|denied by user)\b', text):
        return 'denied'
    # Generic aborts are not approval decisions. The denied fixture has both
    # an escalation request and an abort instead of command execution.
    if text.startswith('aborted by user'):
        return 'denied' if approval else 'error'
    if (flags.get('success') is False or flags.get('isError') is True or flags.get('error')
            or (isinstance(value, dict) and (value.get('isError') is True or value.get('success') is False))
            or (isinstance(value, list) and any(isinstance(block, dict) and
                block.get('type') in TEXT_TYPES and isinstance(block.get('text'), str)
                and re.search(r'"isError"\s*:\s*true', block['text']) for block in value))
            or re.match(r'^(?:script (?:failed|error)|error:|permission denied\b)', text)
            or re.search(r'^process exited with code -?[1-9]\d*\b', text, re.M)):
        return 'error'
    return 'completed'


def timestamp(ms, fallback):
    if isinstance(ms, (int, float)) and ms > 0:
        try:
            return datetime.fromtimestamp(ms / 1000, timezone.utc).isoformat(
                timespec='milliseconds').replace('+00:00', 'Z')
        except (ValueError, OverflowError, OSError):
            pass
    return fallback


class Rollout:
    def __init__(self):
        self.turn = None
        self.items = {}   # insertion order = transcript order
        self.pending = {}  # (turn, call_id) -> (item id or None for hidden, delegate, escalation)
        self.aliases = {}  # typed id -> raw wrapper id, only when confidently matched
        self.tool_starts = {}  # call id -> (turn, displayed item id), for exact joins too

    def store(self, item_id, turn, role, text, ts, tool=None, images=()):
        if not isinstance(item_id, str) or not item_id or not isinstance(text, str):
            return
        row = dict(id=item_id, turn=turn, role=role, text=text, tool=tool, ts=ts, partial=False)
        if images:
            row['_images'] = images
        if self.items.get(item_id) != row:
            self.items[item_id] = row
            yield row

    def tool(self, item_id, turn, name, args, result, status, ts):
        args, result = display_text(args, compact=True), display_text(result, compact=True)
        tool = dict(name=name, input=short(args) or '', output=short(result), status=status,
                    **detail('input', args), **detail('output', result))
        yield from self.store(item_id, turn, 'tool', '', ts, tool)

    def finish(self, item_id, result, status):
        row = self.items.get(item_id)
        tool = row['tool'] if row else None
        if tool is None or tool['status'] != 'running':
            return
        result = display_text(result, compact=True)
        finished = {**tool, 'output': short(result), 'status': status, **detail('output', result)}
        yield from self.store(item_id, row['turn'], 'tool', '', row['ts'], finished)

    def typed_tool(self, item, turn, ts):
        kind, native_id = item['type'], item.get('id')
        if not isinstance(native_id, str) or not native_id:
            return
        status = STATUS.get(item.get('status'), 'completed')
        if kind == 'CommandExecution':
            name, delegate, args = 'exec_command', 'exec_command', item.get('command')
            result = item.get('aggregated_output')
            if item.get('exit_code') not in (0, None) and status == 'completed':
                status = 'error'
        elif kind == 'McpToolCall':
            server, tool = item.get('server', '?'), item.get('tool', '?')
            name, delegate = f'{server}.{tool}', f'mcp__{server}__{tool}'
            args, result = item.get('arguments'), item.get('error') or item.get('result')
            if isinstance(args, dict) and args.get('title'):
                args = args['title']
        else:
            name = delegate = item.get('tool', 'dynamic_tool')
            args, result = item.get('arguments'), item.get('error') or item.get('content_items')
        if status == 'completed':
            status = outcome(result, flags=item)
        exact = self.tool_starts.get(native_id)
        item_id = self.aliases.get(native_id, native_id)
        if exact and exact[0] == turn:
            item_id = exact[1]
        elif item_id == native_id:
            # Native callback ids can differ from the parent Code Mode call_id.
            matches = [entry[0] for (t, _), entry in self.pending.items()
                       if t == turn and entry[1] == delegate and entry[0]]
            if len(matches) == 1:
                item_id = matches[0]
        if item_id != native_id:
            self.aliases[native_id] = item_id
        if item_id in self.items:
            ts = self.items[item_id]['ts']
        yield from self.tool(item_id, turn, name, args, output_text(result), status, ts)

    def consume(self, record, offset):
        if not isinstance(record, dict) or not isinstance(p := record.get('payload'), dict):
            return
        typ, sub, ts = record.get('type'), p.get('type'), record.get('timestamp')
        meta = p.get('internal_chat_message_metadata_passthrough')
        hint = meta.get('turn_id') if isinstance(meta, dict) else None
        turn = p.get('turn_id') or hint or self.turn
        fallback_id = f'line@{offset}'
        if typ == 'turn_context' or (typ == 'event_msg' and sub in {'task_started', 'turn_started'}):
            self.turn = turn
        elif typ == 'event_msg':
            if sub == 'item_completed' and isinstance(item := p.get('item'), dict):
                kind = item.get('type')
                if kind in {'UserMessage', 'AgentMessage', 'Plan'}:
                    role = 'user' if kind == 'UserMessage' else 'assistant'
                    text = item.get('text', '') if kind == 'Plan' else fragments(item.get('content'))
                    yield from self.store(item.get('id') or fallback_id, turn, role, text,
                                          timestamp(p.get('completed_at_ms'), ts),
                                          images=image_refs('codex', record, offset) if role == 'user' else ())
                elif kind in TYPED_TOOLS:
                    yield from self.typed_tool(item, turn, timestamp(p.get('started_at_ms'), ts))
            elif sub == 'user_message':  # legacy; raw role=user includes harness text
                yield from self.store(p.get('id') or fallback_id, turn, 'user',
                                      p.get('message', ''), ts, images=image_refs('codex', record, offset))
            elif sub in {'task_complete', 'turn_complete', 'turn_aborted'}:
                for key in list(self.pending):
                    if key[0] == turn:
                        item_id, _, _ = self.pending.pop(key)
                        if sub == 'turn_aborted':
                            yield from self.finish(item_id, 'Turn interrupted before a result was recorded', 'error')
                if turn == self.turn:
                    self.turn = None
        elif typ == 'response_item':
            if (sub in {'message', 'agent_message'} and (p.get('role') == 'assistant' or sub == 'agent_message')
                    and p.get('status') not in {'in_progress', 'incomplete'}):
                item_id = p.get('id') or fallback_id
                message = fragments(p.get('content'))
                if message and item_id not in self.items:
                    yield from self.store(item_id, turn, 'assistant', message, ts)
            elif sub in CALL_TYPES:
                call_id = p.get('call_id') or (p.get('id') if sub == 'local_shell_call' else None)
                item_id = call_id or p.get('id') or fallback_id
                if item_id in self.items:
                    return
                name = p.get('name') or ('local_shell' if sub == 'local_shell_call' else sub)
                args = p.get('input', p.get('arguments', p.get('action')))
                script = args.strip() if isinstance(args, str) else ''
                hidden = name == 'exec' and bool(DISCOVERY.fullmatch(script))
                match = DELEGATE.match(script) if name == 'exec' and script.count('tools.') == 1 else None
                delegate = match[1] if match else name
                approval = bool(delegate == 'exec_command' and ESCALATION.search(script))
                self.pending[(turn, call_id or item_id)] = (None if hidden else item_id, delegate, approval)
                if not hidden:
                    if call_id:
                        self.tool_starts[call_id] = (turn, item_id)
                    yield from self.tool(item_id, turn, delegate, args, None, 'running', ts)
            elif sub in OUTPUT_TYPES:
                key = (turn, p.get('call_id'))
                if key not in self.pending:
                    return
                item_id, _, approval = self.pending.pop(key)
                if item_id:
                    value = p.get('output')
                    yield from self.finish(item_id, output_text(value), outcome(value, approval=approval, flags=p))
