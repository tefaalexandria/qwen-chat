import io

p = 'app/src/main/java/com/tefaalexandria/qwenchat/MainActivity.kt'
m = io.open(p, encoding='utf-8').read()

# menu entry
old = '''        popup.menu.add(0, 4, 3, "آخر خطأ")'''
new = '''        popup.menu.add(0, 5, 3, "تعليمات دائمة")
        popup.menu.add(0, 4, 4, "آخر خطأ")'''
assert old in m
m = m.replace(old, new, 1)

old = '''                4 -> showLastError()'''
new = '''                4 -> showLastError()
                5 -> showInstructionsDialog()'''
assert old in m
m = m.replace(old, new, 1)

anchor = '    private fun confirmNewChat() {'
dialog = '''    /** Standing instructions sent in front of every message. Not a secret, plain prefs. */
    private fun showInstructionsDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22f), dp(8f), dp(22f), 0)

        val field = EditText(this)
        field.setText(store.instructions())
        field.hint = "مثال: خلّي الردود قصيرة ومباشرة، وبالعامية المصرية."
        field.setTextColor(palette.textPrimary)
        field.setHintTextColor(palette.textSecondary)
        field.textSize = 15f
        field.minLines = 4
        field.maxLines = 8
        field.gravity = Gravity.TOP or Gravity.START
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        field.setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
        field.background = rounded(palette.inputBg, 12f, palette.divider)
        box.addView(
            field,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val note = TextView(this)
        note.text = "الكلام ده بيتبعت مع كل رسالة — استخدمه لتحديد طول الرد أو أسلوبه."
        note.setTextColor(palette.textSecondary)
        note.textSize = 12f
        note.setPadding(dp(4f), dp(8f), dp(4f), 0)
        box.addView(note)

        AlertDialog.Builder(
            this,
            if (dark) android.R.style.Theme_Material_Dialog_Alert
            else android.R.style.Theme_Material_Light_Dialog_Alert
        )
            .setTitle("تعليمات دائمة")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                store.setInstructions(field.text.toString())
                toast("التعليمات اتحفظت")
            }
            .setNeutralButton("مسح") { _, _ ->
                store.setInstructions("")
                toast("التعليمات اتمسحت")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

''' + anchor
assert anchor in m
m = m.replace(anchor, dialog, 1)
io.open(p, 'w', encoding='utf-8').write(m)
print('instructions dialog added')
