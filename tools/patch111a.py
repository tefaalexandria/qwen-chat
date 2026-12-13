import io

# ---------- ChatStore: persistent instructions ----------
p = 'app/src/main/java/com/tefaalexandria/qwenchat/ChatStore.kt'
s = io.open(p, encoding='utf-8').read()
old = '''    /** "system", "dark" or "light". */
    fun theme(): String = kv.get(KEY_THEME) ?: "system"'''
new = '''    /** Standing instructions the person wants in front of every message. */
    fun instructions(): String = kv.get(KEY_INSTRUCTIONS) ?: ""

    fun setInstructions(value: String) {
        if (value.isBlank()) kv.remove(KEY_INSTRUCTIONS) else kv.put(KEY_INSTRUCTIONS, value)
    }

    /** "system", "dark" or "light". */
    fun theme(): String = kv.get(KEY_THEME) ?: "system"'''
assert old in s
s = s.replace(old, new, 1)
s = s.replace('        private const val KEY_THEME = "theme"',
              '        private const val KEY_THEME = "theme"\n        private const val KEY_INSTRUCTIONS = "instructions"')
io.open(p, 'w', encoding='utf-8').write(s)

# ---------- ChatService: put them in front of both transports ----------
p = 'app/src/main/java/com/tefaalexandria/qwenchat/ChatService.kt'
s = io.open(p, encoding='utf-8').read()

old = '''    fun buildPrompt(history: List<Message>, newText: String, budget: Int = 5000): String {'''
new = '''    fun buildPrompt(
        history: List<Message>,
        newText: String,
        budget: Int = 5000,
        instructions: String = ""
    ): String {'''
assert old in s
s = s.replace(old, new, 1)

old = '''        if (turns.isEmpty()) return newText'''
new = '''        if (turns.isEmpty()) return withInstructions(instructions, newText)'''
assert old in s
s = s.replace(old, new, 1)

old = '''        val sb = StringBuilder()
        sb.append("[سياق المحادثة السابقة]\\n")'''
new = '''        val sb = StringBuilder()
        if (instructions.isNotBlank()) {
            sb.append("[تعليمات دائمة]\\n").append(instructions.trim()).append("\\n\\n")
        }
        sb.append("[سياق المحادثة السابقة]\\n")'''
assert old in s
s = s.replace(old, new, 1)

old = '''    private fun finishUp() {'''
new = '''    /** Standing instructions in front of a plain message. */
    private fun withInstructions(instructions: String, text: String): String =
        if (instructions.isBlank()) text
        else "[تعليمات دائمة]\\n" + instructions.trim() + "\\n\\n" + text

    private fun finishUp() {'''
assert old in s
s = s.replace(old, new, 1)

# pass them on the Hugging Face path as a system message
old = '''                        val answer = HfClient.chat(
                            token,
                            HfClient.DEFAULT_MODEL,
                            HfClient.buildMessages(store.messages(), text)
                        ) { partial -> broadcast(partial) }'''
new = '''                        val answer = HfClient.chat(
                            token,
                            HfClient.DEFAULT_MODEL,
                            HfClient.buildMessages(
                                store.messages(),
                                text,
                                instructions = store.instructions()
                            )
                        ) { partial -> broadcast(partial) }'''
assert old in s
s = s.replace(old, new, 1)

# and on the Space path
old = '''                    id = QwenClient.start(buildPrompt(store.messages(), text))'''
new = '''                    id = QwenClient.start(
                        buildPrompt(
                            store.messages(),
                            text,
                            instructions = store.instructions()
                        )
                    )'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8').write(s)

# ---------- HfClient: instructions become a system turn ----------
p = 'app/src/main/java/com/tefaalexandria/qwenchat/HfClient.kt'
s = io.open(p, encoding='utf-8').read()
old = '''    fun buildMessages(history: List<Message>, newText: String, budget: Int = 12000): List<Turn> {'''
new = '''    fun buildMessages(
        history: List<Message>,
        newText: String,
        budget: Int = 12000,
        instructions: String = ""
    ): List<Turn> {'''
assert old in s
s = s.replace(old, new, 1)
old = '''        kept.add(Turn("user", newText.trim()))
        return kept'''
new = '''        kept.add(Turn("user", newText.trim()))
        if (instructions.isNotBlank()) kept.add(0, Turn("system", instructions.trim()))
        return kept'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8').write(s)
print('instructions wired into store, service and router path')
