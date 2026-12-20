package com.folioscan.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class LatexToOmmlConverterTest {

    private fun parseOmmlFragment(fragment: String): Document {
        val wrapped = """
            <root xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math"
                  xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                $fragment
            </root>
        """.trimIndent()
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(wrapped.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun fractionProducesValidOmmlFractionTag() {
        val omml = LatexToOmmlConverter.convertInline("""\frac{a + 1}{b - 2}""")
        val doc = parseOmmlFragment(omml)
        assertEquals(1, doc.getElementsByTagName("m:f").length)
        assertEquals(1, doc.getElementsByTagName("m:num").length)
        assertEquals(1, doc.getElementsByTagName("m:den").length)
        assertTrue(omml.contains("a+1"))
        assertTrue(omml.contains("b-2"))
    }

    @Test
    fun superscriptSubscriptAndCombinedScripts() {
        val sup = LatexToOmmlConverter.convertInline("x^2")
        assertEquals(1, parseOmmlFragment(sup).getElementsByTagName("m:sSup").length)

        val sub = LatexToOmmlConverter.convertInline("x_i")
        assertEquals(1, parseOmmlFragment(sub).getElementsByTagName("m:sSub").length)

        val combined1 = LatexToOmmlConverter.convertInline("x_i^2")
        val combined2 = LatexToOmmlConverter.convertInline("x^2_i")
        assertEquals(1, parseOmmlFragment(combined1).getElementsByTagName("m:sSubSup").length)
        assertEquals(1, parseOmmlFragment(combined2).getElementsByTagName("m:sSubSup").length)
    }

    @Test
    fun radicalsWithAndWithoutDegree() {
        val sqrt = LatexToOmmlConverter.convertInline("""\sqrt{\pi}""")
        val sqrtDoc = parseOmmlFragment(sqrt)
        assertEquals(1, sqrtDoc.getElementsByTagName("m:rad").length)
        assertTrue(sqrt.contains("""<m:degHide m:val="1"/>"""))
        assertTrue(sqrt.contains("π"))

        val cubeRoot = LatexToOmmlConverter.convertInline("""\sqrt[3]{x+1}""")
        val cubeDoc = parseOmmlFragment(cubeRoot)
        assertEquals(1, cubeDoc.getElementsByTagName("m:rad").length)
        assertFalse(cubeRoot.contains("""<m:degHide m:val="1"/>"""))
        assertEquals("3", cubeDoc.getElementsByTagName("m:deg").item(0).textContent.trim())
    }

    @Test
    fun gaussianIntegralProducesOMathParaNaryAndRadical() {
        val omml = LatexToOmmlConverter.convertDisplay("\$\$I = \\int_{-\\infty}^{\\infty} e^{-x^2}\\,dx = \\sqrt{\\pi}\$\$")
        val doc = parseOmmlFragment(omml)
        assertEquals(1, doc.getElementsByTagName("m:oMathPara").length)
        assertEquals(1, doc.getElementsByTagName("m:oMath").length)
        assertEquals(1, doc.getElementsByTagName("m:nary").length)
        assertEquals(1, doc.getElementsByTagName("m:rad").length)
        assertTrue(omml.contains("""<m:chr m:val="∫"/>"""))
        assertTrue(omml.contains("-∞"))
        assertTrue(omml.contains("∞"))
        assertTrue(omml.contains("π"))

        // The trailing `= \sqrt{\pi}` must be outside <m:nary>.
        val naryText = doc.getElementsByTagName("m:nary").item(0).textContent
        assertFalse("Integral body should stop before '='", naryText.contains("="))
    }

    @Test
    fun sumAndProductProduceNaryWithUndOvr() {
        val sum = LatexToOmmlConverter.convertDisplay("""\sum_{i=1}^{n} \frac{1}{i^2}""")
        val sumDoc = parseOmmlFragment(sum)
        assertEquals(1, sumDoc.getElementsByTagName("m:nary").length)
        assertEquals(1, sumDoc.getElementsByTagName("m:f").length)
        assertTrue(sum.contains("""<m:chr m:val="∑"/>"""))
        assertTrue(sum.contains("""<m:limLoc m:val="undOvr"/>"""))

        val prod = LatexToOmmlConverter.convertDisplay("""\prod_{k=1}^{m} (1 + x_k)""")
        val prodDoc = parseOmmlFragment(prod)
        assertEquals(1, prodDoc.getElementsByTagName("m:nary").length)
        assertTrue(prod.contains("""<m:chr m:val="∏"/>"""))
    }

    @Test
    fun delimitersAndSymbolsAreConvertedCleanly() {
        val expr = LatexToOmmlConverter.convertInline(
            """\left(\frac{\alpha + \beta}{\gamma}\right) \Delta \pm \leq \geq \neq \times \cdot \partial \nabla \approx \to \infty \pi""",
        )
        val doc = parseOmmlFragment(expr)
        assertEquals(1, doc.getElementsByTagName("m:d").length)
        assertTrue(expr.contains("""<m:begChr m:val="("/>"""))
        assertTrue(expr.contains("""<m:endChr m:val=")"/>"""))
        val expectedSymbols = listOf("α", "β", "γ", "Δ", "±", "≤", "≥", "≠", "×", "·", "∂", "∇", "≈", "→", "∞", "π")
        for (sym in expectedSymbols) {
            assertTrue("Missing symbol $sym in $expr", expr.contains(sym))
        }
    }

    @Test
    fun xmlEscapingAndFallbackHandleUnknownOrUnclosedInput() {
        val escaped = LatexToOmmlConverter.convertInline("""a < b & c > d""")
        val escapedDoc = parseOmmlFragment(escaped)
        assertEquals("a<b&c>d", escapedDoc.documentElement.textContent.trim())

        val unknown = LatexToOmmlConverter.convertInline("""\unknowncmd{x}""")
        parseOmmlFragment(unknown)
        assertTrue(unknown.contains("""\unknowncmd"""))

        val unclosed = LatexToOmmlConverter.convertInline("""\frac{a + \left(b}{c""")
        parseOmmlFragment(unclosed)
    }

    @Test
    fun normalizeLatexStripsAllStandardDelimiters() {
        assertEquals("x^2", LatexToOmmlConverter.normalizeLatex("  \$x^2\$  "))
        assertEquals("x^2", LatexToOmmlConverter.normalizeLatex("  \$\$x^2\$\$  "))
        assertEquals("x^2", LatexToOmmlConverter.normalizeLatex("""  \[x^2\]  """))
        assertEquals("x^2", LatexToOmmlConverter.normalizeLatex("""  \(x^2\)  """))
    }
}
