import json
import unittest

from chatfeed.parsers import Parser


def lines(*records):
    return b''.join(json.dumps(record).encode() + b'\n' for record in records)


def step(index, kind, **values):
    return {'step_index': index, 'type': kind, 'status': 'DONE', **values}


def entry(ident, parent, kind, **values):
    return {'id': ident, 'parentId': parent, 'type': kind, **values}


def message(ident, parent, role, content, **values):
    return entry(ident, parent, 'message', message={'role': role, 'content': content, **values})


def tool(ident, name, arguments=None, **values):
    return {'type': 'toolCall', 'id': ident, 'name': name, 'arguments': arguments or {}, **values}


def rollout(kind, sub=None, **payload):
    return {'type': kind, 'payload': {'turn_id': 't', 'type': sub, **payload}}


class OmpFeedTest(unittest.TestCase):
    def test_branch_replays_state_without_injected_content(self):
        parser = Parser('omp')
        rows = parser.feed(lines(
            entry('m', None, 'model_change', model='example-model'),
            entry('e', 'm', 'thinking_level_change', thinkingLevel='medium'),
            message('u', 'e', 'user', 'public'),
            entry('cred', 'u', 'credential_pin', credentialId='hidden'),
            entry('ctx', 'cred', 'custom_message', content='hidden', preserveData='hidden'),
            message('i', 'ctx', 'user', 'hidden', attribution='agent'),
            entry('m2', 'i', 'model_change', model='other-model'),
            message('a', 'm2', 'assistant', [tool('one', 'bash', {'nested': {'providerPayload': 'hidden'}}, intent='Run\nprobe')]),
            message('r', 'a', 'toolResult', 'done', toolCallId='one'),
        ))
        user, running, done = rows
        self.assertEqual(user['text'], 'public')
        self.assertEqual([running['tool']['status'], done['tool']['status']], ['running', 'completed'])
        self.assertEqual(done['tool']['description'], 'Run probe')
        self.assertEqual((done['model'], done['effort']), ('other-model', 'medium'))
        self.assertNotIn('hidden', repr(rows))
        replay = parser.feed(lines(message('b', 'ctx', 'assistant', 'branch answer')))
        self.assertTrue(parser.reset)
        self.assertEqual([(r['id'], r['text']) for r in replay], [('u', 'public'), ('b', 'branch answer')])
        self.assertEqual(replay[-1]['model'], 'example-model')

    def test_question_edit_timing_and_compaction(self):
        rows = Parser('omp').feed(lines(
            message('u', None, 'user', 'request'),
            message('a', 'u', 'assistant', [tool('q', 'ask'), tool('e', 'edit')], thinkingDurationMs=36),
            message('qr', 'a', 'toolResult', 'chosen', toolCallId='q',
                    details={'answers': [{'question': 'Pick one?', 'answer': ['First']}, {'question': 'Skipped'}]}),
            message('er', 'qr', 'toolResult', 'edited', toolCallId='e', details={'diff': '-1|old\n+1|new\n+2|more'}),
            entry('c', 'er', 'compaction', tokensBefore=320000, tokensAfter=240, summary='do not publish'),
            message('after', 'c', 'assistant', 'after compaction', durationMs=1234),
        ))
        finished = [r['tool'] for r in rows if r['tool'] and r['tool']['status'] == 'completed']
        self.assertEqual(finished[0]['questions'], [{'question': 'Pick one?', 'answers': ['First']}])
        self.assertEqual((finished[1]['addedLines'], finished[1]['removedLines']), (2, 1))
        self.assertEqual(rows[-3]['text'], 'Compacted conversation · saved 319.8k tokens')
        self.assertEqual((rows[-2]['durationMs'], rows[-2]['thinkingDurationMs']), (1234, 36))
        self.assertNotIn('do not publish', repr(rows))


class AntigravityFeedTest(unittest.TestCase):
    def test_parallel_results_order_wrappers_errors_and_denials(self):
        parser = Parser('antigravity')
        user, command, read = parser.feed(lines(
            step(0, 'USER_INPUT', content='<USER_REQUEST>hello</USER_REQUEST>\n<ADDITIONAL_METADATA>hidden</ADDITIONAL_METADATA>'),
            step(1, 'SYSTEM_MESSAGE', content='hidden'),
            step(2, 'PLANNER_RESPONSE', thinking='hidden', model='example-medium', tool_calls=[
                {'name': 'run_command', 'args': json.dumps({'toolSummary': 'Check status'})},
                {'name': 'read_file', 'args': {'Path': '/fake/file'}},
            ]),
        ))
        self.assertEqual(user['text'], 'hello')
        self.assertEqual(command['tool']['description'], 'Check status')
        self.assertEqual((read['model'], read['effort']), ('example-medium', 'medium'))
        self.assertEqual(parser.feed(lines(step(3, 'GENERIC', content='ok', exit_code=0))), [])
        first, second, assistant = parser.feed(lines(
            step(4, 'GENERIC', status='ERROR', content='Encountered error: no file'),
            step(5, 'PLANNER_RESPONSE', content='Done', model='example-medium'),
        ))
        self.assertEqual((first['id'], first['tool']['status']), (command['id'], 'completed'))
        self.assertEqual((second['id'], second['tool']['status']), (read['id'], 'error'))
        self.assertEqual(assistant['text'], 'Done')
        start, denied = parser.feed(lines(
            step(6, 'PLANNER_RESPONSE', tool_calls=[{'name': 'run_command', 'args': '{}'}]),
            step(7, 'GENERIC', status='CANCELED', content='User denied the command'),
        ))
        self.assertEqual((start['id'], denied['tool']['status']), (denied['id'], 'denied'))

    def test_missing_result_does_not_complete_the_wrong_tool(self):
        parser = Parser('antigravity')
        parser.feed(lines(step(0, 'PLANNER_RESPONSE', tool_calls=[{'name': 'read_file'}, {'name': 'run_command'}])))
        self.assertEqual(parser.feed(lines(step(2, 'GENERIC', content='not the first result'))), [])
        self.assertEqual(parser.feed(lines(step(3, 'GENERIC', content='not linked'))), [])


class ExistingAgentMetadataTest(unittest.TestCase):
    def test_codex_finishes_edits_and_answers_and_reports_timing(self):
        patch = '*** Begin Patch\n*** Update File: demo\n@@\n-old\n+new\n*** End Patch'
        rows = Parser('codex').feed(lines(
            rollout('turn_context', model='raw-model', effort='high'),
            rollout('event_msg', 'user_message', id='u', message='request'),
            rollout('response_item', 'custom_tool_call', name='apply_patch', call_id='p', input=patch),
            rollout('response_item', 'custom_tool_call_output', call_id='p', output='Success'),
            rollout('response_item', 'function_call', name='request_user_input', call_id='q',
                    arguments=json.dumps({'description': 'Get choice', 'questions': [{'id': 'x', 'question': 'Pick?'}]})),
            rollout('response_item', 'function_call_output', call_id='q', output='{"answers":{"x":{"answers":["One"]}}}'),
            rollout('event_msg', 'item_completed', item={'type': 'Reasoning', 'id': 'r'}, started_at_ms=10, completed_at_ms=110),
            rollout('event_msg', 'task_complete', duration_ms=210),
            rollout('compacted', tokens_before=320000, tokens_after=240),
            rollout('event_msg', 'turn_aborted'),
        ))
        by_id = {row['id']: row for row in rows}
        self.assertEqual((by_id['p']['tool']['addedLines'], by_id['p']['tool']['removedLines']), (1, 1))
        self.assertEqual(by_id['q']['tool']['questions'], [{'question': 'Pick?', 'answers': ['One']}])
        self.assertEqual((by_id['q']['model'], by_id['q']['effort']), ('raw-model', 'high'))
        self.assertEqual((by_id['u']['durationMs'], by_id['u']['thinkingDurationMs']), (210, 100))
        self.assertEqual([r['noticeKind'] for r in rows[-2:]], ['context_compacted', 'turn_interrupted'])

    def test_claude_edits_and_questions_only_on_finished_results(self):
        parser = Parser('claude')
        prompt = 'Pick?'
        rows = parser.feed(lines(
            {'type': 'assistant', 'uuid': 'a', 'message': {'model': 'claude-model', 'content': [
                {'type': 'tool_use', 'id': 'q', 'name': 'AskUserQuestion', 'input': {'questions': [{'question': prompt}]}},
                {'type': 'tool_use', 'id': 'e', 'name': 'Edit', 'input': {'description': 'Fix\nspacing'}},
            ]}},
            {'type': 'user', 'uuid': 'r', 'toolUseResult': {'answers': {prompt: 'One'}},
             'message': {'content': [{'type': 'tool_result', 'tool_use_id': 'q', 'content': 'done'}]}},
            {'type': 'user', 'uuid': 's', 'toolUseResult': {'structuredPatch': [{'lines': [' unchanged', '-old', '+new']}]},
             'message': {'content': [{'type': 'tool_result', 'tool_use_id': 'e', 'content': 'done'}]}},
        ))
        self.assertNotIn('questions', rows[0]['tool'])
        self.assertEqual(rows[2]['tool']['questions'], [{'question': prompt, 'answers': ['One']}])
        self.assertEqual((rows[3]['tool']['kind'], rows[3]['tool']['description']), ('edit', 'Fix spacing'))
        self.assertEqual((rows[3]['tool']['addedLines'], rows[3]['tool']['removedLines']), (1, 1))
