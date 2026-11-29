package com.creatix.chatapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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

/** تنسيق عدد الأعضاء بالجمع العربي الصح */
fun memberCountLabel(n: Int): String = memberCountLabel(n.toLong())

fun memberCountLabel(n: Long): String = when {
    n <= 0 -> "لا يوجد أعضاء"
    n == 1 -> "عضو واحد"
    n == 2 -> "عضوان"
    n in 3L..10L -> "$n أعضاء"
    else -> "$n عضو"
}

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Para(val text: String) : MdBlock()
    data class Item(val marker: String, val text: String, val indent: Int) : MdBlock()
    data class Code(val text: String) : MdBlock()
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

private fun parseBlocks(src: String): List<MdBlock> {
    val lines = src.replace("\r", "").split("\n")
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
                val sb = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) { sb.appendLine(lines[i]); i++ }
                out += MdBlock.Code(sb.toString().trimEnd())
            }
            t.isEmpty() -> flush()
            Regex("^#{1,6}\\s+.*").matches(t) -> {
                flush()
                val lvl = t.takeWhile { it == '#' }.length
                out += MdBlock.Heading(lvl, t.drop(lvl).trim())
            }
            Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(t) -> { flush(); out += MdBlock.Rule }
            t.startsWith("|") && i + 1 < lines.size && isTableSep(lines[i + 1]) -> {
                flush()
                val rows = mutableListOf(splitRow(t))
                i += 2
                while (i < lines.size && lines[i].trim().startsWith("|")) { rows += splitRow(lines[i]); i++ }
                i--
                out += MdBlock.Table(rows)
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
                if (e > i + 2) { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inline(s.substring(i + 2, e), codeBg)) }; i = e + 2 }
                else { append(s[i]); i++ }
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
    val blocks = parseBlocks(text)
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
                is MdBlock.Code -> Text(
                    b.text, color = color, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(codeBg).padding(8.dp)
                )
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
