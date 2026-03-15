package one.wabbit.lang.html

import kotlinx.serialization.Serializable
import one.wabbit.data.iteratorOf
import one.wabbit.lang.html.parsing.SpannedWithSpaces
import one.wabbit.parsing.Pos
import one.wabbit.parsing.SpanAccess
import one.wabbit.parsing.Spanned

@Serializable
sealed class HtmlAttrValue {
    fun decodeString(): kotlin.String =
        when (this) {
            is HtmlAttrValue.String -> value.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            is HtmlAttrValue.Boolean -> value.toString()
        }

    fun asString(): kotlin.String =
        when (this) {
            is HtmlAttrValue.String -> value
            is HtmlAttrValue.Boolean -> value.toString()
        }

    @Serializable data class String(val value: kotlin.String) : HtmlAttrValue()

    @Serializable data class Boolean(val value: kotlin.Boolean) : HtmlAttrValue()
}

@Serializable
data class HtmlAttr<out Span>(
    val name: SpannedWithSpaces<Span, String>,
    val eq: SpannedWithSpaces<Span, Unit>?,
    val value: SpannedWithSpaces<Span, HtmlAttrValue>?,
) {
    val effectiveValue: HtmlAttrValue
        get() = value?.value ?: HtmlAttrValue.Boolean(true)
}

@Serializable
enum class HtmlCloseType {
    SlashGreater,
    Greater,
}

@Serializable
sealed class HtmlToken<out Span> {
    abstract fun spanIterator(): Iterator<Span>

    abstract fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>)

    fun rawHTML(spanAccess: SpanAccess<Span>): String {
        val result = StringBuilder()
        printRawHTML(result, spanAccess)
        return result.toString()
    }

    @Serializable
    data class EOF<out Span>(val pos: Pos) : HtmlToken<Span>() {
        override fun spanIterator(): Iterator<Span> = iteratorOf()

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {}
    }

    @Serializable
    data class Declaration<out Span>(val span: Spanned<Span, String>) : HtmlToken<Span>() {
        override fun spanIterator(): Iterator<Span> = iteratorOf(span.span)

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            result.append(spanAccess.raw(span.span))
        }
    }

    @Serializable
    data class Comment<out Span>(val span: Spanned<Span, String>) : HtmlToken<Span>() {
        override fun spanIterator(): Iterator<Span> = iteratorOf(span.span)

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            result.append(spanAccess.raw(span.span))
        }
    }

    @Serializable
    data class Text<out Span>(val text: Spanned<Span, String>) : HtmlToken<Span>() {
        override fun spanIterator(): Iterator<Span> = iteratorOf(text.span)

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            result.append(spanAccess.raw(text.span))
        }
    }

    @Serializable
    data class EntityRef<out Span>(val name: Spanned<Span, String>) : HtmlToken<Span>() {
        override fun spanIterator(): Iterator<Span> = iteratorOf(name.span)

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            result.append(spanAccess.raw(name.span))
        }

        val defaultResolvedEntity: String
            get() =
                when {
                    name.value == "amp" -> "&"
                    name.value == "lt" -> "<"
                    name.value == "gt" -> ">"
                    name.value == "apos" -> "'"
                    name.value == "quot" -> "\""
                    name.value == "nbsp" -> " "
                    name.value.startsWith("#x") -> name.value.substring(2).toInt(16).toChar().toString()
                    name.value.startsWith("#") -> name.value.substring(1).toInt().toChar().toString()
                    else -> "&${name.value};"
                }
    }

    @Serializable
    data class OpeningTag<Span>(
        val open: Spanned<Span, Unit>,
        val name: SpannedWithSpaces<Span, String>,
        val attrs: List<HtmlAttr<Span>>,
        val close: Spanned<Span, HtmlCloseType>,
    ) : HtmlToken<Span>() {
        val closing: Boolean
            get() = close.value == HtmlCloseType.SlashGreater

        override fun spanIterator(): Iterator<Span> = iterator {
            yield(open.span)
            yield(name.span)
            yield(name.spaces)
            attrs.forEach { attr ->
                yield(attr.name.span)
                yield(attr.name.spaces)
                attr.eq?.let {
                    yield(it.span)
                    yield(it.spaces)
                }
                attr.value?.let {
                    yield(it.span)
                    yield(it.spaces)
                }
            }
            yield(close.span)
        }

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            result.append(spanAccess.raw(open.span))
            result.append(spanAccess.raw(name.span))
            result.append(spanAccess.raw(name.spaces))
            for (attr in attrs) {
                result.append(spanAccess.raw(attr.name.span))
                result.append(spanAccess.raw(attr.name.spaces))
                attr.eq?.let {
                    result.append(spanAccess.raw(it.span))
                    result.append(spanAccess.raw(it.spaces))
                }
                attr.value?.let {
                    result.append(spanAccess.raw(it.span))
                    result.append(spanAccess.raw(it.spaces))
                }
            }
            result.append(spanAccess.raw(close.span))
        }
    }

    @Serializable
    data class ClosingTag<Span>(
        val open: SpannedWithSpaces<Span, Unit>,
        val name: SpannedWithSpaces<Span, String>,
        val close: Spanned<Span, Unit>,
    ) : HtmlToken<Span>() {
        override fun spanIterator(): Iterator<Span> = iterator {
            yield(open.span)
            yield(open.spaces)
            yield(name.span)
            yield(name.spaces)
            yield(close.span)
        }

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            result.append(spanAccess.raw(open.span))
            result.append(spanAccess.raw(open.spaces))
            result.append(spanAccess.raw(name.span))
            result.append(spanAccess.raw(name.spaces))
            result.append(spanAccess.raw(close.span))
        }
    }
}
