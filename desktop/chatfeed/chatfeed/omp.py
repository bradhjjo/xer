"""Oh-my-pi's additions to the Pi session tree."""

import re

from .detail import display_text
from .metadata import fields, line_counts, one_line, settings, tool_metadata
from .pi import Conversation, Session, blocks
from .sources import omp_sources


_DIFF_LINE = re.compile(r'^([ +\-])\d+\|')


def edit_counts(details):
    diffs = details.get('diffs')
    if not isinstance(diffs, list):
        diffs = [details]
    added = removed = 0
    if not diffs or len(diffs) > 64:
        return {}
    for file in diffs:
        file = fields(file)
        diff = file.get('diff')
        if file.get('diffOmitted') or not isinstance(diff, str) or not diff or len(diff) > 128 * 1024:
            return {}
        for line in diff.splitlines():
            match = _DIFF_LINE.match(line)
            if not match:
                return {}
            added += match[1] == '+'
            removed += match[1] == '-'
    return line_counts(added, removed)


def ask_answers(details):
    answers = details.get('answers')
    if not isinstance(answers, list) or details.get('timedOut'):
        return {}
    rows = []
    for answer in answers[:8]:
        answer = fields(answer)
        prompt = one_line(answer.get('question'), 256)
        values = answer.get('answer')
        if not isinstance(values, list):
            values = [values]
        texts = [text for value in values[:8] if (text := one_line(value))]
        if prompt and texts:
            rows.append({'question': prompt, 'answers': texts})
    return {'questions': rows} if rows else {}


class OmpConversation(Conversation):
    def __init__(self):
        super().__init__()
        self.settings = {}

    def assistant_settings(self, entry):
        msg = entry['message']
        return {**self.settings, **settings(msg.get('model'), msg.get('effort'))}

    def call_metadata(self, block):
        return tool_metadata(block.get('name'), block.get('intent'))

    def result_metadata(self, msg, tool):
        if tool['status'] != 'completed':
            return {}
        details = fields(msg.get('details'))
        if tool['kind'] == 'edit':
            return edit_counts(details)
        if tool['kind'] == 'question':
            return ask_answers(details)
        if tool['kind'] == 'web_search' and msg.get('sources'):
            return {'sources': msg['sources']}
        return {}

    def ingest(self, entry, images):
        kind = entry.get('type')
        if kind == 'model_change':
            self.settings.update(settings(entry.get('model') or entry.get('modelId')))
        elif kind == 'thinking_level_change':
            self.settings.update(settings(effort=entry.get('thinkingLevel')))
        else:
            yield from super().ingest(entry, images)


_PRIVATE = {'providerPayload', 'preserveData', 'credentialId', 'credential_pin'}


def display_args(value, depth=0):
    if depth == 32:
        return None
    if isinstance(value, list):
        return [display_args(part, depth + 1) for part in value]
    if isinstance(value, dict):
        return {key: display_args(part, depth + 1) for key, part in value.items() if key not in _PRIVATE}
    return value


class OmpSession(Session):
    agent = 'omp'
    conversation_type = OmpConversation

    def prepare(self, entry):
        # Every entry is a possible parent, but only retain display data.
        clean = {key: entry[key] for key in ('id', 'parentId', 'type', 'timestamp', 'model',
                 'modelId', 'thinkingLevel', 'tokensBefore', 'tokensAfter', 'attribution') if key in entry}
        if entry.get('type') != 'message':
            return clean
        msg = fields(entry.get('message'))
        if entry.get('attribution') == 'agent' or msg.get('attribution') == 'agent':
            return clean
        out = {key: msg[key] for key in ('role', 'model', 'effort', 'stopReason', 'errorMessage', 'command',
               'output', 'cancelled', 'exitCode', 'toolCallId', 'toolName', 'isError', 'durationMs',
               'thinkingDurationMs') if key in msg}
        content = []
        for block in blocks(msg.get('content')):
            if block.get('type') == 'text' and isinstance(block.get('text'), str):
                content.append({'type': 'text', 'text': block['text']})
            elif block.get('type') == 'toolCall' and msg.get('role') == 'assistant':
                call = {key: block[key] for key in ('type', 'id', 'name', 'intent') if key in block}
                args = fields(block.get('arguments'))
                call['arguments'] = display_text(display_args(args), compact=True)
                content.append(call)
        out['content'] = content
        if msg.get('role') == 'toolResult':
            details = fields(msg.get('details'))
            out['details'] = {key: details[key] for key in ('diff', 'diffs', 'diffOmitted', 'answers', 'timedOut')
                              if key in details}
            if msg.get('toolName') == 'web_search' and not msg.get('isError') and (sources := omp_sources(details)):
                out['sources'] = sources
        clean['message'] = out
        return clean
