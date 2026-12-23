"""Small, display-only metadata shared by transcript adapters."""

from collections import OrderedDict
import json
import re

from .detail import display_text

_GROUPS = {
    'read': 'read read_file view_file view_code_item cat list_directory ls',
    'search': 'grep glob find search search_files grep_search find_by_name rg ast_grep',
    'edit': 'edit write multiedit notebookedit apply_patch write_file replace_file_content multi_replace_file_content ast_edit',
    'command': 'bash powershell shell shell_command exec exec_command local_shell run_command command_status write_stdin',
    'web_search': 'websearch web_search search_web web_search_call',
    'fetch': 'webfetch web_fetch fetch read_url_content open_url',
    'agent': 'agent task spawn_agent wait_agent send_input resume_agent close_agent',
    'question': 'ask askuserquestion request_user_input ask_user ask_user_question',
}
KINDS = {name: kind for kind, names in _GROUPS.items() for name in names.split()}
NOTICES = {'context_cleared': 'Context cleared', 'context_compacted': 'Compacted conversation',
           'turn_interrupted': 'Turn interrupted'}


def tool_kind(name):
    return KINDS.get(name.lower(), 'other') if isinstance(name, str) else 'other'


def one_line(text, limit=160):
    if not isinstance(text, str):
        return ''
    # Bound the work as well as the output; descriptions are not full details.
    text = ' '.join(display_text(text).split(maxsplit=limit)[:limit])
    return text if len(text) <= limit else text[:limit - 1].rstrip() + '…'


def tool_metadata(name, description=None):
    meta = {'kind': tool_kind(name)}
    if label := one_line(description):
        meta['description'] = label
    return meta


def fields(value):
    if isinstance(value, str) and len(value) <= 128 * 1024:
        try:
            value = json.loads(value)
        except (ValueError, RecursionError):
            return {}
    return value if isinstance(value, dict) else {}


def settings(model=None, effort=None):
    return {key: value[:160] for key, value in (('model', model), ('effort', effort))
            if isinstance(value, str) and value}


def millis(value):
    return value if type(value) is int and 0 <= value <= 2**53 - 1 else None


def notice_text(kind, before=None, after=None, *, saved=None):
    text = NOTICES[kind]
    if millis(before) is not None and millis(after) is not None:
        saved = before - after
    if kind == 'context_compacted' and millis(saved):
        count = f'{saved / 1_000_000:.1f}M' if saved >= 999_950 else f'{saved / 1000:.1f}k' if saved >= 1000 else str(saved)
        return f'{text} · saved {count} tokens'
    return text


def line_counts(added, removed):
    if millis(added) is not None and millis(removed) is not None:
        return {'addedLines': added, 'removedLines': removed}
    return {}


def structured_counts(patch):
    if not isinstance(patch, list) or not patch:
        return {}
    added = removed = 0
    for hunk in patch:
        lines = fields(hunk).get('lines')
        if not isinstance(lines, list):
            return {}
        for line in lines:
            if not isinstance(line, str) or not line.startswith((' ', '+', '-', '\\ No newline')):
                return {}
            added += line.startswith('+')
            removed += line.startswith('-')
    return line_counts(added, removed)


_PATCH_HEADER = re.compile(r'\*\*\* (Add|Update|Delete) File: .+')


def patch_counts(patch):
    if not isinstance(patch, str) or len(patch) > 128 * 1024:
        return {}
    lines = patch.strip('\n').split('\n')
    if len(lines) < 3 or lines[0] != '*** Begin Patch' or lines[-1] != '*** End Patch':
        return {}
    added = removed = 0
    mode = None
    for line in lines[1:-1]:
        if match := _PATCH_HEADER.fullmatch(line):
            mode = match[1]
            if mode == 'Delete':   # apply_patch does not log deleted file length
                return {}
        elif mode and line.startswith('+'):
            added += 1
        elif mode == 'Update' and line.startswith('-'):
            removed += 1
        elif mode != 'Update' or not line.startswith((' ', '@@', '*** Move to: ', '*** End of File')):
            return {}
    return line_counts(added, removed) if mode else {}


class RecentRows(OrderedDict):
    """Bound correlation history independently of the server's wire history."""

    def __init__(self):
        super().__init__()
        self.chars = 0
        self.weights = {}

    def clear(self):
        super().clear()
        self.weights.clear()
        self.chars = 0

    @staticmethod
    def weight(row):
        keys = ('id', 'text', 'turn', 'ts')
        weight = sum(len(value) for key in keys if isinstance(value := row.get(key), str))
        if tool := row['tool']:
            weight += sum(len(value) for value in tool.values() if isinstance(value, str))
        return weight

    def __setitem__(self, key, row):
        # Tools can lose their details after insertion. Store the original
        # weight so eviction accounts for those bytes conservatively.
        if key in self:
            self.chars -= self.weights.pop(key)
            self.pop(key)
        super().__setitem__(key, row)
        weight = self.weight(row)
        self.weights[key] = weight
        self.chars += weight
        while len(self) > 4096 or (len(self) > 1 and self.chars > 4 * 1024 * 1024):
            expired, _ = self.popitem(last=False)
            self.chars -= self.weights.pop(expired)


def questions_for_join(questions):
    if not isinstance(questions, list):
        return ()
    return tuple({key: value[key] for key in ('id', 'question', 'text')
                  if isinstance(value.get(key), str) and len(value[key]) <= 4096}
                 for value in questions[:8] if isinstance(value, dict))


def answered_questions(questions, result):
    """Normalize prompts and explicit answers, matched by id (or full prompt)."""
    answers = fields(result).get('answers')
    if not isinstance(questions, (list, tuple)) or not isinstance(answers, dict):
        return {}
    rows = []
    for value in questions[:8]:
        question = fields(value)
        prompt = question.get('question', question.get('text'))
        if not isinstance(prompt, str) or not prompt:
            continue
        key = question.get('id')
        answer = answers.get(key if isinstance(key, str) else prompt)
        if isinstance(answer, dict):
            answer = answer.get('answers')
        if isinstance(answer, str):
            answer = [answer]
        texts = [s for value in answer[:8] if (s := one_line(value, 160))] if isinstance(answer, list) else []
        if texts:
            rows.append({'question': one_line(prompt, 256), 'answers': texts})
    return {'questions': rows} if rows else {}
