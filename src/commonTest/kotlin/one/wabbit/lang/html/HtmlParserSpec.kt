package one.wabbit.lang.html

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HtmlParserSpec {
    private fun containsUnopenedTag(elements: List<HtmlElement<*>>): Boolean =
        elements.any { element ->
            when (element) {
                is HtmlElement.UnopenedTag<*> -> true
                is HtmlElement.Tag<*> -> containsUnopenedTag(element.children)
                else -> false
            }
        }

    @Test
    fun parser_keepsGoingAndEmitsErrorNodes() {
        val doc = HtmlDocument.parseWithTextOnlySpans("<div><span>hello</div></oops>")
        val root = doc.root

        assertEquals("div", root.name)
        assertIs<HtmlElement.UnclosedTag<*>>(root.children[0])
        assertEquals("span", (root.children[0] as HtmlElement.UnclosedTag<*>).token.name.value)
        assertIs<HtmlElement.Text<*>>(root.children[1])
        assertEquals("hello", (root.children[1] as HtmlElement.Text<*>).text)
        assertIs<HtmlElement.UnopenedTag<*>>(doc.children.last())
    }

    @Test
    fun parser_implicitlyClosesOptionalEndTags() {
        val doc = HtmlDocument.parseWithTextOnlySpans("<ul><li>one<li>two</ul>")
        val root = doc.root
        val items = root.children("li")

        assertEquals("ul", root.name)
        assertEquals(2, items.size)
        assertEquals("one", items[0].innerText())
        assertEquals("two", items[1].innerText())
    }

    @Test
    fun parser_handlesRawTextAndHtmlStyleAttributes() {
        val doc =
            HtmlDocument.parseWithTextOnlySpans(
                "<div><script>if (a < b) foo('</x>')</script><input disabled class=test value=abc /></div>",
            )
        val root = doc.root
        val script = assertNotNull(root.child("script"))
        val input = assertNotNull(root.child("input"))

        assertTrue(script.innerText().contains("a < b"))
        assertTrue(script.innerText().contains("</x>"))
        assertEquals(HtmlAttrValue.Boolean(true), input.attr("disabled"))
        assertEquals(HtmlAttrValue.String("test"), input.attr("class"))
        assertEquals(HtmlAttrValue.String("abc"), input.attr("value"))
    }

    @Test
    fun parser_preservesDeclarationsAndComments() {
        val doc = HtmlDocument.parseWithTextOnlySpans("<!DOCTYPE html><!--note--><div>ok</div>")

        assertIs<HtmlElement.Declaration<*>>(doc.children[0])
        assertIs<HtmlElement.Comment<*>>(doc.children[1])
        assertEquals("div", doc.root.name)
        assertEquals("ok", doc.root.innerText())
    }

    @Test
    fun queryLayer_findsClassAndTagDescendantsInRealisticMarkup() {
        val doc =
            HtmlDocument.parseWithTextOnlySpans(
                """
                <!DOCTYPE html>
                <html>
                <body>
                  <main class="ui main container">
                    <div class="thirteen wide column biblio-record">
                      <details class="title-dropdown" open>
                        <summary>
                          <h3 class="biblio-title">
                            <span class="link">Quantum walks, quantum gates, and quantum computers</span>
                          </h3>
                          <div class="author-row">Andrew P. Hines, P. C. E. Stamp</div>
                          <span title="2007-06-19">2007</span>
                          <i>
                            <a href="https://example.test/journal">Physical Review A. Atomic, Molecular, and Optical Physics</a>
                          </i>
                        </summary>
                      </details>
                    </div>
                  </main>
                </body>
                </html>
                """.trimIndent(),
            )

        val record = assertNotNull(doc.findFirstDescendantWithClass("biblio-record"))
        val title = assertNotNull(record.findFirstDescendantWithClass("biblio-title"))
        val link = assertNotNull(title.findFirstDescendantWithClass("link"))

        assertEquals("Quantum walks, quantum gates, and quantum computers", link.innerText().trim())
        assertEquals("Andrew P. Hines, P. C. E. Stamp", record.findFirstDescendantWithClass("author-row")?.innerText()?.trim())
        assertEquals("https://example.test/journal", record.findFirstDescendant("a")?.attrString("href"))
    }

    @Test
    fun parser_recoversFromBrokenHtmlLikePages() {
        val doc =
            HtmlDocument.parseWithTextOnlySpans(
                """
                <html><body>
                  <div class=record>
                    <h1>Title
                    <p>Abstract <b>with emphasis
                    <ul><li>one<li>two<li>three
                  </div>
                  </oops>
                """.trimIndent(),
            )

        val record = assertNotNull(doc.findFirstDescendantWithClass("record"))
        val items = record.descendants("li")

        assertTrue(record.innerText().contains("Title"))
        assertTrue(record.innerText().contains("Abstract"))
        assertEquals(listOf("one", "two", "three"), items.map { it.innerText().trim() })
        assertTrue(doc.descendantTags().isNotEmpty())
        assertTrue(containsUnopenedTag(doc.children))
    }
}
