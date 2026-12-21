package com.creatix.chatapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * صندوق كود زي ChatGPT/Gemini: خلفية غامقة، اسم اللغة، زر نسخ،
 * وتلوين بسيط للكلمات المفتاحية والنصوص والتعليقات — من غير أي مكتبة خارجية
 * عشان حجم الـ APK يفضل صغير.
 */

private val BgColor = Color(0xFF0E1620)
private val HeaderColor = Color(0xFF16202B)
private val BaseColor = Color(0xFFE6EDF3)
private val MutedColor = Color(0xFF8FA3B5)
private val KeywordColor = Color(0xFFFF7B72)
private val StringColor = Color(0xFF9BE39B)
private val CommentColor = Color(0xFF7D8B99)
private val NumberColor = Color(0xFF79C0FF)
private val TagColor = Color(0xFF7EE0D0)

@Composable
fun CodeBlock(code: String, lang: String, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(BgColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(HeaderColor)
                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                languageLabel(lang),
                color = MutedColor,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.width(8.dp))
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(
                        if (copied) com.creatix.chatapp.R.drawable.ic_app_check else com.creatix.chatapp.R.drawable.ic_app_copy
                    ),
                    contentDescription = I18n.s(R.string.copy_code),
                    tint = if (copied) StringColor else MutedColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    if (copied) I18n.s(R.string.copied) else I18n.s(R.string.copy),
                    color = if (copied) StringColor else MutedColor,
                    fontSize = 11.sp
                )
            }
        }

        // الكود دايمًا من الشمال لليمين، وبيتزحلق أفقيًا لو السطر طويل
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                Text(
                    text = highlightCode(code, lang),
                    color = BaseColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }
}

/** اسم اللغة اللي بيتعرض فوق الصندوق */
fun languageLabel(lang: String): String = when (lang.trim().lowercase()) {
    "", "code", "text", "txt", "plain" -> I18n.s(R.string.code_2)
    "kt", "kotlin" -> "Kotlin"
    "java" -> "Java"
    "js", "javascript" -> "JavaScript"
    "ts", "typescript" -> "TypeScript"
    "py", "python" -> "Python"
    "dart" -> "Dart"
    "swift" -> "Swift"
    "c" -> "C"
    "cpp", "c++" -> "C++"
    "cs", "csharp" -> "C#"
    "go", "golang" -> "Go"
    "rs", "rust" -> "Rust"
    "php" -> "PHP"
    "rb", "ruby" -> "Ruby"
    "sql" -> "SQL"
    "json" -> "JSON"
    "xml" -> "XML"
    "html" -> "HTML"
    "css" -> "CSS"
    "sh", "bash", "shell", "zsh" -> "Shell"
    "yaml", "yml" -> "YAML"
    "gradle" -> "Gradle"
    "kotlin-script" -> "Kotlin"
    else -> lang.trim().take(14)
}

private val KotlinKeywords = setOf(
    "fun", "val", "var", "class", "object", "interface", "data", "sealed", "enum", "if", "else",
    "when", "for", "while", "do", "return", "break", "continue", "try", "catch", "finally",
    "throw", "import", "package", "private", "public", "internal", "protected", "override",
    "open", "abstract", "companion", "suspend", "inline", "lateinit", "by", "in", "is", "as",
    "null", "true", "false", "this", "super", "constructor", "init", "typealias", "where",
    "const", "operator", "infix", "out", "reified", "vararg", "object", "it", "field"
)

private val JavaKeywords = setOf(
    "public", "private", "protected", "class", "interface", "extends", "implements", "new",
    "static", "final", "void", "int", "long", "double", "float", "boolean", "char", "byte",
    "short", "if", "else", "for", "while", "do", "switch", "case", "default", "break",
    "continue", "return", "try", "catch", "finally", "throw", "throws", "import", "package",
    "this", "super", "null", "true", "false", "abstract", "synchronized", "volatile", "enum"
)

private val JsKeywords = setOf(
    "function", "const", "let", "var", "class", "extends", "new", "return", "if", "else",
    "for", "while", "do", "switch", "case", "default", "break", "continue", "try", "catch",
    "finally", "throw", "async", "await", "import", "export", "from", "default", "this",
    "null", "undefined", "true", "false", "typeof", "instanceof", "of", "in", "yield",
    "static", "get", "set", "interface", "type", "enum", "implements", "readonly", "as"
)

private val PythonKeywords = setOf(
    "def", "class", "return", "if", "elif", "else", "for", "while", "break", "continue",
    "import", "from", "as", "try", "except", "finally", "raise", "with", "lambda", "pass",
    "None", "True", "False", "and", "or", "not", "in", "is", "global", "nonlocal", "assert",
    "yield", "async", "await", "self", "print"
)

private val SqlKeywords = setOf(
    "select", "from", "where", "insert", "into", "values", "update", "set", "delete", "create",
    "table", "alter", "drop", "join", "left", "right", "inner", "outer", "on", "group", "by",
    "order", "having", "limit", "offset", "and", "or", "not", "null", "as", "distinct", "count",
    "sum", "avg", "min", "max", "case", "when", "then", "else", "end", "primary", "key", "index"
)

private val ShellKeywords = setOf(
    "if", "then", "else", "elif", "fi", "for", "while", "do", "done", "case", "esac",
    "function", "return", "export", "local", "echo", "cd", "sudo", "npm", "npx", "git",
    "curl", "wget", "gradle", "bash", "sh", "source"
)

private fun keywordsFor(lang: String): Set<String> = when (lang.trim().lowercase()) {
    "kt", "kotlin", "gradle", "kotlin-script" -> KotlinKeywords
    "java" -> JavaKeywords
    "js", "javascript", "ts", "typescript", "json" -> JsKeywords
    "py", "python" -> PythonKeywords
    "sql" -> SqlKeywords
    "sh", "bash", "shell", "zsh" -> ShellKeywords
    "dart" -> JsKeywords + KotlinKeywords
    else -> KotlinKeywords
}

private fun isMarkup(lang: String): Boolean =
    lang.trim().lowercase() in setOf("html", "xml", "svg", "xhtml")

/** تلوين بسيط: تعليقات، نصوص، أرقام، كلمات مفتاحية. مش محلل لغة كامل، بس بيبان حلو. */
fun highlightCode(code: String, lang: String): AnnotatedString = buildAnnotatedString {
    if (isMarkup(lang)) {
        val re = Regex("(<[^>]*>)|(\"[^\"]*\"|'[^']*')")
        var last = 0
        for (m in re.findAll(code)) {
            if (m.range.first > last) append(code.substring(last, m.range.first))
            val text = m.value
            when {
                text.startsWith("<") -> withStyle(SpanStyle(color = TagColor)) { append(text) }
                else -> withStyle(SpanStyle(color = StringColor)) { append(text) }
            }
            last = m.range.last + 1
        }
        if (last < code.length) append(code.substring(last))
        return@buildAnnotatedString
    }

    val keywords = keywordsFor(lang)
    val commentPattern = when (lang.trim().lowercase()) {
        "py", "python", "sh", "bash", "shell", "zsh", "yaml", "yml", "toml", "r", "rb", "ruby" -> "#[^\\n]*"
        "sql" -> "--[^\\n]*|#[^\\n]*"
        else -> "//[^\\n]*|/\\*[\\s\\S]*?\\*/"
    }
    val re = Regex(
        "($commentPattern)" +
            "|(\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`(?:\\\\.|[^`\\\\])*`)" +
            "|(\\b\\d+(?:\\.\\d+)?\\b)" +
            "|([A-Za-z_][A-Za-z0-9_]*)"
    )

    var last = 0
    for (m in re.findAll(code)) {
        if (m.range.first > last) append(code.substring(last, m.range.first))
        val groups = m.groups
        val token = m.value
        when {
            groups[1] != null -> withStyle(SpanStyle(color = CommentColor)) { append(token) }
            groups[2] != null -> withStyle(SpanStyle(color = StringColor)) { append(token) }
            groups[3] != null -> withStyle(SpanStyle(color = NumberColor)) { append(token) }
            else -> if (token in keywords) {
                withStyle(SpanStyle(color = KeywordColor, fontWeight = FontWeight.Medium)) { append(token) }
            } else {
                append(token)
            }
        }
        last = m.range.last + 1
    }
    if (last < code.length) append(code.substring(last))
}
