package one.wabbit.lang.html.parsing

import one.wabbit.lang.html.HtmlDocument
import one.wabbit.lang.html.HtmlElement
import one.wabbit.lang.html.HtmlToken
import one.wabbit.parsing.CharInput
import one.wabbit.parsing.SpanLike
import one.wabbit.parsing.Spanned
import one.wabbit.parsing.TextAndPosSpan
import one.wabbit.parsing.TextOnlySpan
import one.wabbit.parsing.TextSpan

private class StackElement<Span>(
    val openToken: HtmlToken.OpeningTag<Span>?,
) {
    val children = mutableListOf<HtmlElement<Span>>()

    fun add(element: HtmlElement<Span>, spanLike: SpanLike<Span>) {
        if (children.isNotEmpty()) {
            val last = children.last()
            if (element is HtmlElement.Text && last is HtmlElement.Text) {
                children.removeAt(children.lastIndex)
                children.add(
                    HtmlElement.Text(
                        HtmlToken.Text(
                            Spanned(
                                spanLike.combine(last.token.text.span, element.token.text.span),
                                last.token.text.value + element.token.text.value,
                            ),
                        ),
                    ),
                )
                return
            }
        }
        children.add(element)
    }

    fun addAll(elements: List<HtmlElement<Span>>, spanLike: SpanLike<Span>) {
        elements.forEach { add(it, spanLike) }
    }
}

private val voidTags =
    setOf(
        "area",
        "base",
        "br",
        "col",
        "embed",
        "hr",
        "img",
        "input",
        "link",
        "meta",
        "param",
        "source",
        "track",
        "wbr",
    )

private val rawTextTags = setOf("script", "style")

private val rcdataTags = setOf("title", "textarea")

private val implicitlyClosedAtEof =
    setOf(
        "html",
        "head",
        "body",
        "p",
        "li",
        "dt",
        "dd",
        "option",
        "optgroup",
        "thead",
        "tbody",
        "tfoot",
        "tr",
        "td",
        "th",
        "colgroup",
        "rp",
        "rt",
    )

private val pClosingStartTags =
    setOf(
        "address",
        "article",
        "aside",
        "blockquote",
        "details",
        "div",
        "dl",
        "fieldset",
        "figcaption",
        "figure",
        "footer",
        "form",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "header",
        "hgroup",
        "hr",
        "main",
        "menu",
        "nav",
        "ol",
        "p",
        "pre",
        "search",
        "section",
        "table",
        "ul",
    )

private fun shouldImplicitlyCloseForStart(
    openName: String,
    newName: String,
): Boolean =
    when {
        openName == "p" && newName in pClosingStartTags -> true
        openName == "li" && newName == "li" -> true
        openName == "dt" && (newName == "dt" || newName == "dd") -> true
        openName == "dd" && (newName == "dt" || newName == "dd") -> true
        openName == "option" && newName == "option" -> true
        openName == "optgroup" && newName == "optgroup" -> true
        openName == "rp" && (newName == "rp" || newName == "rt") -> true
        openName == "rt" && (newName == "rp" || newName == "rt") -> true
        openName in setOf("thead", "tbody", "tfoot") && newName in setOf("thead", "tbody", "tfoot") -> true
        openName == "tr" && newName == "tr" -> true
        openName in setOf("td", "th") && newName in setOf("td", "th", "tr", "tbody", "thead", "tfoot") -> true
        openName == "head" && newName !in setOf("base", "basefont", "bgsound", "link", "meta", "noframes", "script", "style", "template", "title", "head") -> true
        else -> false
    }

private fun shouldImplicitlyCloseForEnd(
    openName: String,
    closingName: String,
): Boolean =
    when {
        openName == "p" && closingName in setOf("div", "body", "html", "section", "article", "aside", "nav", "main") -> true
        openName == "li" && closingName in setOf("ul", "ol", "menu") -> true
        openName in setOf("dt", "dd") && closingName == "dl" -> true
        openName == "option" && closingName in setOf("select", "datalist", "optgroup") -> true
        openName == "optgroup" && closingName == "select" -> true
        openName in setOf("td", "th") && closingName in setOf("tr", "tbody", "thead", "tfoot", "table") -> true
        openName == "tr" && closingName in setOf("tbody", "thead", "tfoot", "table") -> true
        openName in setOf("thead", "tbody", "tfoot") && closingName == "table" -> true
        openName == "head" && closingName in setOf("body", "html") -> true
        else -> false
    }

internal fun <Span : TextSpan> parseHtmlDocument(
    scanner: HtmlScanner<Span>,
    spanLike: SpanLike<Span>,
): HtmlDocument<Span> {
    val stack = mutableListOf<StackElement<Span>>()
    stack.add(StackElement(null))
    val openIndicesByName = HashMap<String, MutableList<Int>>()

    fun pushElement(openToken: HtmlToken.OpeningTag<Span>) {
        val index = stack.size
        stack.add(StackElement(openToken))
        openIndicesByName.getOrPut(openToken.name.value) { mutableListOf() }.add(index)
    }

    fun popElement(): StackElement<Span> {
        val element = stack.removeAt(stack.lastIndex)
        val openName = element.openToken?.name?.value
        if (openName != null) {
            val indices = openIndicesByName[openName]
            if (indices != null) {
                indices.removeAt(indices.lastIndex)
                if (indices.isEmpty()) {
                    openIndicesByName.remove(openName)
                }
            }
        }
        return element
    }

    fun closeImplicitTag() {
        val tag = popElement()
        stack.last().add(HtmlElement.Tag(tag.openToken!!, null, tag.children), spanLike)
    }

    fun unwindAbove(targetIndex: Int, isImplicitlyClosed: (String) -> Boolean) {
        var currentOwner = stack[targetIndex]
        val implicitPairs = mutableListOf<Pair<StackElement<Span>, StackElement<Span>>>()
        for (i in (targetIndex + 1) until stack.size) {
            val elem = stack[i]
            val openToken = elem.openToken!!
            if (isImplicitlyClosed(openToken.name.value)) {
                implicitPairs.add(currentOwner to elem)
                currentOwner = elem
            } else {
                currentOwner.add(HtmlElement.UnclosedTag(openToken), spanLike)
                currentOwner.addAll(elem.children, spanLike)
            }
        }
        for (i in implicitPairs.lastIndex downTo 0) {
            val (parentOwner, elem) = implicitPairs[i]
            parentOwner.add(HtmlElement.Tag(elem.openToken!!, null, elem.children), spanLike)
        }
        while (stack.lastIndex > targetIndex) {
            popElement()
        }
    }

    while (true) {
        when (val token = scanner.current) {
            is HtmlToken.Declaration<Span> -> {
                stack.last().add(HtmlElement.Declaration(token), spanLike)
                scanner.advance()
            }
            is HtmlToken.Comment<Span> -> {
                stack.last().add(HtmlElement.Comment(token), spanLike)
                scanner.advance()
            }
            is HtmlToken.Text<Span> -> {
                stack.last().add(HtmlElement.Text(token), spanLike)
                scanner.advance()
            }
            is HtmlToken.EntityRef<Span> -> {
                stack.last().add(HtmlElement.EntityRef(token), spanLike)
                scanner.advance()
            }
            is HtmlToken.OpeningTag<Span> -> {
                while (stack.size > 1 && shouldImplicitlyCloseForStart(stack.last().openToken!!.name.value, token.name.value)) {
                    closeImplicitTag()
                }

                if (token.closing || token.name.value in voidTags) {
                    stack.last().add(HtmlElement.Tag(token, null, emptyList()), spanLike)
                    scanner.advance()
                } else {
                    pushElement(token)
                    when (token.name.value) {
                        in rawTextTags -> scanner.enterRawText(token.name.value)
                        in rcdataTags -> scanner.enterRcdata(token.name.value)
                    }
                    scanner.advance()
                }
            }
            is HtmlToken.ClosingTag<Span> -> {
                while (stack.size > 1 && shouldImplicitlyCloseForEnd(stack.last().openToken!!.name.value, token.name.value)) {
                    closeImplicitTag()
                }

                val lastTag = stack.last()
                if (lastTag.openToken == null) {
                    lastTag.add(HtmlElement.UnopenedTag(token), spanLike)
                    scanner.advance()
                    continue
                }

                if (lastTag.openToken.name.value == token.name.value) {
                    popElement()
                    stack.last().add(HtmlElement.Tag(lastTag.openToken, token, lastTag.children), spanLike)
                    scanner.advance()
                    continue
                }

                val index = openIndicesByName[token.name.value]?.lastOrNull() ?: -1
                if (index == -1) {
                    lastTag.add(HtmlElement.UnopenedTag(token), spanLike)
                    scanner.advance()
                    continue
                }

                unwindAbove(index) { openName ->
                    shouldImplicitlyCloseForEnd(openName, token.name.value) ||
                        openName in implicitlyClosedAtEof
                }

                val tag = popElement()
                stack.last().add(HtmlElement.Tag(tag.openToken!!, token, tag.children), spanLike)
                scanner.advance()
            }
            is HtmlToken.EOF<Span> -> {
                if (stack.size > 1) {
                    unwindAbove(0) { openName -> openName in implicitlyClosedAtEof }
                }
                return HtmlDocument(stack.single().children)
            }
        }
    }
}

internal fun parseHtmlDocumentWithTextAndPosSpans(text: String): HtmlDocument<TextAndPosSpan> {
    val input = CharInput.withTextAndPosSpans(text)
    val scanner = HtmlScanner(input)
    return parseHtmlDocument(scanner, TextAndPosSpan.spanLike)
}

internal fun parseHtmlDocumentWithTextOnlySpans(text: String): HtmlDocument<TextOnlySpan> {
    val input = CharInput.withTextOnlySpans(text)
    val scanner = HtmlScanner(input)
    return parseHtmlDocument(scanner, TextOnlySpan.spanLike)
}
