package one.wabbit.lang.html.parsing

import kotlinx.serialization.Serializable
import one.wabbit.lang.html.HtmlAttr
import one.wabbit.lang.html.HtmlAttrValue
import one.wabbit.lang.html.HtmlCloseType
import one.wabbit.lang.html.HtmlToken
import one.wabbit.parsing.CharInput
import one.wabbit.parsing.Spanned
import one.wabbit.parsing.TextSpan

internal fun <Span, Value> Spanned<Span, Value>.withSpaces(
    spaces: Span,
): SpannedWithSpaces<Span, Value> = SpannedWithSpaces(value, span, spaces)

@Serializable
data class SpannedWithSpaces<out Span, out Value>(
    val value: Value,
    val span: Span,
    val spaces: Span,
)

internal fun Char.isWhitespace(): Boolean =
    this == ' ' || this == '\t' || this == '\r' || this == '\n' || this == '\u000c'

internal fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

internal fun Int.isNameStartChar(): Boolean =
    when {
        this == ':'.code -> true
        this in 'A'.code..'Z'.code -> true
        this == '_'.code -> true
        this in 'a'.code..'z'.code -> true
        this in 0xC0..0xD6 -> true
        this in 0xD8..0xF6 -> true
        this in 0xF8..0x2FF -> true
        this in 0x370..0x37D -> true
        this in 0x37F..0x1FFF -> true
        this in 0x200C..0x200D -> true
        this in 0x2070..0x218F -> true
        this in 0x2C00..0x2FEF -> true
        this in 0x3001..0xD7FF -> true
        this in 0xF900..0xFDCF -> true
        this in 0xFDF0..0xFFFD -> true
        this in 0x10000..0xEFFFF -> true
        else -> false
    }

internal fun Int.isNameChar(): Boolean =
    when {
        this.isNameStartChar() -> true
        this == '-'.code -> true
        this == '.'.code -> true
        this in '0'.code..'9'.code -> true
        this == 0xB7 -> true
        this in 0x0300..0x036F -> true
        this in 0x203F..0x2040 -> true
        else -> false
    }

private fun Char.isTagBoundary(): Boolean =
    this == CharInput.EOB || this.isWhitespace() || this == '>' || this == '/' || this == '='

private fun <Span : TextSpan> CharInput<Span>.captureRaw(
    start: CharInput.Mark,
): Spanned<Span, String> {
    val span = capture(start)
    return Spanned(span, span.raw)
}

private fun <Span> CharInput<Span>.readSpaces(): Span {
    val start = mark()
    while (true) {
        when {
            current == CharInput.EOB -> return capture(start)
            current.isWhitespace() -> advance()
            else -> return capture(start)
        }
    }
}

private fun <Span> CharInput<Span>.readLiteral(c: Char): Spanned<Span, Unit>? {
    val start = mark()
    if (current != c) return null
    advance()
    return Spanned(capture(start), Unit)
}

private fun <Span> CharInput<Span>.readLiteral(s: String): Spanned<Span, Unit>? {
    val start = mark()
    for (c in s) {
        if (current != c) return null
        advance()
    }
    return Spanned(capture(start), Unit)
}

private fun <Span> CharInput<Span>.readIdentifier(): Spanned<Span, String>? {
    val start = mark()
    val buffer = StringBuilder()
    if (!current.code.isNameStartChar()) return null
    buffer.append(current)
    advance()
    while (true) {
        when {
            current == CharInput.EOB -> return Spanned(capture(start), buffer.toString().lowercase())
            current.code.isNameChar() -> {
                buffer.append(current)
                advance()
            }
            else -> return Spanned(capture(start), buffer.toString().lowercase())
        }
    }
}

private fun <Span : TextSpan> CharInput<Span>.nextToken(): HtmlToken<Span> {
    val tokenStart = mark()
    return when (current) {
        CharInput.EOB -> HtmlToken.EOF(pos())
        '<' -> {
            advance()
            when {
                current == '/' -> {
                    advance()
                    scanEndTag(tokenStart)
                }
                current == '!' -> {
                    advance()
                    when {
                        current == '-' && peek(1) == '-' -> scanComment(tokenStart)
                        else -> scanDeclaration(tokenStart, processingInstruction = false)
                    }
                }
                current == '?' -> {
                    advance()
                    scanDeclaration(tokenStart, processingInstruction = true)
                }
                current.code.isNameStartChar() -> scanTag(tokenStart)
                else -> scanText(tokenStart)
            }
        }
        '&' ->
            tryScanEntityRef()
                ?: run {
                    advance()
                    scanText(tokenStart)
                }
        else -> scanText(tokenStart)
    }
}

private fun <Span : TextSpan> CharInput<Span>.tryScanEntityRef(): HtmlToken.EntityRef<Span>? =
    withMark { tokenStart ->
        if (current != '&') return@withMark null
        advance()

        if (current == '#') {
            advance()
            if (current == 'x' || current == 'X') {
                advance()
                if (!current.isHexDigit()) return@withMark null
                val start = mark()
                while (current.isHexDigit()) advance()
                if (current != ';') return@withMark null
                val digits = capture(start).raw
                advance()
                return@withMark HtmlToken.EntityRef(Spanned(capture(tokenStart), "#x$digits"))
            } else if (current.isDigit()) {
                val start = mark()
                while (current.isDigit()) advance()
                if (current != ';') return@withMark null
                val digits = capture(start).raw
                advance()
                return@withMark HtmlToken.EntityRef(Spanned(capture(tokenStart), "#$digits"))
            } else {
                return@withMark null
            }
        }

        val name = readIdentifier() ?: return@withMark null
        if (current != ';') return@withMark null
        advance()
        HtmlToken.EntityRef(Spanned(capture(tokenStart), name.value))
    }

private fun <Span : TextSpan> CharInput<Span>.scanText(
    tokenStart: CharInput.Mark,
): HtmlToken.Text<Span> {
    while (current != '<' && current != '&' && current != CharInput.EOB) {
        advance()
    }
    val span = capture(tokenStart)
    return HtmlToken.Text(Spanned(span, span.raw))
}

private fun <Span : TextSpan> CharInput<Span>.scanDeclaration(
    tokenStart: CharInput.Mark,
    processingInstruction: Boolean,
): HtmlToken<Span> {
    var quote: Char? = null
    while (true) {
        when (current) {
            CharInput.EOB -> {
                val span = capture(tokenStart)
                return HtmlToken.Declaration(Spanned(span, span.raw))
            }
            '"', '\'' -> {
                if (quote == null) quote = current else if (quote == current) quote = null
                advance()
            }
            '?' -> {
                if (quote == null && processingInstruction && peek(1) == '>') {
                    advance()
                    advance()
                    val span = capture(tokenStart)
                    return HtmlToken.Declaration(Spanned(span, span.raw))
                }
                advance()
            }
            '>' -> {
                if (quote == null) {
                    advance()
                    val span = capture(tokenStart)
                    return HtmlToken.Declaration(Spanned(span, span.raw))
                }
                advance()
            }
            else -> advance()
        }
    }
}

private fun <Span : TextSpan> CharInput<Span>.scanComment(
    tokenStart: CharInput.Mark,
): HtmlToken<Span> {
    check(current == '-')
    advance()
    check(current == '-')
    advance()

    while (true) {
        when (current) {
            CharInput.EOB -> {
                val span = capture(tokenStart)
                return HtmlToken.Comment(Spanned(span, span.raw))
            }
            '-' -> {
                if (peek(1) == '-' && peek(2) == '>') {
                    advance()
                    advance()
                    advance()
                    val span = capture(tokenStart)
                    return HtmlToken.Comment(Spanned(span, span.raw))
                }
                advance()
            }
            else -> advance()
        }
    }
}

private fun <Span : TextSpan> CharInput<Span>.scanEndTag(
    tokenStart: CharInput.Mark,
): HtmlToken<Span> {
    val open = capture(tokenStart)
    check(open.raw == "</")
    val openTail = readSpaces()
    val name = readIdentifier() ?: return scanText(tokenStart)
    val nameTail = readSpaces()
    val close = readLiteral('>') ?: return scanText(tokenStart)
    return HtmlToken.ClosingTag(
        open = SpannedWithSpaces(Unit, open, openTail),
        name = name.withSpaces(nameTail),
        close = close,
    )
}

private fun <Span : TextSpan> CharInput<Span>.scanTag(
    tokenStart: CharInput.Mark,
): HtmlToken<Span> {
    val open = capture(tokenStart)
    check(open.raw == "<")

    val name = readIdentifier() ?: return scanText(tokenStart)
    val nameTail = readSpaces()
    val attrs = mutableListOf<HtmlAttr<Span>>()

    while (true) {
        when {
            current == CharInput.EOB -> return scanText(tokenStart)
            current == '>' -> {
                val close = readLiteral('>') ?: return scanText(tokenStart)
                return HtmlToken.OpeningTag(
                    open = Spanned(open, Unit),
                    name = SpannedWithSpaces(name.value, name.span, nameTail),
                    attrs = attrs,
                    close = close.replace(HtmlCloseType.Greater),
                )
            }
            current == '/' && peek(1) == '>' -> {
                val close = readLiteral("/>") ?: return scanText(tokenStart)
                return HtmlToken.OpeningTag(
                    open = Spanned(open, Unit),
                    name = SpannedWithSpaces(name.value, name.span, nameTail),
                    attrs = attrs,
                    close = close.replace(HtmlCloseType.SlashGreater),
                )
            }
            current.code.isNameStartChar() -> {
                attrs += readAttribute() ?: return scanText(tokenStart)
            }
            current.isWhitespace() -> advance()
            else -> return scanText(tokenStart)
        }
    }
}

private fun <Span : TextSpan> CharInput<Span>.readAttribute(): HtmlAttr<Span>? {
    val name = readIdentifier() ?: return null
    val nameTail = readSpaces()

    if (current != '=') {
        return HtmlAttr(
            name = name.withSpaces(nameTail),
            eq = null,
            value = null,
        )
    }

    val eq = readLiteral('=') ?: return null
    val eqTail = readSpaces()
    val value = readAttrValue() ?: return null
    val valueTail = readSpaces()

    return HtmlAttr(
        name = name.withSpaces(nameTail),
        eq = eq.withSpaces(eqTail),
        value = value.withSpaces(valueTail),
    )
}

private fun <Span : TextSpan> CharInput<Span>.readAttrValue(): Spanned<Span, HtmlAttrValue>? {
    val start = mark()
    return when (current) {
        '"' -> readQuotedAttrValue(start, '"')?.map { HtmlAttrValue.String(it) }
        '\'' -> readQuotedAttrValue(start, '\'')?.map { HtmlAttrValue.String(it) }
        CharInput.EOB, '>' -> null
        else -> readUnquotedAttrValue(start)?.map { HtmlAttrValue.String(it) }
    }
}

private fun <Span : TextSpan> CharInput<Span>.readQuotedAttrValue(
    start: CharInput.Mark,
    quote: Char,
): Spanned<Span, String>? {
    check(current == quote)
    advance()
    val buffer = StringBuilder()
    while (true) {
        when (current) {
            CharInput.EOB -> return null
            quote -> {
                advance()
                return Spanned(capture(start), buffer.toString())
            }
            else -> {
                buffer.append(current)
                advance()
            }
        }
    }
}

private fun <Span : TextSpan> CharInput<Span>.readUnquotedAttrValue(
    start: CharInput.Mark,
): Spanned<Span, String>? {
    while (true) {
        when {
            current == CharInput.EOB -> {
                val span = capture(start)
                return Spanned(span, span.raw)
            }
            current.isWhitespace() || current == '>' || current == '<' || (current == '/' && peek(1) == '>') -> {
                val span = capture(start)
                return if (span.raw.isEmpty()) null else Spanned(span, span.raw)
            }
            else -> advance()
        }
    }
}

class HtmlScanner<Span : TextSpan>(val input: CharInput<Span>) {
    private enum class TextMode {
        DATA,
        RAWTEXT,
        RCDATA,
    }

    private var textMode: TextMode = TextMode.DATA
    private var rawTextTag: String? = null

    var current: HtmlToken<Span> = nextToken()

    fun advance() {
        current = nextToken()
    }

    fun enterRawText(tagName: String) {
        rawTextTag = tagName.lowercase()
        textMode = TextMode.RAWTEXT
    }

    fun enterRcdata(tagName: String) {
        rawTextTag = tagName.lowercase()
        textMode = TextMode.RCDATA
    }

    private fun nextToken(): HtmlToken<Span> =
        when (textMode) {
            TextMode.DATA -> input.nextToken()
            TextMode.RAWTEXT -> nextRawTextToken(rawTextTag!!)
            TextMode.RCDATA -> nextRcdataToken(rawTextTag!!)
        }

    private fun isClosingTagAhead(tagName: String): Boolean =
        input.current == '<' &&
            input.peek(1) == '/' &&
            input.peekN(2, tagName.length)?.equals(tagName, ignoreCase = true) == true &&
            input.peek(2 + tagName.length).isTagBoundary()

    private fun nextRawTextToken(tagName: String): HtmlToken<Span> {
        val start = input.mark()
        while (true) {
            when {
                input.current == CharInput.EOB -> {
                    val span = input.capture(start)
                    textMode = TextMode.DATA
                    rawTextTag = null
                    return if (span.raw.isEmpty()) HtmlToken.EOF(input.pos()) else HtmlToken.Text(Spanned(span, span.raw))
                }
                isClosingTagAhead(tagName) -> {
                    val span = input.capture(start)
                    return if (span.raw.isEmpty()) {
                        textMode = TextMode.DATA
                        rawTextTag = null
                        input.nextToken()
                    } else {
                        HtmlToken.Text(Spanned(span, span.raw))
                    }
                }
                else -> input.advance()
            }
        }
    }

    private fun nextRcdataToken(tagName: String): HtmlToken<Span> {
        val start = input.mark()
        while (true) {
            when {
                input.current == CharInput.EOB -> {
                    val span = input.capture(start)
                    textMode = TextMode.DATA
                    rawTextTag = null
                    return if (span.raw.isEmpty()) HtmlToken.EOF(input.pos()) else HtmlToken.Text(Spanned(span, span.raw))
                }
                isClosingTagAhead(tagName) -> {
                    val span = input.capture(start)
                    return if (span.raw.isEmpty()) {
                        textMode = TextMode.DATA
                        rawTextTag = null
                        input.nextToken()
                    } else {
                        HtmlToken.Text(Spanned(span, span.raw))
                    }
                }
                input.current == '&' -> {
                    if (input.pos() != start.pos) {
                        val span = input.capture(start)
                        return HtmlToken.Text(Spanned(span, span.raw))
                    }
                    val entity = input.tryScanEntityRef()
                    if (entity != null) {
                        return entity
                    }
                    input.advance()
                }
                else -> input.advance()
            }
        }
    }
}
