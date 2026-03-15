package one.wabbit.lang.html

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Html5libCuratedSpec {
    @Test
    fun html5lib_curated_scraping_grade_cases() {
        curatedCases.forEach { case ->
            val document = HtmlDocument.parseWithTextOnlySpans(case.html)
            case.assertions(document)
        }
    }
}

private data class CuratedHtml5libCase(
    val source: String,
    val description: String,
    val html: String,
    val assertions: (HtmlDocument<*>) -> Unit,
)

private val curatedCases =
    listOf(
        CuratedHtml5libCase(
            source = "tree-construction/tests1.dat",
            description = "optional p end tags should produce two paragraph nodes",
            html = "<p>One<p>Two",
            assertions = { doc ->
                val paragraphs = doc.descendants("p")
                assertEquals(listOf("One", "Two"), paragraphs.map { it.innerText().trim() }, caseLabel("tests1.dat", "optional p"))
            },
        ),
        CuratedHtml5libCase(
            source = "tree-construction/tests1.dat",
            description = "void br tags should preserve adjacent text runs",
            html = "Line1<br>Line2<br>Line3<br>Line4",
            assertions = { doc ->
                val text = collectText(doc)
                assertTrue(text.contains("Line1"), caseLabel("tests1.dat", "line1 kept"))
                assertTrue(text.contains("Line2"), caseLabel("tests1.dat", "line2 kept"))
                assertTrue(text.contains("Line3"), caseLabel("tests1.dat", "line3 kept"))
                assertTrue(text.contains("Line4"), caseLabel("tests1.dat", "line4 kept"))
                assertEquals(3, doc.descendants("br").size, caseLabel("tests1.dat", "br count"))
            },
        ),
        CuratedHtml5libCase(
            source = "tree-construction/entities01.dat",
            description = "named entities in text should decode to scrapeable text",
            html = "FOO&gt;BAR",
            assertions = { doc ->
                assertTrue(collectText(doc).contains("FOO>BAR"), caseLabel("entities01.dat", "text entity decode"))
            },
        ),
        CuratedHtml5libCase(
            source = "tokenizer/test4.test",
            description = "attribute character references should survive parsing without being dropped",
            html = "<z z='&#x0020; foo'>bar<z>",
            assertions = { doc ->
                val tag = doc.rootTags().firstOrNull { it.name == "z" } ?: doc.findFirstDescendant("z")
                if (tag != null) {
                    assertEquals("bar", tag.innerText(), caseLabel("test4.test", "inner text"))
                    assertEquals("&#x0020; foo", tag.attrString("z"), caseLabel("test4.test", "attribute entity preserved"))
                } else {
                    val unclosed = assertNotNull(findFirstUnclosedTag(doc.children, "z"), caseLabel("test4.test", "z tag present"))
                    assertEquals("&#x0020; foo", unclosed.token.attrs.first().effectiveValue.asString(), caseLabel("test4.test", "attribute entity preserved"))
                }
            },
        ),
        CuratedHtml5libCase(
            source = "tree-construction/scriptdata01.dat",
            description = "script raw text should keep literal less-than content",
            html = "FOO<script>'<'</script>BAR",
            assertions = { doc ->
                val script = assertNotNull(doc.findFirstDescendant("script"), caseLabel("scriptdata01.dat", "script present"))
                val text = collectText(doc)
                assertTrue(script.innerText().contains("'<'"), caseLabel("scriptdata01.dat", "script text"))
                assertTrue(text.contains("FOO"), caseLabel("scriptdata01.dat", "leading text"))
                assertTrue(text.contains("BAR"), caseLabel("scriptdata01.dat", "trailing text"))
            },
        ),
        CuratedHtml5libCase(
            source = "tokenizer/test1.test",
            description = "unfinished comments should still produce comment nodes",
            html = "<!--comment",
            assertions = { doc ->
                val comment = doc.children.singleOrNull() as? HtmlElement.Comment<*>
                assertNotNull(comment, caseLabel("test1.test", "unfinished comment node"))
                assertTrue(comment.token.span.value.contains("comment"), caseLabel("test1.test", "unfinished comment text preserved"))
            },
        ),
        CuratedHtml5libCase(
            source = "tree-construction/tricky01.dat",
            description = "broken formatting elements should not drop content",
            html = "<b><p>Bold </b> Not bold</p>\nAlso not bold.",
            assertions = { doc ->
                val text = collectText(doc)
                assertTrue(text.contains("Bold"), caseLabel("tricky01.dat", "bold text kept"))
                assertTrue(text.contains("Not bold"), caseLabel("tricky01.dat", "plain text kept"))
                assertTrue(text.contains("Also not bold."), caseLabel("tricky01.dat", "trailing text kept"))
                assertNotNull(doc.findFirstDescendant("p"), caseLabel("tricky01.dat", "paragraph still present"))
            },
        ),
        CuratedHtml5libCase(
            source = "tree-construction/tricky01.dat",
            description = "broken dl structure should still surface dt and dd content",
            html = """
                <html>
                <dl>
                <dt><b>Boo
                <dd>Goo?
                </dl>
                </html>
            """.trimIndent(),
            assertions = { doc ->
                val dt = assertNotNull(doc.findFirstDescendant("dt"), caseLabel("tricky01.dat", "dt present"))
                val dd = assertNotNull(doc.findFirstDescendant("dd"), caseLabel("tricky01.dat", "dd present"))
                assertTrue(dt.innerText().contains("Boo"), caseLabel("tricky01.dat", "dt text"))
                assertTrue(dd.innerText().contains("Goo?"), caseLabel("tricky01.dat", "dd text"))
            },
        ),
        CuratedHtml5libCase(
            source = "tree-construction/tests1.dat",
            description = "broken nested anchors should still preserve scrapeable text",
            html = "<a><p>X<a>Y</a>Z</p></a>",
            assertions = { doc ->
                val text = collectText(doc)
                assertTrue(text.contains("X"), caseLabel("tests1.dat", "anchor text x"))
                assertTrue(text.contains("Y"), caseLabel("tests1.dat", "anchor text y"))
                assertTrue(text.contains("Z"), caseLabel("tests1.dat", "anchor text z"))
                assertNotNull(doc.findFirstDescendant("p"), caseLabel("tests1.dat", "paragraph present"))
                assertTrue(doc.descendants("a").isNotEmpty(), caseLabel("tests1.dat", "anchor present"))
            },
        ),
        CuratedHtml5libCase(
            source = "tree-construction/tables01.dat",
            description = "simple malformed table input should still surface cell text",
            html = "<table><td>A</table>B",
            assertions = { doc ->
                val text = collectText(doc)
                assertTrue(text.contains("A"), caseLabel("tables01.dat", "table cell text"))
                assertTrue(text.contains("B"), caseLabel("tables01.dat", "trailing text"))
                assertNotNull(doc.findFirstDescendant("table"), caseLabel("tables01.dat", "table present"))
                assertNotNull(doc.findFirstDescendant("td"), caseLabel("tables01.dat", "td present"))
            },
        ),
    )

private fun caseLabel(source: String, name: String): String = "html5lib curated case from $source: $name"

private fun collectText(document: HtmlDocument<*>): String =
    buildString {
        document.children.forEach { append(collectText(it)) }
    }

private fun collectText(element: HtmlElement<*>): String =
    when (element) {
        is HtmlElement.Text<*> -> element.text
        is HtmlElement.EntityRef<*> -> element.text
        is HtmlElement.Tag<*> -> buildString {
            element.children.forEach { append(collectText(it)) }
        }
        is HtmlElement.UnclosedTag<*> -> ""
        is HtmlElement.UnopenedTag<*> -> ""
        is HtmlElement.Comment<*> -> ""
        is HtmlElement.Declaration<*> -> ""
    }

private fun findFirstUnclosedTag(
    elements: List<HtmlElement<*>>,
    name: String,
): HtmlElement.UnclosedTag<*>? {
    for (element in elements) {
        when (element) {
            is HtmlElement.UnclosedTag<*> -> if (element.token.name.value == name) return element
            is HtmlElement.Tag<*> -> {
                val nested = findFirstUnclosedTag(element.children, name)
                if (nested != null) return nested
            }
            else -> {}
        }
    }
    return null
}
