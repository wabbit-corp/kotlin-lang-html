package one.wabbit.lang.html

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import one.wabbit.parsing.TextOnlySpan

class HtmlCharacterReferencesAndRcdataSpec {
    @Test
    fun rcdata_tokenizesEntityRefsInTitleAndTextareaWithoutParsingChildTags() {
        val raw =
            "<html><head><title>Atlas &amp; Ops &mdash; &copy 2026</title></head>" +
                "<body><textarea><b>hi</b> &amp; a & b</textarea><p>Next</p></body></html>"
        val doc = HtmlDocument.parseWithTextOnlySpans(raw)

        // Lossless round-trip.
        assertEquals(raw, doc.rawHTML(TextOnlySpan.spanLike))

        val title = assertNotNull(doc.findFirstDescendant("title"))
        assertEquals(5, title.children.size)
        assertIs<HtmlElement.Text<*>>(title.children[0])
        assertIs<HtmlElement.EntityRef<*>>(title.children[1])
        assertEquals("amp", (title.children[1] as HtmlElement.EntityRef<*>).token.name.value)
        assertIs<HtmlElement.Text<*>>(title.children[2])
        assertIs<HtmlElement.EntityRef<*>>(title.children[3])
        assertEquals("mdash", (title.children[3] as HtmlElement.EntityRef<*>).token.name.value)
        assertIs<HtmlElement.Text<*>>(title.children[4])
        assertEquals("Atlas & Ops \u2014 \u00A9 2026", title.innerText())

        val textarea = assertNotNull(doc.findFirstDescendant("textarea"))
        assertEquals(emptyList(), textarea.childTags())
        assertEquals(3, textarea.children.size)
        assertIs<HtmlElement.Text<*>>(textarea.children[0])
        assertIs<HtmlElement.EntityRef<*>>(textarea.children[1])
        assertIs<HtmlElement.Text<*>>(textarea.children[2])
        assertEquals("<b>hi</b> & a & b", textarea.innerText())

        val p = assertNotNull(doc.findFirstDescendant("p"))
        assertEquals("Next", p.innerText())
    }

    @Test
    fun rawText_scriptAndStyleRemainCompletelyRaw() {
        val raw =
            """<div><script>if (a < b && c &amp; &copy 2026) {}</script><style>.x { content: "&amp; &copy 2026"; }</style></div>"""
        val doc = HtmlDocument.parseWithTextOnlySpans(raw)
        assertEquals(raw, doc.rawHTML(TextOnlySpan.spanLike))

        val script = assertNotNull(doc.root.child("script"))
        assertEquals(1, script.children.size)
        assertIs<HtmlElement.Text<*>>(script.children.single())
        assertEquals("if (a < b && c &amp; &copy 2026) {}", script.innerText())

        val style = assertNotNull(doc.root.child("style"))
        assertEquals(1, style.children.size)
        assertIs<HtmlElement.Text<*>>(style.children.single())
        assertEquals(""".x { content: "&amp; &copy 2026"; }""", style.innerText())
    }

    @Test
    fun decodeHtmlCharacterReferences_handlesWhatwgNamedNumericLegacyAndSinglePass() {
        val result =
            decodeHtmlCharacterReferences(
                "&amp;lt; &nbsp; &mdash; &CounterClockwiseContourIntegral; &acE; &copy 2026 &notit; &#x1F600; &#128512; &#128; &#151;",
                inAttribute = false,
            )

        assertEquals(
            "&lt; \u00A0 \u2014 \u2233 \u223E\u0333 \u00A9 2026 \u00ACit; \uD83D\uDE00 \uD83D\uDE00 \u20AC \u2014",
            result.text,
        )
        assertEquals(emptyList(), result.unresolvedReferences)
    }

    @Test
    fun decodeHtmlCharacterReferences_enforcesAttributeBoundaryRuleAndReportsUnresolved() {
        val urlResult = decodeHtmlCharacterReferences("?a=1&copy=2&regx=3&amp;b=4", inAttribute = true)
        assertEquals("?a=1&copy=2&regx=3&b=4", urlResult.text)
        assertEquals(emptyList(), urlResult.unresolvedReferences)

        val attrNotIt = decodeHtmlCharacterReferences("&notit;", inAttribute = true)
        assertEquals("&notit;", attrNotIt.text)
        assertEquals(listOf("&notit;"), attrNotIt.unresolvedReferences)

        val unresolved =
            decodeHtmlCharacterReferences(
                "&unknownentity; &#xD800; &#0; &#99999999999999; a & b",
                inAttribute = false,
            )
        assertEquals(
            "&unknownentity; &#xD800; &#0; &#99999999999999; a & b",
            unresolved.text,
        )
        assertEquals(
            listOf("&unknownentity;", "&#xD800;", "&#0;", "&#99999999999999;"),
            unresolved.unresolvedReferences,
        )
    }
}
