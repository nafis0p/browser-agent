package app.browseragent.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// A small Markdown renderer for AI replies: headings, bold, italic, strikethrough, inline code,
// code blocks (with a Copy button), bullet and numbered lists, quotes, rules, tables, links and bare
// URLs. A tapped link goes to AiLinks, which asks where to open it (or uses the remembered choice).

private sealed class Md {
    class Para(val text: String) : Md()
    class Head(val level: Int, val text: String) : Md()
    class Item(val marker: String, val text: String, val indent: Int) : Md()
    class Code(val text: String, val lang: String) : Md()
    class Math(val text: String) : Md()
    class Quote(val text: String) : Md()

    /** align per column: 0 start, 1 center, 2 end */
    class Table(val header: List<String>, val rows: List<List<String>>, val align: List<Int>) : Md()

    object Rule : Md()
}

private fun splitRow(row: String): List<String> =
    row.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }

/** A row such as  | --- | :---: | ---: |  that separates a table header from its body. */
private fun isSeparatorRow(row: String): Boolean {
    if (!row.contains('|') || !row.contains('-')) return false
    val cells = splitRow(row)
    return cells.isNotEmpty() && cells.all { c ->
        c.isNotEmpty() && c.contains('-') && c.all { it == '-' || it == ':' || it == ' ' }
    }
}


// ---------------------------------------------------------------- LaTeX (a light, offline renderer)
// Not a full TeX engine: common formulas are turned into readable Unicode (Greek letters, operators,
// fractions, roots, superscripts and subscripts) so they render anywhere without network access.

private val LATEX_SYMBOLS = mapOf(
    "alpha" to "\u03b1", "beta" to "\u03b2", "gamma" to "\u03b3", "delta" to "\u03b4",
    "epsilon" to "\u03b5", "varepsilon" to "\u03b5", "zeta" to "\u03b6", "eta" to "\u03b7",
    "theta" to "\u03b8", "vartheta" to "\u03d1", "iota" to "\u03b9", "kappa" to "\u03ba",
    "lambda" to "\u03bb", "mu" to "\u03bc", "nu" to "\u03bd", "xi" to "\u03be",
    "omicron" to "\u03bf", "pi" to "\u03c0", "varpi" to "\u03d6", "rho" to "\u03c1",
    "sigma" to "\u03c3", "varsigma" to "\u03c2", "tau" to "\u03c4", "upsilon" to "\u03c5",
    "phi" to "\u03c6", "varphi" to "\u03c6", "chi" to "\u03c7", "psi" to "\u03c8", "omega" to "\u03c9",
    "Gamma" to "\u0393", "Delta" to "\u0394", "Theta" to "\u0398", "Lambda" to "\u039b",
    "Xi" to "\u039e", "Pi" to "\u03a0", "Sigma" to "\u03a3", "Upsilon" to "\u03a5",
    "Phi" to "\u03a6", "Psi" to "\u03a8", "Omega" to "\u03a9",
    "times" to "\u00d7", "cdot" to "\u00b7", "div" to "\u00f7", "pm" to "\u00b1", "mp" to "\u2213",
    "le" to "\u2264", "leq" to "\u2264", "ge" to "\u2265", "geq" to "\u2265",
    "ne" to "\u2260", "neq" to "\u2260", "approx" to "\u2248", "equiv" to "\u2261",
    "sim" to "\u223c", "simeq" to "\u2243", "propto" to "\u221d",
    "infty" to "\u221e", "sum" to "\u2211", "prod" to "\u220f", "int" to "\u222b",
    "iint" to "\u222c", "iiint" to "\u222d", "oint" to "\u222e",
    "partial" to "\u2202", "nabla" to "\u2207", "angle" to "\u2220", "degree" to "\u00b0", "circ" to "\u2218",
    "rightarrow" to "\u2192", "to" to "\u2192", "longrightarrow" to "\u27f6", "leftarrow" to "\u2190",
    "gets" to "\u2190", "leftrightarrow" to "\u2194", "Rightarrow" to "\u21d2", "Leftarrow" to "\u21d0",
    "Leftrightarrow" to "\u21d4", "mapsto" to "\u21a6",
    "forall" to "\u2200", "exists" to "\u2203", "nexists" to "\u2204", "in" to "\u2208",
    "notin" to "\u2209", "subset" to "\u2282", "subseteq" to "\u2286", "supset" to "\u2283",
    "supseteq" to "\u2287", "cup" to "\u222a", "cap" to "\u2229", "emptyset" to "\u2205",
    "varnothing" to "\u2205", "ldots" to "\u2026", "dots" to "\u2026", "cdots" to "\u22ef",
    "vdots" to "\u22ee", "ddots" to "\u22f1", "perp" to "\u22a5", "parallel" to "\u2225",
    "cong" to "\u2245", "star" to "\u22c6", "ast" to "\u2217", "hbar" to "\u210f", "ell" to "\u2113",
    "Re" to "\u211c", "Im" to "\u2111",
    "sin" to "sin", "cos" to "cos", "tan" to "tan", "cot" to "cot", "sec" to "sec", "csc" to "csc",
    "arcsin" to "arcsin", "arccos" to "arccos", "arctan" to "arctan",
    "sinh" to "sinh", "cosh" to "cosh", "tanh" to "tanh",
    "log" to "log", "ln" to "ln", "exp" to "exp", "lim" to "lim", "max" to "max", "min" to "min",
    "det" to "det", "gcd" to "gcd", "mod" to "mod", "quad" to "  ", "qquad" to "    ",
)

private val SUPERSCRIPT = mapOf(
    '0' to '\u2070', '1' to '\u00b9', '2' to '\u00b2', '3' to '\u00b3', '4' to '\u2074',
    '5' to '\u2075', '6' to '\u2076', '7' to '\u2077', '8' to '\u2078', '9' to '\u2079',
    '+' to '\u207a', '-' to '\u207b', '=' to '\u207c', '(' to '\u207d', ')' to '\u207e',
    'n' to '\u207f', 'i' to '\u2071', 'a' to '\u1d43', 'b' to '\u1d47', 'c' to '\u1d9c',
    'd' to '\u1d48', 'e' to '\u1d49', 'f' to '\u1da0', 'g' to '\u1d4d', 'h' to '\u02b0',
    'j' to '\u02b2', 'k' to '\u1d4f', 'l' to '\u02e1', 'm' to '\u1d50', 'o' to '\u1d52',
    'p' to '\u1d56', 'r' to '\u02b3', 's' to '\u02e2', 't' to '\u1d57', 'u' to '\u1d58',
    'v' to '\u1d5b', 'w' to '\u02b7', 'x' to '\u02e3', 'y' to '\u02b8', 'z' to '\u1dbb',
)

private val SUBSCRIPT = mapOf(
    '0' to '\u2080', '1' to '\u2081', '2' to '\u2082', '3' to '\u2083', '4' to '\u2084',
    '5' to '\u2085', '6' to '\u2086', '7' to '\u2087', '8' to '\u2088', '9' to '\u2089',
    '+' to '\u208a', '-' to '\u208b', '=' to '\u208c', '(' to '\u208d', ')' to '\u208e',
    'a' to '\u2090', 'e' to '\u2091', 'h' to '\u2095', 'i' to '\u1d62', 'j' to '\u2c7c',
    'k' to '\u2096', 'l' to '\u2097', 'm' to '\u2098', 'n' to '\u2099', 'o' to '\u2092',
    'p' to '\u209a', 'r' to '\u1d63', 's' to '\u209b', 't' to '\u209c', 'u' to '\u1d64',
    'v' to '\u1d65', 'x' to '\u2093',
)

private val BLACKBOARD = mapOf(
    'C' to "\u2102", 'H' to "\u210d", 'N' to "\u2115", 'P' to "\u2119", 'Q' to "\u211a",
    'R' to "\u211d", 'Z' to "\u2124",
)

/** Reads a {..} group (nested braces allowed) starting at start. */
private fun readLatexGroup(s: String, start: Int): Pair<String, Int>? {
    if (start >= s.length || s[start] != '{') return null
    var depth = 0
    for (i in start until s.length) {
        when (s[i]) {
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) return s.substring(start + 1, i) to (i + 1)
            }
        }
    }
    return null
}

/** Replaces every \name{a}{b}... with build(args). */
private fun replaceLatexCommand(s: String, name: String, count: Int, build: (List<String>) -> String): String {
    var out = s
    var guard = 0
    while (guard++ < 400) {
        val idx = out.indexOf(name)
        if (idx < 0) break
        var pos = idx + name.length
        val args = ArrayList<String>()
        var ok = true
        while (args.size < count) {
            while (pos < out.length && out[pos].isWhitespace()) pos++
            val group = readLatexGroup(out, pos)
            if (group == null) {
                ok = false
                break
            }
            args.add(group.first)
            pos = group.second
        }
        if (!ok) break
        val replacement = build(args)
        out = out.substring(0, idx) + replacement + out.substring(pos)
    }
    return out
}

private fun replaceLatexSqrt(s: String): String {
    var out = s
    var guard = 0
    while (guard++ < 400) {
        val idx = out.indexOf("\\sqrt")
        if (idx < 0) break
        var pos = idx + 5
        while (pos < out.length && out[pos].isWhitespace()) pos++
        var root: String? = null
        if (pos < out.length && out[pos] == '[') {
            val close = out.indexOf(']', pos + 1)
            if (close > pos) {
                root = out.substring(pos + 1, close)
                pos = close + 1
            }
        }
        while (pos < out.length && out[pos].isWhitespace()) pos++
        val group = readLatexGroup(out, pos) ?: break
        val shown = if (root == null) "\u221a(" + group.first + ")" else "(" + root + ")\u221a(" + group.first + ")"
        out = out.substring(0, idx) + shown + out.substring(group.second)
    }
    return out
}

private fun mapScript(text: String, map: Map<Char, Char>): String? {
    val out = StringBuilder()
    for (ch in text) {
        if (ch == ' ') {
            out.append(' ')
            continue
        }
        val mapped = map[ch] ?: return null
        out.append(mapped)
    }
    return out.toString()
}

private fun replaceLatexScripts(s: String): String {
    // One-character scripts first, so a later fallback like ^(...) is not touched again.
    var out = Regex("""\^([A-Za-z0-9+=()-])""").replace(s) { m ->
        mapScript(m.groupValues[1], SUPERSCRIPT) ?: ("^" + m.groupValues[1])
    }
    out = Regex("""_([A-Za-z0-9+=()-])""").replace(out) { m ->
        mapScript(m.groupValues[1], SUBSCRIPT) ?: ("_" + m.groupValues[1])
    }
    out = Regex("""\^\{([^{}]*)\}""").replace(out) { m ->
        mapScript(m.groupValues[1], SUPERSCRIPT) ?: ("^(" + m.groupValues[1] + ")")
    }
    out = Regex("""_\{([^{}]*)\}""").replace(out) { m ->
        mapScript(m.groupValues[1], SUBSCRIPT) ?: ("_(" + m.groupValues[1] + ")")
    }
    return out
}

/** Turns the usual LaTeX math into readable Unicode. Unknown commands lose their backslash. */
private fun latexToUnicode(input: String): String {
    var s = input.trim()
    s = s.replace("\\left", "").replace("\\right", "")
    s = s.replace("\\\\", "\n")
    s = replaceLatexCommand(s, "\\dfrac", 2) { "(" + it[0] + ")/(" + it[1] + ")" }
    s = replaceLatexCommand(s, "\\tfrac", 2) { "(" + it[0] + ")/(" + it[1] + ")" }
    s = replaceLatexCommand(s, "\\frac", 2) { "(" + it[0] + ")/(" + it[1] + ")" }
    s = replaceLatexSqrt(s)
    s = replaceLatexCommand(s, "\\mathbb", 1) { args ->
        val a = args[0]
        if (a.isNotEmpty() && a.all { it in BLACKBOARD }) a.map { BLACKBOARD[it] ?: it }.joinToString("") else a
    }
    s = replaceLatexCommand(s, "\\vec", 1) { it[0] + "\u20d7" }
    s = replaceLatexCommand(s, "\\overline", 1) { it[0] + "\u0305" }
    for (name in listOf("\\text", "\\mathrm", "\\mathbf", "\\mathit", "\\operatorname", "\\mathsf", "\\mathtt", "\\mathcal", "\\mathfrak")) {
        s = replaceLatexCommand(s, name, 1) { it[0] }
    }
    s = Regex("""\\([A-Za-z]+)""").replace(s) { m -> LATEX_SYMBOLS[m.groupValues[1]] ?: m.groupValues[1] }
    s = s.replace("\\,", " ").replace("\\;", " ").replace("\\:", " ").replace("\\!", "").replace("\\ ", " ")
    s = replaceLatexScripts(s)
    s = s.replace("&", " ").replace("{", "").replace("}", "")
    s = s.replace(Regex(" +"), " ").trim()
    return s
}

private fun looksLikeMath(src: String): Boolean {
    if (src.isBlank() || src.length > 400 || src.contains('\n')) return false
    if (src.first().isWhitespace() || src.last().isWhitespace()) return false
    if (src.any { it == '\\' || it == '^' || it == '_' || it == '=' || it == '<' || it == '>' }) return true
    if (!src.any { it.isLetter() }) return false
    return src.length <= 6 || src.any { it.isDigit() || it == '+' || it == '-' || it == '*' || it == '/' }
}

/** Length of a table cell without the Markdown marks, to size the columns. */
private fun plainLength(s: String): Int = s.count { it != '*' && it != '`' && it != '~' }

private fun parseBlocks(src: String): List<Md> {
    val out = ArrayList<Md>()
    val lines = src.replace("\r\n", "\n").split("\n")
    val para = StringBuilder()

    fun flush() {
        if (para.isNotEmpty()) {
            out.add(Md.Para(para.toString().trim()))
            para.setLength(0)
        }
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val t = line.trim()
        val hashes = t.takeWhile { it == '#' }.length
        val numbers = t.takeWhile { it.isDigit() }
        when {
            t.startsWith("$$") || t.startsWith("\\[") -> {
                flush()
                val open = if (t.startsWith("$$")) "$$" else "\\["
                val close = if (open == "$$") "$$" else "\\]"
                val body = StringBuilder()
                var rest = t.removePrefix(open)
                while (true) {
                    val closeAt = rest.indexOf(close)
                    if (closeAt >= 0) {
                        body.append(rest.substring(0, closeAt))
                        break
                    }
                    body.append(rest)
                    i++
                    if (i >= lines.size) break
                    body.append('\n')
                    rest = lines[i].trim()
                }
                out.add(Md.Math(body.toString().trim()))
            }
            t.startsWith("```") -> {
                flush()
                val lang = t.removePrefix("```").trim()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code.append(lines[i]).append('\n')
                    i++
                }
                out.add(Md.Code(code.toString().trimEnd(), lang))
            }
            t.isEmpty() -> flush()
            t.contains('|') && i + 1 < lines.size && isSeparatorRow(lines[i + 1]) -> {
                flush()
                val header = splitRow(t)
                val align = splitRow(lines[i + 1]).map { c ->
                    if (c.startsWith(":") && c.endsWith(":")) 1 else if (c.endsWith(":")) 2 else 0
                }
                i += 2
                val rows = ArrayList<List<String>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                    rows.add(splitRow(lines[i]))
                    i++
                }
                i-- // the loop below moves on to the first line after the table
                out.add(Md.Table(header, rows, align))
            }
            hashes in 1..6 && t.drop(hashes).startsWith(" ") -> {
                flush()
                out.add(Md.Head(hashes, t.drop(hashes).trim()))
            }
            t == "---" || t == "***" || t == "___" -> {
                flush()
                out.add(Md.Rule)
            }
            t.startsWith("> ") -> {
                flush()
                out.add(Md.Quote(t.drop(2)))
            }
            t.startsWith("- ") || t.startsWith("* ") || t.startsWith("\u2022 ") -> {
                flush()
                val indent = (line.length - line.trimStart().length) / 2
                out.add(Md.Item("\u2022", t.drop(2), indent.coerceAtMost(3)))
            }
            numbers.isNotEmpty() && numbers.length <= 3 && t.drop(numbers.length).startsWith(". ") -> {
                flush()
                val indent = (line.length - line.trimStart().length) / 2
                out.add(Md.Item(numbers + ".", t.drop(numbers.length + 2), indent.coerceAtMost(3)))
            }
            else -> {
                if (para.isNotEmpty()) para.append('\n')
                para.append(line.trimEnd())
            }
        }
        i++
    }
    flush()
    return out
}

/** A tappable link: it is underlined and, when tapped, goes to AiLinks. */
private fun linkSpan(url: String, color: Color) = LinkAnnotation.Clickable(
    tag = url,
    styles = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)),
    linkInteractionListener = { AiLinks.tapped(url) },
)

private fun inlineMd(src: String, link: Color, codeBg: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < src.length) {
        val c = src[i]
        if (src.startsWith("\\(", i)) {
            val j = src.indexOf("\\)", i + 2)
            if (j > i + 2) {
                withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
                    append(latexToUnicode(src.substring(i + 2, j)))
                }
                i = j + 2
                continue
            }
        }
        if (c == '$' && !src.startsWith("$$", i)) {
            val j = src.indexOf('$', i + 1)
            if (j > i + 1) {
                val math = src.substring(i + 1, j)
                if (looksLikeMath(math)) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
                        append(latexToUnicode(math))
                    }
                    i = j + 1
                    continue
                }
            }
        }
        if (src.startsWith("**", i)) {
            val j = src.indexOf("**", i + 2)
            if (j > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(inlineMd(src.substring(i + 2, j), link, codeBg))
                }
                i = j + 2
                continue
            }
        }
        if (src.startsWith("~~", i)) {
            val j = src.indexOf("~~", i + 2)
            if (j > i + 2) {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    append(inlineMd(src.substring(i + 2, j), link, codeBg))
                }
                i = j + 2
                continue
            }
        }
        if (c == '`') {
            val j = src.indexOf('`', i + 1)
            if (j > i + 1) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                    append(src.substring(i + 1, j))
                }
                i = j + 1
                continue
            }
        }
        if (c == '*' && i + 1 < src.length && src[i + 1] != ' ' && src[i + 1] != '*') {
            val j = src.indexOf('*', i + 1)
            if (j > i + 1 && src[j - 1] != ' ') {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(inlineMd(src.substring(i + 1, j), link, codeBg))
                }
                i = j + 1
                continue
            }
        }
        if (c == '[') {
            val close = src.indexOf("](", i + 1)
            val end = if (close > 0) src.indexOf(')', close + 2) else -1
            if (close > i && end > close) {
                val label = src.substring(i + 1, close)
                val url = src.substring(close + 2, end)
                withLink(linkSpan(url, link)) { append(label.ifBlank { url }) }
                i = end + 1
                continue
            }
        }
        if (src.startsWith("http://", i) || src.startsWith("https://", i)) {
            var j = i
            while (j < src.length && !src[j].isWhitespace() && src[j] != ')' && src[j] != ']') j++
            // A full stop or comma at the end belongs to the sentence, not to the address.
            while (j > i + 8 && (src[j - 1] == '.' || src[j - 1] == ',' || src[j - 1] == ';')) j--
            val url = src.substring(i, j)
            withLink(linkSpan(url, link)) { append(url) }
            i = j
            continue
        }
        append(c)
        i++
    }
}

@Composable
private fun TableLine(
    cells: List<String>,
    widths: List<Dp>,
    align: List<Int>,
    header: Boolean,
    color: Color,
    link: Color,
    codeBg: Color,
    border: Color,
) {
    Row(if (header) Modifier.background(color.copy(alpha = 0.08f)) else Modifier) {
        for (j in widths.indices) {
            Text(
                inlineMd(cells.getOrNull(j).orEmpty(), link, codeBg),
                color = color,
                fontSize = 13.sp,
                fontWeight = if (header) FontWeight.Bold else null,
                textAlign = when (align.getOrNull(j)) {
                    1 -> TextAlign.Center
                    2 -> TextAlign.End
                    else -> TextAlign.Start
                },
                modifier = Modifier
                    .width(widths[j])
                    .border(0.5.dp, border)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** A real table: header row, bordered cells, Markdown inside the cells, scrolls sideways when wide. */
@Composable
private fun MdTable(t: Md.Table, color: Color, link: Color, codeBg: Color) {
    val border = color.copy(alpha = 0.25f)
    val all = listOf(t.header) + t.rows
    val cols = all.maxOf { it.size }
    val widths = (0 until cols).map { j ->
        val longest = all.maxOf { r -> plainLength(r.getOrNull(j).orEmpty()) }
        (longest * 8 + 24).coerceIn(80, 260).dp
    }
    Column(
        Modifier
            .horizontalScroll(rememberScrollState())
            .border(1.dp, border, RoundedCornerShape(6.dp)),
    ) {
        TableLine(t.header, widths, t.align, true, color, link, codeBg, border)
        for (r in t.rows) {
            TableLine(r, widths, t.align, false, color, link, codeBg, border)
        }
    }
}

/** A block of code with its language and a Copy button. */
@Composable
private fun CodeBlock(code: String, lang: String, color: Color, codeBg: Color) {
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    Surface(shape = RoundedCornerShape(8.dp), color = codeBg) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    lang.ifBlank { "code" },
                    color = color.copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        Toast.makeText(ctx, "Code copied", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    AppIcon(
                        "copy",
                        size = 18.dp,
                        tint = color.copy(alpha = 0.75f),
                        fallback = "\ud83d\udccb",
                        contentDescription = "Copy code",
                    )
                }
            }
            Text(
                code,
                color = color,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            )
        }
    }
}

/** A display formula ($$...$$ or \[...\]), centered and scrollable when it is wide. */
@Composable
private fun MathBlock(text: String, color: Color) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = cs.surfaceContainerHigh.copy(alpha = 0.62f),
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        SelectionContainer {
            Box(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    latexToUnicode(text),
                    color = color,
                    fontFamily = FontFamily.Serif,
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun MarkdownText(text: String, color: Color, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val blocks = remember(text) { parseBlocks(text) }
    val codeBg = cs.onSurface.copy(alpha = 0.10f)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in blocks) {
            when (b) {
                is Md.Para -> Text(inlineMd(b.text, cs.primary, codeBg), color = color)
                is Md.Head -> Text(
                    inlineMd(b.text, cs.primary, codeBg),
                    color = color,
                    fontWeight = FontWeight.Bold,
                    fontSize = when (b.level) {
                        1 -> 20.sp
                        2 -> 18.sp
                        else -> 16.sp
                    },
                )
                is Md.Item -> Row(Modifier.padding(start = (b.indent * 14).dp)) {
                    Text(b.marker + " ", color = color)
                    Text(inlineMd(b.text, cs.primary, codeBg), color = color, modifier = Modifier.weight(1f))
                }
                is Md.Code -> CodeBlock(b.text, b.lang, color, codeBg)
                is Md.Math -> MathBlock(b.text, color)
                is Md.Table -> MdTable(b, color, cs.primary, codeBg)
                is Md.Quote -> Text("\u258e " + b.text, color = color.copy(alpha = 0.75f), fontStyle = FontStyle.Italic)
                Md.Rule -> HorizontalDivider(Modifier.fillMaxWidth())
            }
        }
    }
}
