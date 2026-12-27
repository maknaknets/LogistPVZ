package com.example.logistics.ui

import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.example.logistics.MainActivity

fun MainActivity.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

private fun rowParams(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }

fun <T : View> LinearLayout.add(view: T, top: Int = 8): T {
    addView(view, rowParams((top * resources.displayMetrics.density).toInt()))
    return view
}

fun LinearLayout.label(text: String, size: Float = 15f, bold: Boolean = false): TextView = add(TextView(context).apply {
    this.text = text
    textSize = size
    if (bold) setTypeface(typeface, Typeface.BOLD)
})

fun LinearLayout.header(text: String) = label(text, 18f, true)

fun LinearLayout.button(text: String, onClick: () -> Unit): Button = add(Button(context).apply {
    this.text = text
    isAllCaps = false
    setOnClickListener { onClick() }
})

/** Карточка списка; полупрозрачный фон читается и в светлой, и в тёмной теме. */
fun LinearLayout.card(title: String, subtitle: String, onClick: (() -> Unit)? = null): LinearLayout {
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val p = (14 * resources.displayMetrics.density).toInt()
        setPadding(p, p / 2, p, p)
        background = GradientDrawable().apply { cornerRadius = p.toFloat(); setColor(0x22808080) }
        if (onClick != null) setOnClickListener { onClick() }
    }
    box.label(title, 16f, true)
    if (subtitle.isNotBlank()) box.label(subtitle, 14f)
    return add(box)
}

class Field(val hint: String, val value: String = "", val number: Boolean = false, val secret: Boolean = false)

fun LinearLayout.input(f: Field): EditText = add(EditText(context).apply {
    hint = f.hint
    setText(f.value)
    inputType = when {
        f.secret -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        f.number -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        else -> InputType.TYPE_CLASS_TEXT
    }
})

fun String.num(): Double? = trim().replace(',', '.').toDoubleOrNull()

fun MainActivity.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

fun MainActivity.form(title: String, vararg fields: Field, onOk: (List<String>) -> Unit) {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), 0) }
    val inputs = fields.map { box.input(it) }
    AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply { addView(box) })
        .setPositiveButton("Сохранить") { _, _ -> onOk(inputs.map { it.text.toString().trim() }) }
        .setNegativeButton("Отмена", null).show()
}

fun <T> MainActivity.choose(title: String, items: List<T>, name: (T) -> String, onPick: (T) -> Unit) {
    if (items.isEmpty()) return toast("Список пуст")
    AlertDialog.Builder(this).setTitle(title)
        .setItems(items.map(name).toTypedArray()) { _, i -> onPick(items[i]) }.show()
}
