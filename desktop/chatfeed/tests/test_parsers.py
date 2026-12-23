import json
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from chatfeed.detail import LIMIT, detail
from chatfeed.parsers import DETAIL_ROWS, Parser


def lines(*records):
    return b"".join(json.dumps(record, ensure_ascii=False).encode() + b"\n" for record in records)


class ParserTest(unittest.TestCase):
    def test_cancelled_queue_entry_does_not_move_a_later_identical_prompt(self):
        rows = Parser("claude").feed(lines(
            dict(type="queue-operation", operation="enqueue", content="Repeat"),
            dict(type="assistant", uuid="a", message={"content": [{"type": "text", "text": "Earlier answer"}]}),
            dict(type="queue-operation", operation="remove", content="Repeat"),
            dict(type="queue-operation", operation="dequeue"),
            dict(type="user", uuid="u", message={"content": "Repeat"}),
        ))
        self.assertEqual([(row["id"], row.get("before")) for row in rows], [("a", None), ("u", None)])

    def test_a_message_sent_mid_turn_shows_between_the_tools_in_the_same_turn(self):
        def tool(ident):
            return {"type": "tool_use", "id": ident, "name": "Bash", "input": {"command": "true"}}
        rows = Parser("claude").feed(lines(
            dict(type="user", uuid="u", promptId="p", message={"content": "Release"}),
            dict(type="assistant", uuid="a1", message={"content": [tool("t1")]}),
            dict(type="queue-operation", operation="enqueue", content="Also bigger"),
            dict(type="queue-operation", operation="remove", content="Also bigger"),
            dict(type="attachment", uuid="m", attachment={
                "type": "queued_command", "prompt": "Also bigger", "commandMode": "prompt",
                "origin": {"kind": "human"}}),
            dict(type="attachment", uuid="n", attachment={
                "type": "queued_command", "prompt": "from a hook", "commandMode": "prompt",
                "origin": {"kind": "task-notification"}}),
            dict(type="attachment", uuid="o", attachment={"type": "todo_reminder", "content": []}),
            dict(type="assistant", uuid="a2", message={"content": [tool("t2")]}),
        ))
        self.assertEqual([(row["id"], row["role"], row["turn"]) for row in rows],
                         [("u", "user", "p"), ("t1", "tool", "p"), ("m", "user", "p"), ("t2", "tool", "p")])
        self.assertEqual(rows[2]["text"], "Also bigger")

    def test_claude_tool_and_user_filters(self):
        parser = Parser("claude")

        def claude(kind, ident, content, **fields):
            return dict(type=kind, uuid=ident, message={"content": content}, **fields)

        tool = {"type": "tool_use", "id": "call", "name": "Bash", "input": {
            "command": "x" * 300, "description": "  Wait in\n the background  "
        }}
        rows = parser.feed(lines(
            claude("user", "hidden", "harness prompt", isMeta=True),
            claude("user", "hidden2", "<system-reminder>context</system-reminder>"),
            claude("user", "u", "안녕"),
            claude("assistant", "a", [{"type": "thinking", "thinking": "hidden"}, tool]),
        ))
        self.assertEqual([row["id"] for row in rows], ["u", "call"])
        self.assertEqual([row["turn"] for row in rows], ["u", "u"])
        self.assertEqual(rows[1]["tool"]["status"], "running")
        self.assertEqual(rows[1]["tool"]["description"], "Wait in the background")
        self.assertEqual(rows[1]["tool"]["inputDetail"], "x" * 300)
        self.assertLessEqual(len(rows[1]["tool"]["input"]), 240)

        denied = claude("user", "denial", [
            {"type": "tool_result", "tool_use_id": "call", "is_error": True, "content": "No"}
        ], toolDenialBeforeRun=True)
        final, = parser.feed(lines(denied))
        self.assertEqual((final["id"], final["tool"]["status"]), ("call", "denied"))
        self.assertEqual(final["tool"]["description"], "Wait in the background")
        self.assertEqual(parser.feed(lines(denied)), [])

    def test_claude_background_notifications_do_not_open_a_turn(self):
        parser = Parser("claude")
        envelope = "<task-notification>\n<task-id>abc</task-id>\n<status>completed</status>\n</task-notification>"

        def record(ident, text, **metadata):
            return dict(type="user", uuid=ident, promptId=ident, turnPromptId=ident,
                        userType="external", message={"role": "user", "content": text}, **metadata)

        injected = record("bg", "\n" + envelope, rowSource="recorded",
                          origin={"kind": "task-notification", "producer": "session-task", "runId": "abc"})
        rows = parser.feed(lines(record("u", "Wait", origin={"kind": "human"}), injected,
                                 dict(type="system", subtype="turn_duration", durationMs=250),
                                 record("typed", envelope, origin={"kind": "human"}),
                                 record("legacy", envelope),
                                 record("malformed", envelope, origin="task-notification")))
        self.assertEqual([(r["id"], r.get("durationMs")) for r in rows[:2]], [("u", None), ("u", 250)])
        self.assertEqual([(r["id"], r["text"]) for r in rows[2:]],
                         [(ident, envelope) for ident in ("typed", "legacy", "malformed")])

    def test_claude_preserves_numbered_read_text_not_reminders_or_attachments(self):
        parser = Parser('claude')
        start, end = parser.feed(lines(
            dict(type='assistant', message={'content': [
                dict(type='tool_use', id='read', name='Read', input={
                    'file_path': '/a/b  c.json', 'system_prompt': 'hidden prompt',
                }),
            ]}),
            dict(type='user', toolUseResult={'stdout': 'hidden extra'}, message={'content': [
                dict(type='tool_result', tool_use_id='read', content=[
                    dict(type='text', text='   41\t   hello\n   42\t\n\n\n<system-reminder>hidden</system-reminder>'),
                    dict(type='image', source={'data': 'hidden base64'}),
                    dict(type='text', text='<claude-code-hook-result>hidden hook</claude-code-hook-result>'),
                ]),
            ]}),
        ))
        self.assertEqual(start['tool']['input'], '/a/b c.json')
        self.assertEqual(end['tool']['inputDetail'], '/a/b  c.json')
        self.assertEqual(end['tool']['output'], '41 hello 42')
        self.assertEqual(end['tool']['outputDetail'], '   41\t   hello\n   42\t\n')
        self.assertIs(end['tool']['outputTruncated'], False)
        self.assertNotIn('hidden', repr(end))

    def test_claude_read_keeps_literal_tags_and_json_in_summaries_and_details(self):
        samples = (
            '  41\tpattern = "<system-reminder>"\n  42\tstill here\n',
            '  41\t<system-reminder>literal pair</system-reminder>\n  42\tstill here\n',
            'initial text\n\n<claude-code-hook-result>literal hook</claude-code-hook-result>\nfinal text\n',
            'Read contains <system-reminder/> and <user-prompt-submit-hook>unfinished\nNext line',
            ' {\n\t"type": "file", "thinking": [ 1 ], "_meta": {"reasoning": true}\n}\n',
            '   1\tfoo\n   2\t\n   3\t<system-reminder>literal at EOF</system-reminder>',
        )
        for text in samples:
            with self.subTest(text=text):
                _, end = Parser('claude').feed(lines(
                    dict(type='assistant', message={'content': [
                        dict(type='tool_use', id='read', name='Read', input={'file_path': 'source'}),
                    ]}),
                    dict(type='user', message={'content': [
                        dict(type='tool_result', tool_use_id='read', content=text),
                        dict(type='text', text='<system-reminder>separate injected text</system-reminder>'),
                    ]}),
                ))
                self.assertEqual(end['tool']['outputDetail'], text)
                self.assertEqual(end['tool']['output'], ' '.join(text.split()))

    def test_claude_drops_complete_whole_trailing_envelopes_but_not_an_unclosed_one(self):
        prefix = 'file contents\r\n'
        result = prefix + ('\r\n\r\n<system-reminder>hidden</system-reminder>\r\n\r\n'
                           '<user-prompt-submit-hook status="ok">hidden</user-prompt-submit-hook>')
        for expected, text in ((prefix, result), (prefix + '\n\n<system-reminder>', prefix + '\n\n<system-reminder>')):
            _, end = Parser('claude').feed(lines(
                dict(type='assistant', message={'content': [dict(type='tool_use', id='call', name='Bash')]}),
                dict(type='user', message={'content': [dict(type='tool_result', tool_use_id='call', content=text)]}),
            ))
            self.assertEqual(end['tool']['outputDetail'], expected)

    def test_detail_caps_utf8_at_codepoint_boundaries(self):
        prefix = 'x' * (LIMIT - 3)
        self.assertEqual(detail('output', prefix + '😀'), {
            'outputDetail': prefix, 'outputTruncated': True,
        })
        exact = '값' + prefix
        self.assertEqual(detail('input', exact), {'inputDetail': exact, 'inputTruncated': False})
        self.assertEqual(len(detail('input', '😀' * LIMIT)['inputDetail'].encode()), LIMIT)
        self.assertEqual(detail('output', '\n\tx\n')['outputDetail'], '\n\tx\n')

    def test_parser_cache_evicts_details_without_mutating_published_rows(self):
        parser = Parser('claude')
        results = parser.feed(lines(*(dict(type='assistant', message={'content': [
            dict(type='tool_use', id=str(i), name='Bash', input={'command': 'a\nb'}),
        ]}) for i in range(DETAIL_ROWS + 1))))
        self.assertEqual(results[0]['tool']['inputDetail'], 'a\nb')
        self.assertNotIn('inputDetail', parser.items['0']['tool'])
        self.assertEqual(parser.items['0']['tool']['input'], 'a b')
        self.assertEqual(len(parser.detailed), DETAIL_ROWS)

    def test_claude_items_carry_the_model_and_effort_that_answered(self):
        parser = Parser("claude")
        answer, tool = parser.feed(lines(dict(type="assistant", uuid="a", effort="medium", message={
            "model": "claude-opus-5-5", "content": [
                {"type": "text", "text": "Hi"},
                {"type": "tool_use", "id": "t", "name": "Bash", "input": {"command": "ls"}},
            ]})))
        self.assertEqual((answer["model"], answer["effort"]), ("claude-opus-5-5", "medium"))
        self.assertEqual((tool["model"], tool["effort"]), ("claude-opus-5-5", "medium"))
        error, = parser.feed(lines(dict(type="assistant", uuid="e", isApiErrorMessage=True, message={
            "model": "<synthetic>", "content": [{"type": "text", "text": "Failed"}]})))
        self.assertNotIn("model", error)
        self.assertNotIn("effort", error)

    def test_claude_progress_updates_are_sent_but_no_other_thinking(self):
        def thinking(ident, text, **fields):
            return dict(type="assistant", uuid=ident, message={"model": "claude-opus-5-6", "content": [
                {"type": "thinking", "thinking": text, "signature": "s"}]}, **fields)
        rows = Parser("claude").feed(lines(
            dict(type="user", uuid="u", message={"content": "Go"}),
            thinking("empty", "", thinkingDisplay="updates"),
            thinking("update", "Running the tests next.\n\n", thinkingDisplay="updates"),
            thinking("summary", "private", thinkingDisplay="summarized"),
            thinking("omitted", "private", thinkingDisplay="omitted"),
            thinking("unmarked", "private"),
            thinking("side", "private", thinkingDisplay="updates", isSidechain=True),
        ))
        self.assertEqual([(row["id"], row["role"], row["text"], row["turn"]) for row in rows],
                         [("u", "user", "Go", "u"), ("update", "assistant", "Running the tests next.", "u")])

    def test_claude_background_shells_report_their_end_once(self):
        def notification(task, status="<status>completed</status>"):
            return f"<task-notification>\n<task-id>{task}</task-id>\n{status}\n</task-notification>"

        def call(ident, name="Bash"):
            return dict(type="assistant", uuid=f"a-{ident}", message={"content": [
                {"type": "tool_use", "id": ident, "name": name, "input": {"command": "sleep 9"}}]})

        def result(ident, **metadata):
            return dict(type="user", uuid=f"r-{ident}", toolUseResult=metadata, message={"content": [
                {"type": "tool_result", "tool_use_id": ident, "content": "ok"}]})

        parser = Parser("claude")
        rows = parser.feed(lines(dict(type="user", uuid="u", message={"content": "Go"}), call("plain"), result("plain"),
                                 *(record for n in "123" for record in (call(n), result(n, backgroundTaskId=f"b{n}")))))
        state = {row["id"]: row["tool"].get("background") for row in rows if row["tool"]}
        self.assertEqual(state, {"plain": None, "1": "running", "2": "running", "3": "running"})
        self.assertEqual(parser.items["1"]["tool"]["status"], "completed")

        enqueue = dict(type="queue-operation", operation="enqueue")
        self.assertEqual(parser.feed(lines({**enqueue, "content": notification("b1", "")},
                                           {**enqueue, "content": notification("other")},
                                           {**enqueue, "content": "See " + notification("b1")})), [])
        ended, = parser.feed(lines({**enqueue, "content": notification("b1")},
                                   dict(type="user", uuid="n", origin={"kind": "task-notification"},
                                        message={"content": notification("b1")})))
        self.assertEqual((ended["id"], ended["tool"]["background"], ended["tool"]["outputDetail"]), ("1", "ended", "ok"))
        ended, = parser.feed(lines(dict(type="user", uuid="n2", origin={"kind": "task-notification"},
                                        message={"content": notification("b2", "<status>killed</status>")})))
        self.assertEqual((ended["id"], ended["tool"]["background"]), ("2", "ended"))
        rows = parser.feed(lines(call("stop", "TaskStop"), result("stop", task_id="b3", task_type="local_bash")))
        self.assertEqual([(row["id"], row["tool"].get("background")) for row in rows],
                         [("stop", None), ("stop", None), ("3", "ended")])

    def test_claude_turn_timings_update_the_original_user_and_do_not_leak(self):
        parser = Parser("claude")
        user = dict(type="user", uuid="u", turnPromptId="prompt", message={"content": "Hello"})
        thought = dict(type="assistant", uuid="t", thinkingDurationMs=4000,
                       message={"content": [{"type": "thinking", "thinking": "private"}]})
        duration = dict(type="system", subtype="turn_duration", durationMs=72500)
        initial, = parser.feed(lines(user))
        self.assertNotIn("durationMs", initial)
        update, = parser.feed(lines(thought))
        self.assertEqual(update, {**initial, "thinkingDurationMs": 4000})
        self.assertEqual(parser.feed(lines(thought, {**thought, "isSidechain": True},
                                          {**thought, "uuid": "bad", "thinkingDurationMs": True})), [])
        update, = parser.feed(lines({**thought, "uuid": "t2", "thinkingDurationMs": 2000}))
        self.assertEqual(update, {**initial, "thinkingDurationMs": 6000})
        final, = parser.feed(lines(duration))
        self.assertEqual(final, {**update, "durationMs": 72500})
        self.assertEqual(parser.feed(lines(duration)), [])

        next_user, = parser.feed(lines({**user, "uuid": "u2"}))
        final, = parser.feed(lines({**duration, "durationMs": 39000}))
        self.assertEqual(final, {**next_user, "durationMs": 39000})
        self.assertEqual(list(parser.items), ["u", "u2"])

    def test_claude_session_notices_without_synthetic_user_bubbles(self):
        parser = Parser("claude")

        def user(uuid, content, **fields):
            return dict(type="user", uuid=uuid, message={"content": content}, **fields)

        rows = parser.feed(lines(
            user("clear", "<command-name>/clear</command-name><command-args></command-args>", isMeta=True),
            dict(type="system", subtype="local_command", uuid="duplicate", commandRun={"command": "clear"}),
            user("input", [
                {"type": "text", "text": "<SYSTEM> is literal"},
                {"type": "text", "text": "Keep this <system-reminder>hidden</system-reminder>please"},
            ]),
            user("stdout", "<local-command-stdout>private</local-command-stdout>"),
            user("command", "<command-message>help</command-message><command-args />"),
            user("hooks", '<claude-code-hook-result status="ok">private</claude-code-hook-result>'
                          '<user-prompt-submit-hook>private</user-prompt-submit-hook>'),
            user("wrapped", "<local-command-caveat>do not show</local-command-caveat>"),
            dict(type="system", subtype="compact_boundary", uuid="compact", isMeta=True),
            user("summary", "private compacted summary", isCompactSummary=True),
            user("work", "Continue"),
            dict(type="assistant", uuid="a", message={"content": [
                {"type": "tool_use", "id": "call", "name": "Bash"},
            ]}),
            user("tool-stop", [{"type": "tool_result", "tool_use_id": "call", "is_error": True,
                                "content": "[Request interrupted by user for tool use]"}], interruptedMessageId="a"),
            user("stop-again", "[Request interrupted by user]", rowSource="harness"),
            dict(type="system", subtype="turn_duration", durationMs=500),
            user("next", "Next"),
            user("stop", "[Request interrupted by user]", rowSource="harness", isMeta=True),
        ))
        self.assertEqual([(row["id"], row["role"], row.get("noticeKind"), row["text"]) for row in rows], [
            ("clear", "notice", "context_cleared", "Context cleared"),
            ("input", "user", None, "<SYSTEM> is literal\nKeep this <system-reminder>hidden</system-reminder>please"),
            ("compact", "notice", "context_compacted", "Compacted conversation"),
            ("work", "user", None, "Continue"),
            ("call", "tool", None, ""),
            ("call", "tool", None, ""),
            ("tool-stop", "notice", "turn_interrupted", "Turn interrupted"),
            ("next", "user", None, "Next"),
            ("stop", "notice", "turn_interrupted", "Turn interrupted"),
        ])
        self.assertEqual(rows[5]["tool"]["status"], "error")
        self.assertEqual(rows[6]["turn"], "work")
        self.assertEqual(rows[8]["turn"], "next")
        self.assertFalse(parser.reset)

    def test_claude_compaction_divider_says_how_many_tokens_it_saved(self):
        def boundary(uuid, **meta):
            return dict(type="system", subtype="compact_boundary", uuid=uuid, compactMetadata=meta)

        rows = Parser("claude").feed(lines(
            boundary("big", preTokens=365499, postTokens=45739, cumulativeDroppedTokens=319760),
            boundary("old", cumulativeDroppedTokens=1_240_000),
            boundary("small", preTokens=900, postTokens=88),
            boundary("none", trigger="manual"),
        ))
        self.assertEqual([row["text"] for row in rows], [
            "Compacted conversation · saved 319.8k tokens",
            "Compacted conversation · saved 1.2M tokens",
            "Compacted conversation · saved 812 tokens",
            "Compacted conversation",
        ])

    def test_claude_keeps_literal_tags_and_interruption_markers_in_user_prompts(self):
        prompts = (
            "Explain what <system-reminder> means and when to use it.",
            "<system-reminder>",
            "Explain what <command-name> means.",
            "<command-name>/clear</command-name> is an example, not an instruction.",
            "<claude-code-hook-result> has no closing tag here. Keep this text.",
            "Explain <user-prompt-submit-hook>this</user-prompt-submit-hook>.",
            "[Request interrupted by user]",
            "[Request interrupted by user for tool use]",
        )
        for text in prompts:
            with self.subTest(text=text):
                parser = Parser("claude")
                row, = parser.feed(lines(dict(type="user", uuid="u", message={"content": text})))
                self.assertEqual((row["role"], row["text"], row["turn"]), ("user", text, "u"))

    def test_claude_local_command_stdout_preserves_text_after_unclosed_tag(self):
        parser = Parser("claude")
        row, = parser.feed(lines(dict(
            type="system", subtype="local_command", uuid="result",
            content="<local-command-stdout><system-reminder>private</system-reminder>"
                    "Output <system-reminder> keep this</local-command-stdout>",
        )))
        self.assertEqual((row["role"], row["text"]), ("notice", "Output <system-reminder> keep this"))

    def test_claude_tool_output_without_interrupt_metadata_does_not_interrupt_turn(self):
        for is_error in (False, True):
            for marker, mixed_content in (
                ("[Request interrupted by user]", False),
                ("[Request interrupted by user for tool use]", True),
            ):
                with self.subTest(marker=marker, mixed_content=mixed_content, is_error=is_error):
                    parser = Parser("claude")
                    blocks = [{"type": "tool_result", "tool_use_id": "call", "is_error": is_error, "content": marker}]
                    if mixed_content:
                        blocks.insert(0, {"type": "text", "text": marker})
                    rows = parser.feed(lines(
                        dict(type="user", uuid="u", message={"content": "Continue"}),
                        dict(type="assistant", uuid="a", message={"content": [
                            {"type": "tool_use", "id": "call", "name": "Bash"},
                        ]}),
                        dict(type="user", uuid="result", message={"content": blocks}),
                        dict(type="assistant", uuid="reply", message={"content": [{"type": "text", "text": "Done"}]}),
                        dict(type="system", subtype="turn_duration", durationMs=500),
                    ))
                    self.assertEqual([row["id"] for row in rows], ["u", "call", "call", "reply", "u"])
                    self.assertEqual(rows[2]["tool"]["status"], "error" if is_error else "completed")
                    self.assertEqual(rows[2]["tool"]["output"], marker)
                    self.assertEqual(rows[3]["turn"], "u")
                    self.assertEqual(rows[4]["durationMs"], 500)

    def test_claude_harness_stop_after_tool_result_still_interrupts(self):
        parser = Parser("claude")
        marker = "[Request interrupted by user for tool use]"
        rows = parser.feed(lines(
            dict(type="user", uuid="u", message={"content": "Continue"}),
            dict(type="assistant", uuid="a", message={"content": [
                {"type": "tool_use", "id": "call", "name": "Bash"},
            ]}),
            dict(type="user", uuid="result", message={"content": [
                {"type": "tool_result", "tool_use_id": "call", "is_error": True, "content": marker},
            ]}),
            dict(type="user", uuid="stop", rowSource="harness", interruptedMessageId="a", message={"content": [
                {"type": "text", "text": marker},
            ]}),
        ))
        self.assertEqual([row["id"] for row in rows], ["u", "call", "call", "stop"])
        self.assertEqual(rows[-1]["noticeKind"], "turn_interrupted")
        self.assertEqual(rows[-1]["turn"], "u")

    def test_codex_chunked_lines_and_tool_updates(self):
        parser = Parser("codex")

        def codex(kind, event, **payload):
            return {"type": kind, "payload": {"type": event, **payload}}

        start = lines(
            codex("event_msg", "task_started", turn_id="t"),
            codex("response_item", "message", role="user", content="hidden raw context"),
            codex("event_msg", "item_completed",
                  item={"type": "UserMessage", "id": "u", "content": [{"type": "text", "text": "안녕"}]}),
        )
        split = start.index("안".encode()) + 1
        self.assertEqual(parser.feed(start[:split]), [])
        user, = parser.feed(start[split:])
        self.assertEqual((user["id"], user["text"], user["turn"]), ("u", "안녕", "t"))

        rows = parser.feed(lines(
            codex("response_item", "function_call", call_id="a", name="read", arguments="x" * 400),
            codex("response_item", "custom_tool_call", call_id="b", name="exec_command",
                  input='{"sandbox_permissions":"require_escalated"}'),
            codex("response_item", "function_call_output", call_id="a", output="y" * 400),
            codex("response_item", "custom_tool_call_output", call_id="b", output="aborted by user"),
            codex("event_msg", "item_completed",
                  item={"type": "AgentMessage", "id": "done", "content": [{"type": "Text", "text": "Done"}]}),
            codex("response_item", "message", role="assistant", id="done",
                  content=[{"type": "output_text", "text": "Done"}]),
        ))
        self.assertEqual([(row["id"], row["tool"]["status"] if row["tool"] else row["text"]) for row in rows],
                         [("a", "running"), ("b", "running"), ("a", "completed"), ("b", "denied"),
                          ("done", "Done")])
        self.assertTrue(all(row["partial"] is False for row in rows))
        self.assertEqual(len(rows[2]["tool"]["output"]), 240)
        self.assertEqual(rows[2]["tool"]["inputDetail"], "x" * 400)
        self.assertEqual(rows[2]["tool"]["outputDetail"], "y" * 400)

    def test_codex_typed_and_raw_tools_filter_nontext_payloads(self):
        def codex(kind, event, **payload):
            return {'type': kind, 'payload': {'type': event, **payload}}

        image = dict(type='image', data='hidden bytes', mimeType='image/png')
        thought = dict(type='thinking', thinking='hidden thoughts')
        args = {'type': 'file', 'thinking': True, 'reasoning': '_meta', 'systemPrompt': 'a tool argument'}
        literal = ' [ { "type": "image", "thinking": true, "_meta": {} } ]\n'
        rows = Parser('codex').feed(lines(
            codex('response_item', 'function_call', call_id='a', name='echo', arguments='hi\n\tthere'),
            codex('response_item', 'function_call_output', call_id='a', output=[image, thought]),
            codex('event_msg', 'item_completed', item={
                'type': 'McpToolCall', 'id': 'b', 'tool': 'list', 'server': 'sample',
                'arguments': args, 'result': {'content': [image, thought, dict(type='text', text='x\n  y')]},
            }),
            codex('response_item', 'function_call', call_id='c', name='echo', arguments=literal),
            codex('response_item', 'function_call_output', call_id='c', output=literal),
        ))
        self.assertEqual(rows[1]['tool']['inputDetail'], 'hi\n\tthere')
        self.assertNotIn('outputDetail', rows[1]['tool'])
        self.assertEqual(rows[2]['tool']['outputDetail'], 'x\n  y')
        self.assertEqual(json.loads(rows[2]['tool']['inputDetail']), args)
        self.assertEqual(rows[4]['tool']['inputDetail'], literal)
        self.assertEqual(rows[4]['tool']['outputDetail'], literal)
        self.assertNotIn('hidden', repr(rows))

    def test_codex_late_tool_events_do_not_replace_a_message_with_the_same_id(self):
        def codex(kind, event, **payload):
            return {"type": kind, "payload": {"type": event, **payload}}

        end_events = (
            codex("response_item", "function_call_output", call_id="shared", output="late result"),
            codex("event_msg", "turn_aborted", turn_id="t"),
        )
        for end in end_events:
            with self.subTest(event=end["payload"]["type"]):
                parser = Parser("codex")
                parser.feed(lines(
                    codex("event_msg", "task_started", turn_id="t"),
                    codex("response_item", "function_call", call_id="shared", name="read"),
                    codex("event_msg", "item_completed", item={
                        "type": "AgentMessage", "id": "shared",
                        "content": [{"type": "Text", "text": "Still visible"}],
                    }),
                ))
                changes = parser.feed(lines(end))
                self.assertEqual([row["noticeKind"] for row in changes],
                                 ["turn_interrupted"] if end["payload"]["type"] == "turn_aborted" else [])
                self.assertEqual(parser.items["shared"]["text"], "Still visible")

    def test_pi_removes_binary_content_not_literal_json_or_argument_keys(self):
        args = {'type': 'document', 'thinking': 'topic', '_meta': {'reasoning': True}}
        text = '  {"type": "document", "thinking": true}\n data:image/png;base64,AAEC/w==\n'
        start, end = Parser('pi').feed(lines(
            dict(type='message', id='a', message=dict(role='assistant', content=[
                dict(type='toolCall', id='read', name='read', arguments=args),
            ])),
            dict(type='message', id='r', parentId='a', message=dict(role='toolResult', toolCallId='read', content=[
                dict(type='image', data='binary bytes', mimeType='image/png'),
                dict(type='text', text=text),
            ])),
        ))
        self.assertEqual(json.loads(start['tool']['inputDetail']), args)
        self.assertEqual(end['tool']['outputDetail'], text.replace('data:image/png;base64,AAEC/w==', '[attachment omitted]'))
        self.assertNotIn('binary bytes', repr(end))

    def test_pi_tool_replacement_and_branch_reset(self):
        parser = Parser("pi")

        def pi(ident, parent, role, content, **fields):
            return dict(type="message", id=ident, parentId=parent,
                        message=dict(role=role, content=content, **fields))

        rows = parser.feed(lines(
            dict(type="session", version=3),
            pi("u", None, "user", "hello"),
            pi("internal", "u", "system", "hidden"),
            pi("a", "internal", "assistant", [
                {"type": "thinking", "thinking": "hidden"},
                {"type": "toolCall", "id": "call", "name": "read", "arguments": {}},
            ]),
            pi("r", "a", "toolResult", "Blocked by user", isError=True, toolCallId="call"),
        ))
        self.assertEqual([row["id"] for row in rows], ["u", "a:tool:1", "a:tool:1"])
        self.assertEqual([row["tool"]["status"] for row in rows[1:]], ["running", "denied"])
        self.assertEqual(rows[2]['tool']['inputDetail'], '{}')
        self.assertEqual(rows[2]['tool']['outputDetail'], 'Blocked by user')
        self.assertFalse(parser.reset)
        updated = parser.feed(lines(pi("b", "u", "assistant", [{"type": "text", "text": "new branch"}])))
        self.assertTrue(parser.reset)
        self.assertEqual([row["id"] for row in updated], ["u", "b"])
        self.assertEqual(list(parser.items), ["u", "b"])

    def test_invalid_json_and_unfinished_line(self):
        parser = Parser("claude")
        self.assertEqual(parser.feed(b'bad json\n{"type":"user","uuid":"u",'), [])
        self.assertEqual(parser.feed(b'"message":{"content":"hi"}}'), [])
        user, = parser.feed(b"\n")
        self.assertEqual(user["text"], "hi")


if __name__ == "__main__":
    unittest.main()
