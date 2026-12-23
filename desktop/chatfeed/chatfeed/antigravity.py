"""Antigravity CLI transcript steps. GENERIC results have no call identifier."""

import re

from .detail import detail, display_text
from .images import image_refs
from .metadata import (answered_questions, fields, line_counts, millis, notice_text, questions_for_join,
                       settings, structured_counts, tool_metadata)
from .pi import item, summary

_REQUEST = re.compile(r'^\s*<USER_REQUEST>\s*(.*?)\s*</USER_REQUEST>(?=\s*(?:<|$))', re.S)
_EFFORT = re.compile(r'-(none|low|medium|high|xhigh|max)$')
_DENIED = re.compile(r'\b(?:denied by (?:the )?user|rejected by (?:the )?user|user (?:denied|rejected) (?:this |the )?(?:tool|command|request|permission))\b', re.I)
_NOTICES = {'CONTEXT_COMPACTED': 'context_compacted', 'CONTEXT_CLEARED': 'context_cleared',
            'TURN_INTERRUPTED': 'turn_interrupted'}


def request(content):
    if not isinstance(content, str):
        return ''
    if match := _REQUEST.match(content):
        return match[1]
    # An incomplete wrapper or context-only entry isn't a user message.
    return '' if content.lstrip().startswith(('<USER_REQUEST>', '<ADDITIONAL_METADATA>', '<USER_SETTINGS_CHANGE>')) else content


def status(step):
    state = step.get('status')
    text = step.get('content')
    if state in ('DENIED', 'REJECTED', 'CANCELED_BY_USER') or (
            state in ('ERROR', 'CANCELED', 'CANCELLED') and isinstance(text, str) and _DENIED.search(text)):
        return 'denied'
    if state in ('ERROR', 'FAILED', 'CANCELED', 'CANCELLED') or step.get('exit_code') not in (None, 0):
        return 'error'
    if state == 'DONE':
        return 'completed'
    return 'running'


class Antigravity:
    def __init__(self):
        self.turn = None
        self.batch = []
        self.results = []
        self.next_result = None

    def clear_batch(self):
        self.batch.clear()
        self.results.clear()
        self.next_result = None

    def consume(self, record, offset):
        index = record.get('step_index')
        if type(index) is not int or index < 0:
            self.clear_batch()
            return
        ident = f'step:{index}'
        stamp = {'timestamp': record.get('created_at')}
        kind = record.get('type')
        if kind == 'GENERIC':
            if index != self.next_result or not self.batch:
                self.clear_batch()
                return
            state = status(record)
            if state == 'running':
                return
            row, args = self.batch[len(self.results)]
            tool = row['tool']
            output = display_text(record.get('content'))
            finished = {**tool, 'output': summary(output) or None, 'status': state, **detail('output', output)}
            if state == 'completed' and tool['kind'] == 'edit':
                finished.update(line_counts(record.get('addedLines'), record.get('removedLines')) or
                                structured_counts(record.get('structuredPatch')))
            if state == 'completed' and tool['kind'] == 'question':
                finished.update(answered_questions(args.get('questions'), record.get('result', record.get('content'))))
            updated = {**row, 'tool': finished}
            if images := image_refs('antigravity', record, offset):
                updated['_images'] = images
            self.results.append(updated)
            self.next_result += 1
            if len(self.results) == len(self.batch):
                # Don't commit an order-only match from an incomplete parallel batch.
                yield from self.results
                self.clear_batch()
            return

        self.clear_batch()
        if kind == 'USER_INPUT' and record.get('source') in (None, 'USER_EXPLICIT'):
            text = request(record.get('content'))
            if text.strip():
                self.turn = ident
                row = item(stamp, ident, self.turn, 'user', text)
                for key in ('durationMs', 'thinkingDurationMs'):
                    if (value := millis(record.get(key))) is not None:
                        row[key] = value
                yield row
        elif kind == 'PLANNER_RESPONSE':
            model = record.get('model')
            match = _EFFORT.search(model) if isinstance(model, str) else None
            meta = settings(model, match[1] if match else record.get('effort'))
            content = record.get('content')
            if isinstance(content, str) and content.strip():
                yield {**item(stamp, ident, self.turn, 'assistant', content), **meta}
            calls = record.get('tool_calls')
            if not isinstance(calls, list) or not 0 < len(calls) <= 32:
                return
            for position, call in enumerate(calls):
                call = fields(call)
                name = call.get('name')
                if not isinstance(name, str) or not name:
                    self.clear_batch()
                    return
                raw = call.get('args', call.get('arguments'))
                args = fields(raw)
                label = call.get('toolSummary') or args.get('toolSummary')
                text = display_text(raw, compact=True)
                tool = {'name': name, 'input': summary(text), 'output': None, 'status': 'running',
                        **tool_metadata(name, label), **detail('input', text)}
                row = {**item(stamp, f'{ident}:tool:{position}', self.turn, 'tool', tool=tool), **meta}
                questions = questions_for_join(args.get('questions')) if tool['kind'] == 'question' else ()
                self.batch.append((row, {'questions': questions}))
                yield row
            self.next_result = index + 1
        elif isinstance(kind, str) and kind in _NOTICES:
            notice = _NOTICES[kind]
            text = notice_text(notice, record.get('tokens_before'), record.get('tokens_after'))
            yield {**item(stamp, ident, self.turn, 'notice', text), 'noticeKind': notice}
            self.turn = None
