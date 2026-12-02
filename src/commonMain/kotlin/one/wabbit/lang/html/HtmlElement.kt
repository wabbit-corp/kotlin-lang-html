package one.wabbit.lang.html

import kotlinx.serialization.Serializable
import one.wabbit.lang.html.parsing.SpannedWithSpaces
import one.wabbit.lang.html.parsing.HtmlScanner
import one.wabbit.lang.html.parsing.parseHtmlDocument
import one.wabbit.parsing.CharInput
import one.wabbit.parsing.Pos
import one.wabbit.parsing.SpanAccess
import one.wabbit.parsing.SpanLike
import one.wabbit.parsing.Spanned
import one.wabbit.parsing.TextAndPosSpan
import one.wabbit.parsing.TextOnlySpan
import one.wabbit.parsing.TextSpan

@Serializable
sealed interface HtmlElement<Span> {
    val firstSpan: Span
    val lastSpan: Span

    fun spanIterator(): Iterator<Span>

    fun descendentIterator(): Iterator<HtmlElement<Span>>

    fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>)

    fun rawHTML(spanAccess: SpanAccess<Span>): String {
        val result = StringBuilder()
        printRawHTML(result, spanAccess)
        return result.toString()
    }

    @Serializable
    data class Declaration<Span>(val token: HtmlToken.Declaration<Span>) : HtmlElement<Span> {
        override val firstSpan: Span
            get() = token.span.span

        override val lastSpan: Span
            get() = token.span.span

        override fun spanIterator(): Iterator<Span> = token.spanIterator()

        override fun descendentIterator(): Iterator<HtmlElement<Span>> = iterator {}

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            token.printRawHTML(result, spanAccess)
        }
    }

    @Serializable
    data class Tag<Span>(
        val openTag: HtmlToken.OpeningTag<Span>,
        val closeTag: HtmlToken.ClosingTag<Span>?,
        val children: List<HtmlElement<Span>>,
    ) : HtmlElement<Span> {
        override val firstSpan: Span
            get() = openTag.open.span

        override val lastSpan: Span
            get() = closeTag?.close?.span ?: openTag.close.span

        override fun spanIterator(): Iterator<Span> = iterator {
            yieldAll(openTag.spanIterator())
            children.forEach { yieldAll(it.spanIterator()) }
            closeTag?.let { yieldAll(it.spanIterator()) }
        }

        override fun descendentIterator(): Iterator<HtmlElement<Span>> = iterator {
            for (child in children) {
                yield(child)
                yieldAll(child.descendentIterator())
            }
        }

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            openTag.printRawHTML(result, spanAccess)
            children.forEach { it.printRawHTML(result, spanAccess) }
            closeTag?.printRawHTML(result, spanAccess)
        }

        val name: String
            get() = openTag.name.value

        val attrs: List<HtmlAttr<Span>>
            get() = openTag.attrs

        fun attr(name: String): HtmlAttrValue? =
            openTag.attrs.find { it.name.value == name.lowercase() }?.effectiveValue

        fun attrString(name: String): String? =
            when (val value = attr(name)) {
                null -> null
                is HtmlAttrValue.String -> value.value
                is HtmlAttrValue.Boolean -> if (value.value) "" else null
            }

        fun classes(): Set<String> =
            attrString("class")
                ?.split(Regex("""\s+"""))
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                ?.toSet()
                .orEmpty()

        fun hasClass(name: String): Boolean = name in classes()

        fun child(name: String): HtmlElement.Tag<Span>? =
            children.find { it is HtmlElement.Tag && it.name == name.lowercase() } as? HtmlElement.Tag<Span>

        fun children(name: String): List<HtmlElement.Tag<Span>> =
            children.filterIsInstance<HtmlElement.Tag<Span>>().filter { it.name == name.lowercase() }

        fun childTags(): List<HtmlElement.Tag<Span>> = children.filterIsInstance<HtmlElement.Tag<Span>>()

        fun descendantTags(): List<HtmlElement.Tag<Span>> =
            descendentIterator().asSequence().filterIsInstance<HtmlElement.Tag<Span>>().toList()

        fun descendants(name: String): List<HtmlElement.Tag<Span>> =
            descendantTags().filter { it.name == name.lowercase() }

        fun descendantsWithClass(name: String): List<HtmlElement.Tag<Span>> =
            descendantTags().filter { it.hasClass(name) }

        fun findFirstDescendant(name: String): HtmlElement.Tag<Span>? =
            descendantTags().firstOrNull { it.name == name.lowercase() }

        fun findFirstDescendantWithClass(name: String): HtmlElement.Tag<Span>? =
            descendantTags().firstOrNull { it.hasClass(name) }

        fun findFirstDescendant(
            predicate: (HtmlElement.Tag<Span>) -> Boolean,
        ): HtmlElement.Tag<Span>? = descendantTags().firstOrNull(predicate)

        fun innerText(): String {
            val rawOnly = name == "script" || name == "style"
            val result = StringBuilder()
            for (child in children) {
                when (child) {
                    is HtmlElement.Text -> {
                        val value = child.token.text.value
                        if (rawOnly || '&' !in value) {
                            result.append(value)
                        } else {
                            result.append(decodeHtmlCharacterReferences(value, inAttribute = false).text)
                        }
                    }
                    is HtmlElement.EntityRef -> result.append(child.defaultResolvedEntity)
                    is HtmlElement.Comment -> continue
                    is HtmlElement.Declaration -> continue
                    is HtmlElement.UnopenedTag -> continue
                    is HtmlElement.UnclosedTag -> continue
                    is HtmlElement.Tag -> result.append(child.innerText())
                }
            }
            return result.toString()
        }

        fun findChildTag(
            recursive: Boolean,
            predicate: (HtmlElement.Tag<Span>) -> Boolean,
        ): HtmlElement.Tag<Span>? {
            if (predicate(this)) return this
            for (child in children) {
                if (child !is HtmlElement.Tag) continue
                if (predicate(child)) return child
                if (recursive) {
                    val result = child.findChildTag(recursive, predicate)
                    if (result != null) return result
                }
            }
            return null
        }
    }

    @Serializable
    sealed interface TextLike<Span> : HtmlElement<Span> {
        val text: String
    }

    @Serializable
    data class Text<Span>(val token: HtmlToken.Text<Span>) : TextLike<Span> {
        override val firstSpan: Span
            get() = token.text.span

        override val lastSpan: Span
            get() = token.text.span

        override fun spanIterator(): Iterator<Span> = token.spanIterator()

        override fun descendentIterator(): Iterator<HtmlElement<Span>> = iterator {}

        override val text: String
            get() = token.text.value

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            token.printRawHTML(result, spanAccess)
        }
    }

    @Serializable
    data class EntityRef<Span>(val token: HtmlToken.EntityRef<Span>) : TextLike<Span> {
        override val firstSpan: Span
            get() = token.name.span

        override val lastSpan: Span
            get() = token.name.span

        override fun spanIterator(): Iterator<Span> = token.spanIterator()

        override fun descendentIterator(): Iterator<HtmlElement<Span>> = iterator {}

        val defaultResolvedEntity: String
            get() = token.defaultResolvedEntity

        override val text: String
            get() = token.defaultResolvedEntity

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            token.printRawHTML(result, spanAccess)
        }
    }

    @Serializable
    data class Comment<Span>(val token: HtmlToken.Comment<Span>) : HtmlElement<Span> {
        override val firstSpan: Span
            get() = token.span.span

        override val lastSpan: Span
            get() = token.span.span

        override fun spanIterator(): Iterator<Span> = token.spanIterator()

        override fun descendentIterator(): Iterator<HtmlElement<Span>> = iterator {}

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            token.printRawHTML(result, spanAccess)
        }
    }

    @Serializable
    sealed interface InvalidTag<Span> : HtmlElement<Span>

    @Serializable
    data class UnopenedTag<Span>(val token: HtmlToken.ClosingTag<Span>) : InvalidTag<Span> {
        override val firstSpan: Span
            get() = token.open.span

        override val lastSpan: Span
            get() = token.close.span

        override fun spanIterator(): Iterator<Span> = token.spanIterator()

        override fun descendentIterator(): Iterator<HtmlElement<Span>> = iterator {}

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            token.printRawHTML(result, spanAccess)
        }
    }

    @Serializable
    data class UnclosedTag<Span>(val token: HtmlToken.OpeningTag<Span>) : InvalidTag<Span> {
        override val firstSpan: Span
            get() = token.open.span

        override val lastSpan: Span
            get() = token.close.span

        override fun spanIterator(): Iterator<Span> = token.spanIterator()

        override fun descendentIterator(): Iterator<HtmlElement<Span>> = iterator {}

        override fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
            token.printRawHTML(result, spanAccess)
        }
    }

    companion object {
        private fun span(text: String): TextAndPosSpan = TextAndPosSpan(text, Pos.start, Pos.start)

        fun tag(
            name: String,
            attrs: List<Pair<String, HtmlAttrValue>> = emptyList(),
            children: List<HtmlElement<TextAndPosSpan>> = emptyList(),
        ): HtmlElement.Tag<TextAndPosSpan> =
            HtmlElement.Tag(
                openTag =
                    HtmlToken.OpeningTag(
                        open = Spanned(span("<"), Unit),
                        name = SpannedWithSpaces(name.lowercase(), span(name), span(" ")),
                        attrs =
                            attrs.map {
                                HtmlAttr(
                                    name = SpannedWithSpaces(it.first.lowercase(), span(it.first), span("")),
                                    eq = SpannedWithSpaces(Unit, span("="), span("")),
                                    value = SpannedWithSpaces(it.second, span(it.second.asString()), span("")),
                                )
                            },
                        close =
                            Spanned(
                                span(if (children.isEmpty()) "/>" else ">"),
                                if (children.isEmpty()) HtmlCloseType.SlashGreater else HtmlCloseType.Greater,
                            ),
                    ),
                closeTag =
                    if (children.isEmpty()) {
                        null
                    } else {
                        HtmlToken.ClosingTag(
                            open = SpannedWithSpaces(Unit, span("</"), span("")),
                            name = SpannedWithSpaces(name.lowercase(), span(name), span("")),
                            close = Spanned(span(">"), Unit),
                        )
                    },
                children = children,
            )
    }
}

class MultipleRootTagsException(tagNames: List<String>) : Exception("Multiple root tags: $tagNames")

class NoRootTagException : Exception("No root tag")

data class HtmlDocument<Span>(val children: List<HtmlElement<Span>>) {
    fun printRawHTML(result: StringBuilder, spanAccess: SpanAccess<Span>) {
        children.forEach { it.printRawHTML(result, spanAccess) }
    }

    fun rawHTML(spanAccess: SpanAccess<Span>): String {
        val result = StringBuilder()
        printRawHTML(result, spanAccess)
        return result.toString()
    }

    val root: HtmlElement.Tag<Span>
        get() {
            val tags = children.filterIsInstance<HtmlElement.Tag<Span>>()
            if (tags.size > 1) throw MultipleRootTagsException(tags.map { it.name })
            if (tags.isEmpty()) throw NoRootTagException()
            return tags.first()
        }

    fun rootTags(): List<HtmlElement.Tag<Span>> = children.filterIsInstance<HtmlElement.Tag<Span>>()

    fun descendantTags(): List<HtmlElement.Tag<Span>> =
        buildList {
            for (child in children) {
                if (child is HtmlElement.Tag<Span>) {
                    add(child)
                    addAll(child.descendantTags())
                }
            }
        }

    fun descendants(name: String): List<HtmlElement.Tag<Span>> =
        descendantTags().filter { it.name == name.lowercase() }

    fun descendantsWithClass(name: String): List<HtmlElement.Tag<Span>> =
        descendantTags().filter { it.hasClass(name) }

    fun findFirstDescendant(name: String): HtmlElement.Tag<Span>? =
        descendantTags().firstOrNull { it.name == name.lowercase() }

    fun findFirstDescendantWithClass(name: String): HtmlElement.Tag<Span>? =
        descendantTags().firstOrNull { it.hasClass(name) }

    companion object {
        fun parseWithTextAndPosSpans(text: String): HtmlDocument<TextAndPosSpan> {
            val input = CharInput.withTextAndPosSpans(text)
            val scanner = HtmlScanner(input)
            return parseHtmlDocument(scanner, TextAndPosSpan.spanLike)
        }

        fun parseWithTextOnlySpans(text: String): HtmlDocument<TextOnlySpan> {
            val input = CharInput.withTextOnlySpans(text)
            val scanner = HtmlScanner(input)
            return parseHtmlDocument(scanner, TextOnlySpan.spanLike)
        }
    }
}
