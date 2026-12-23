// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** A single-line text box that tells the keyboard not to learn what is typed (when private keyboard is on). */
@Composable
fun PrivateField(
    value: String,
    onValue: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    private: Boolean = true,
    textSizeSp: Float = 16f,
    bold: Boolean = false,
    singleLine: Boolean = true,
    autoFocus: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    val c = LocalEN.current
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            EditText(ctx).apply {
                background = null
                setPadding(0, 0, 0, 0)
                setText(value)
                setSelection(value.length)
                setHint(hint)
                isSingleLine = singleLine
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                imeOptions = EditorInfo.IME_ACTION_DONE or (if (private) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
                if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                    override fun afterTextChanged(s: Editable) { if (tag != "set") onValue(s.toString()) }
                })
                setOnEditorActionListener { _, _, _ -> onDone?.invoke(); onDone != null }
                if (autoFocus) post { requestFocus(); showKeyboard(this) }
            }
        },
        update = { et ->
            et.setTextColor(c.text.toArgb()); et.setHintTextColor(c.faint.toArgb())
            et.highlightColor = c.accent.copy(alpha = 0.3f).toArgb()
            if (et.text.toString() != value) { et.tag = "set"; et.setText(value); et.setSelection(value.length); et.tag = null }
            et.imeOptions = EditorInfo.IME_ACTION_DONE or (if (private) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0)
        },
    )
}

fun showKeyboard(v: android.view.View) {
    val imm = v.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
    imm.showSoftInput(v, 0)
}

/** Password or PIN box. Keyboards never learn from password fields. */
@Composable
fun SecretField(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    pin: Boolean,
    modifier: Modifier = Modifier,
    onDone: (() -> Unit)? = null,
    isError: Boolean = false,
) {
    var show by remember { mutableStateOf(false) }
    val c = LocalEN.current
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onValue(if (pin) v.filter { it.isDigit() }.take(16) else v.take(128)) },
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password,
            imeAction = ImeAction.Done, autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = {
            IconButton(onClick = { show = !show }) {
                Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Hide" else "Show")
            }
        },
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accent, unfocusedBorderColor = c.cardBorder,
            focusedContainerColor = c.card, unfocusedContainerColor = c.card,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) {
    val c = LocalEN.current
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (danger) c.dangerFill else c.accentFill, contentColor = if (danger) c.onDanger else c.onAccent,
            disabledContainerColor = c.faint.copy(alpha = 0.35f), disabledContentColor = c.muted),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalEN.current
    OutlinedButton(onClick = onClick, modifier = modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = c.text)
    }
}

/** Plain page with a back arrow, a title and scrolling content. */
@Composable
fun Page(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalEN.current
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = c.text) }
            else Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, color = c.text, modifier = Modifier.weight(1f).padding(start = 4.dp))
            actions()
        }
        val m = Modifier.fillMaxWidth().weight(1f).let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
        Column(m.padding(horizontal = 18.dp), content = content)
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = LocalEN.current.muted,
        letterSpacing = 1.sp, modifier = Modifier.padding(start = 6.dp, top = 22.dp, bottom = 8.dp))
}

/** Rounded group of rows, as in phone settings screens. */
@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) {
    val c = LocalEN.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(22.dp)), content = content)
}

@Composable
fun Row1(title: String, sub: String? = null, icon: ImageVector? = null, danger: Boolean = false, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val c = LocalEN.current
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(if (danger) c.danger.copy(alpha = 0.12f) else c.accentSoft), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (danger) c.danger else c.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) c.danger else c.text)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(top = 2.dp))
        }
        trailing?.invoke()
    }
}

@Composable
fun SwitchRow(title: String, sub: String?, checked: Boolean, icon: ImageVector? = null, onChange: (Boolean) -> Unit) {
    val c = LocalEN.current
    Row1(title, sub, icon, trailing = {
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = c.accent, checkedThumbColor = Color.White))
    }, onClick = { onChange(!checked) })
}

@Composable
fun Divider1() {
    Box(Modifier.fillMaxWidth().padding(start = 18.dp).height(1.dp).background(LocalEN.current.cardBorder))
}

@Composable
fun Note1(text: String, warn: Boolean = false) {
    val c = LocalEN.current
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (warn) c.danger else c.muted, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
}

@Composable
fun Dialog1(title: String, onDismiss: () -> Unit, confirm: String? = null, onConfirm: (() -> Unit)? = null, danger: Boolean = false,
            confirmEnabled: Boolean = true, dismissText: String = "Cancel", content: @Composable ColumnScope.() -> Unit) {
    val c = LocalEN.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        shape = RoundedCornerShape(26.dp),
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = c.text) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content) },
        confirmButton = {
            if (confirm != null) TextButton(onClick = { onConfirm?.invoke() }, enabled = confirmEnabled) {
                Text(confirm, color = if (danger) c.danger else c.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissText, color = c.muted) } },
    )
}

// ---- Dates ----
private val timeFmt = SimpleDateFormat("HH:mm", Locale.UK)
private val dayMonth = SimpleDateFormat("d MMM", Locale.UK)
private val dayMonthYear = SimpleDateFormat("d MMM yyyy", Locale.UK)
private val full = SimpleDateFormat("EEE d MMM yyyy, HH:mm", Locale.UK)

fun shortDate(t: Long, now: Long = System.currentTimeMillis()): String {
    val a = Calendar.getInstance().apply { timeInMillis = t }
    val b = Calendar.getInstance().apply { timeInMillis = now }
    return when {
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR) -> timeFmt.format(Date(t))
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) -> dayMonth.format(Date(t))
        else -> dayMonthYear.format(Date(t))
    }
}

fun fullDate(t: Long): String = full.format(Date(t))

/** Groups for the home timeline: Today, Yesterday, This week, This month, then each month, then each year. */
fun timelineGroup(t: Long, now: Long = System.currentTimeMillis()): String {
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    fun startOfDay(c: Calendar) = (c.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val today = startOfDay(cal).timeInMillis
    // Counted in calendar days, not lots of 24 hours: the days the clocks change are 23 and 25 hours long.
    val yesterday = startOfDay(cal).apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
    val week = startOfDay(cal).apply { while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
    val month = startOfDay(cal).apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
    val c = Calendar.getInstance().apply { timeInMillis = t }
    return when {
        t >= today -> "Today"
        t >= yesterday -> "Yesterday"
        t >= week -> "This week"
        t >= month -> "This month"
        c.get(Calendar.YEAR) == cal.get(Calendar.YEAR) -> SimpleDateFormat("MMMM", Locale.UK).format(Date(t))
        else -> c.get(Calendar.YEAR).toString()
    }
}

/** A set of colours to pick from. Wraps on narrow screens, and each one is named for screen readers. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Swatches(colours: List<Int>, names: List<String>, selected: Int?, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val c = LocalEN.current
    androidx.compose.foundation.layout.FlowRow(modifier) {
        colours.forEachIndexed { i, col ->
            val fill = if (col == 0) c.card else Color(col).compositeOver(c.card)
            val on = col == selected
            Box(Modifier.size(44.dp).clip(CircleShape)
                .selectable(on, role = Role.RadioButton) { onPick(col) }
                .semantics { contentDescription = names.getOrElse(i) { "Colour ${i + 1}" } }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(fill).border(if (on) 3.dp else 1.dp, if (on) c.text else c.cardBorder, CircleShape), contentAlignment = Alignment.Center) {
                    if (on) Icon(Icons.Rounded.Check, null, tint = readableOn(fill), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Asks for the password or fingerprint once, then opens every lock in [locks] and carries on. */
@Composable
fun UnlockFirst(locks: Collection<String>, onCancel: () -> Unit, then: () -> Unit) {
    val model = LocalModel.current
    AuthGate(onOk = { locks.forEach(model::markOpened); then() }, onCancel = onCancel)
}
