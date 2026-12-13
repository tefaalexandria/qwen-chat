import io
p = 'app/src/main/java/com/tefaalexandria/qwenchat/ChatService.kt'
s = io.open(p, encoding='utf-8').read()

old_hf = '''                        val reply = HfClient.chat(
                            token,
                            HfClient.DEFAULT_MODEL,
                            HfClient.buildMessages(store.messages(), text)
                        ) { partial -> broadcast(partial) }
                        store.append("assistant", reply, "done")'''
new_hf = '''                        val answer = HfClient.chat(
                            token,
                            HfClient.DEFAULT_MODEL,
                            HfClient.buildMessages(store.messages(), text)
                        ) { partial -> broadcast(partial) }
                        store.append(
                            "assistant",
                            answer.text,
                            if (answer.truncated) "partial" else "done"
                        )'''
assert old_hf in s, 'hf block'
s = s.replace(old_hf, new_hf, 1)

old_space = '''                // an unfinished answer is kept and marked so the person can ask to continue
                store.append("assistant", cleaned, if (answer.complete) "done" else "partial")'''
new_space = '''                // an unfinished answer, or one the server cut at its token cap, is kept and
                // marked so the person can ask the model to continue
                val finished = answer.complete && !answer.truncated
                store.append("assistant", cleaned, if (finished) "done" else "partial")'''
assert old_space in s, 'space block'
s = s.replace(old_space, new_space, 1)
io.open(p, 'w', encoding='utf-8').write(s)

p2 = 'app/src/main/java/com/tefaalexandria/qwenchat/MainActivity.kt'
m = io.open(p2, encoding='utf-8').read()
old_hint = 'val hint = if (partial) "\\n\\nالرد وقف هنا — اضغط عشان يكمّل"'
new_hint = 'val hint = if (partial) "\\n\\nالرد ممكن يكون ناقص — اضغط عشان يكمّل"'
assert old_hint in m, 'hint'
m = m.replace(old_hint, new_hint, 1)
io.open(p2, 'w', encoding='utf-8').write(m)
print('all three edits applied')
