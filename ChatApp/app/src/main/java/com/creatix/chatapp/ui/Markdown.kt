package com.creatix.chatapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** تنسيق عدد الأعضاء بالجمع العربي الصح */
fun memberCountLabel(n: Int): String = memberCountLabel(n.toLong())

fun memberCountLabel(n: Long): String = when {
    n <= 0L -> I18n.s(R.string.no_members)
    n == 1L -> I18n.s(R.string.member_one)
    n == 2L -> I18n.s(R.string.members_two)
    n in 3L..10L -> I18n.s(R.string.members, n)
    else -> I18n.s(R.string.members_2, n)
}

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Para(val text: String) : MdBlock()
    data class Item(val marker: String, val text: String, val indent: Int) : MdBlock()
    data class Code(val text: String, val lang: String = "") : MdBlock()
    data class Quote(val text: String) : MdBlock()
    data class Table(val rows: List<List<String>>) : MdBlock()
    object Rule : MdBlock()
}

private fun splitRow(line: String): List<String> =
    line.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }

private fun isTableSep(line: String): Boolean {
    val t = line.trim()
    return t.contains("-") && t.contains("|") && t.all { it == '|' || it == '-' || it == ':' || it == ' ' }
}

/** بيصلّح أخطاء الشكل الشائعة في كلام الـ AI: مسافات جوه علامات ** و * * وغيره */
private fun normalize(src: String): String {
    var t = src.replace("\r", "")
    t = t.replace(Regex("\\*\\s\\*"), "**")            // "* *" -> "**"
    t = t.replace(Regex("\\*\\*[ \\t]*([^*\\n]+?)[ \\t]*\\*\\*"), "**$1**") // "** x **" -> "**x**"
    return t
}

/** بيحوّل سطور الجدول لصفوف، ولو الصفوف اتلزقت في سطر واحد (فاصلها | |) بيفصلها حسب عدد أعمدة العنوان */
private fun buildRows(lines: List<String>): List<List<String>> {
    val cols = splitRow(lines.first()).size
    val rows = mutableListOf<List<String>>()
    for ((idx, l) in lines.withIndex()) {
        val cells = splitRow(l)
        if (idx > 0 && cols > 1 && cells.size > cols) {
            // قسّم عند الخلايا الفاضية اللي بتفصل بين الصفوف الملزوقة
            val chunks = mutableListOf<MutableList<String>>(mutableListOf())
            cells.forEach { c -> if (c.isEmpty()) chunks.add(mutableListOf()) else chunks.last().add(c) }
            val good = chunks.filter { it.isNotEmpty() }
            if (good.all { it.size == cols }) { rows += good; continue }
        }
        rows += cells.filter { true }
    }
    return rows
}

private fun parseBlocks(src0: String): List<MdBlock> {
    val src = normalize(src0)
    val lines = src.split("\n")
    val out = mutableListOf<MdBlock>()
    var i = 0
    val para = StringBuilder()
    fun flush() { if (para.isNotEmpty()) { out += MdBlock.Para(para.toString().trim()); para.clear() } }
    while (i < lines.size) {
        val line = lines[i]
        val t = line.trim()
        when {
            t.startsWith("```") -> {
                flush()
                val info = t.removePrefix("```").trim().take(20)
                val sb = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) { sb.appendLine(lines[i]); i++ }
                out += MdBlock.Code(sb.toString().trimEnd(), info)
            }
            t.isEmpty() -> flush()
            Regex("^#{1,6}\\s+.*").matches(t) -> {
                flush()
                val lvl = t.takeWhile { it == '#' }.length
                out += MdBlock.Heading(lvl, t.drop(lvl).trim())
            }
            Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(t) -> { flush(); out += MdBlock.Rule }
            t.startsWith("|") -> {
                flush()
                val raw = mutableListOf<String>()
                while (i < lines.size) {
                    val tl = lines[i].trim()
                    if (tl.startsWith("|")) { if (!isTableSep(tl)) raw += tl; i++ }
                    else if (tl.isEmpty() && i + 1 < lines.size && lines[i + 1].trim().startsWith("|")) i++
                    else break
                }
                i--
                out += MdBlock.Table(buildRows(raw))
            }
            Regex("^[-*+•]\\s+.*").matches(t) -> {
                flush()
                val indent = (line.length - line.trimStart().length) / 2
                out += MdBlock.Item("•", t.drop(1).trim(), indent)
            }
            Regex("^\\d+[.)]\\s+.*").matches(t) -> {
                flush()
                val indent = (line.length - line.trimStart().length) / 2
                val num = t.takeWhile { it.isDigit() }
                out += MdBlock.Item("$num.", t.substringAfter(' ').trim(), indent)
            }
            t.startsWith(">") -> { flush(); out += MdBlock.Quote(t.removePrefix(">").trim()) }
            else -> { if (para.isNotEmpty()) para.append('\n'); para.append(t) }
        }
        i++
    }
    flush()
    return out
}

private fun inline(src: String, codeBg: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    val s = src
    fun closing(token: String, from: Int): Int = s.indexOf(token, from)
    while (i < s.length) {
        when {
            s.startsWith("**", i) || s.startsWith("__", i) -> {
                val tok = s.substring(i, i + 2)
                val e = closing(tok, i + 2)
                val nl = s.indexOf('\n', i + 2).let { if (it < 0) s.length else it }
                if (e > i + 2 && e < nl) { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inline(s.substring(i + 2, e), codeBg)) }; i = e + 2 }
                else { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inline(s.substring(i + 2, nl), codeBg)) }; i = nl }  // bold غير مقفول: لحد آخر السطر
            }
            s.startsWith("~~", i) -> {
                val e = closing("~~", i + 2)
                if (e > i + 2) { withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(s.substring(i + 2, e)) }; i = e + 2 }
                else { append(s[i]); i++ }
            }
            s[i] == '`' -> {
                val e = closing("`", i + 1)
                if (e > i + 1) { withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(s.substring(i + 1, e)) }; i = e + 1 }
                else { append(s[i]); i++ }
            }
            s[i] == '*' && i + 1 < s.length && s[i + 1] != ' ' -> {
                val e = closing("*", i + 1)
                if (e > i + 1) { withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.substring(i + 1, e)) }; i = e + 1 }
                else { append(s[i]); i++ }
            }
            s[i] == '[' -> {
                val m = Regex("^\\[([^\\]]+)\\]\\(([^)]+)\\)").find(s.substring(i))
                if (m != null) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(m.groupValues[1]) }
                    i += m.value.length
                } else { append(s[i]); i++ }
            }
            else -> { append(s[i]); i++ }
        }
    }
}

/** بيعرض نص Markdown (عناوين، خط عريض، قوايم، جداول، كود) بدل النجوم والرموز الخام */
@Composable
fun MarkdownText(text: String, color: Color, modifier: Modifier = Modifier) {
    val blocks = androidx.compose.runtime.remember(text) { parseBlocks(text) }
    val codeBg = color.copy(alpha = 0.12f)
    val body = MaterialTheme.typography.bodyMedium
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { b ->
            when (b) {
                is MdBlock.Heading -> Text(
                    inline(b.text, codeBg), color = color, fontWeight = FontWeight.Bold,
                    fontSize = when (b.level) { 1 -> 20.sp; 2 -> 18.sp; 3 -> 16.sp; else -> 15.sp }
                )
                is MdBlock.Para -> Text(inline(b.text, codeBg), color = color, style = body)
                is MdBlock.Item -> Row(Modifier.padding(start = (b.indent * 12).dp)) {
                    Text(b.marker, color = color, style = body)
                    Spacer(Modifier.width(6.dp))
                    Text(inline(b.text, codeBg), color = color, style = body, modifier = Modifier.weight(1f, fill = false))
                }
                is MdBlock.Code -> CodeBlock(code = b.text, lang = b.lang)
                is MdBlock.Quote -> Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(color.copy(alpha = 0.5f)))
                    Spacer(Modifier.width(8.dp))
                    Text(inline(b.text, codeBg), color = color.copy(alpha = 0.85f), style = body, fontStyle = FontStyle.Italic)
                }
                is MdBlock.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(color.copy(alpha = 0.3f)))
                is MdBlock.Table -> {
                    val cols = b.rows.maxOf { it.size }
                    val line = color.copy(alpha = 0.35f)
                    Column(Modifier.fillMaxWidth().border(1.dp, line, RoundedCornerShape(6.dp))) {
                        b.rows.forEachIndexed { r, row ->
                            Row(
                                Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                                    .then(if (r == 0) Modifier.background(codeBg) else Modifier)
                            ) {
                                for (c in 0 until cols) {
                                    Text(
                                        inline(row.getOrElse(c) { "" }, codeBg), color = color, fontSize = 12.sp,
                                        fontWeight = if (r == 0) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                            .border(0.5.dp, line).padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- تنسيق الرسائل زي الواتس: *غامق* _مائل_ ~مشطوب~ ++تحته خط++ ----------

private val chatMarkers = listOf(
    "++" to SpanStyle(textDecoration = TextDecoration.Underline),
    "*" to SpanStyle(fontWeight = FontWeight.Bold),
    "_" to SpanStyle(fontStyle = FontStyle.Italic),
    "~" to SpanStyle(textDecoration = TextDecoration.LineThrough)
)

/** بيحوّل نص الرسالة المكتوب بعلامات التنسيق لنص منسّق. لو العلامات مش مقفولة صح بيسيبها زي ما هي. */
fun formatChat(src: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < src.length) {
        var matched = false
        for ((tok, style) in chatMarkers) {
            if (!src.startsWith(tok, i)) continue
            val prevOk = i == 0 || !src[i - 1].isLetterOrDigit()
            val start = i + tok.length
            if (!prevOk || start >= src.length || src[start].isWhitespace()) continue
            val lineEnd = src.indexOf('\n', start).let { if (it < 0) src.length else it }
            var e = src.indexOf(tok, start)
            while (e in 0 until lineEnd && (src[e - 1].isWhitespace() || (e + tok.length < src.length && src[e + tok.length].isLetterOrDigit()))) {
                e = src.indexOf(tok, e + 1)
            }
            if (e < 0 || e >= lineEnd || e == start) continue
            withStyle(style) { append(formatChat(src.substring(start, e))) }
            i = e + tok.length
            matched = true
            break
        }
        if (!matched && src[i] == '@' && (i == 0 || !src[i - 1].isLetterOrDigit()) && i + 1 < src.length && src[i + 1].isLetterOrDigit()) {
            var e = i + 1
            while (e < src.length && (src[e].isLetterOrDigit() || src[e] == '_' || src[e] == '.')) e++
            withStyle(androidx.compose.ui.text.SpanStyle(color = com.creatix.chatapp.ui.theme.AccentGreen, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)) { append(src.substring(i, e)) }
            i = e
            matched = true
        }
        if (!matched) { append(src[i]); i++ }
    }
}

/** بيلف النص المحدد (أو بيحط علامتين والمؤشر بينهم) بعلامة التنسيق */
fun applyChatMarker(value: androidx.compose.ui.text.input.TextFieldValue, tok: String): androidx.compose.ui.text.input.TextFieldValue {
    val sel = value.selection
    val t = value.text
    val a = minOf(sel.start, sel.end)
    val b = maxOf(sel.start, sel.end)
    val newText = t.substring(0, a) + tok + t.substring(a, b) + tok + t.substring(b)
    val cursor = if (a == b) androidx.compose.ui.text.TextRange(a + tok.length)
        else androidx.compose.ui.text.TextRange(a, b + 2 * tok.length)
    return androidx.compose.ui.text.input.TextFieldValue(newText, cursor)
}

/** شريط أزرار التنسيق فوق خانة الكتابة */
@Composable
fun FormatToolbar(value: androidx.compose.ui.text.input.TextFieldValue, onChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit) {
    val items = listOf(
        "B" to "*", "I" to "_", "U" to "++", "S" to "~"
    )
    Row(Modifier.padding(start = 8.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (label, tok) ->
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onChange(applyChatMarker(value, tok)) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    fontWeight = if (label == "B") FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (label == "I") FontStyle.Italic else FontStyle.Normal,
                    textDecoration = when (label) { "U" -> TextDecoration.Underline; "S" -> TextDecoration.LineThrough; else -> null },
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
