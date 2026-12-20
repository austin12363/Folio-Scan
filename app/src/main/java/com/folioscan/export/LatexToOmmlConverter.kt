package com.folioscan.export

/**
 * Pure-Kotlin, offline recursive-descent LaTeX to Microsoft Word OMML converter.
 *
 * Produces well-formed `<m:oMath>` (inline) and `<m:oMathPara>` (display) XML fragments
 * compatible with Microsoft Word and LibreOffice Writer without external dependencies.
 */
object LatexToOmmlConverter {

    private val GREEK_AND_SYMBOLS: Map<String, String> = mapOf(
        // Greek lowercase
        "alpha" to "α",
        "beta" to "β",
        "gamma" to "γ",
        "delta" to "δ",
        "epsilon" to "ε",
        "varepsilon" to "ε",
        "zeta" to "ζ",
        "eta" to "η",
        "theta" to "θ",
        "vartheta" to "ϑ",
        "iota" to "ι",
        "kappa" to "κ",
        "lambda" to "λ",
        "mu" to "μ",
        "nu" to "ν",
        "xi" to "ξ",
        "pi" to "π",
        "varpi" to "ϖ",
        "rho" to "ρ",
        "varrho" to "ϱ",
        "sigma" to "σ",
        "varsigma" to "ς",
        "tau" to "τ",
        "upsilon" to "υ",
        "phi" to "φ",
        "varphi" to "ϕ",
        "chi" to "χ",
        "psi" to "ψ",
        "omega" to "ω",
        // Greek uppercase
        "Gamma" to "Γ",
        "Delta" to "Δ",
        "Theta" to "Θ",
        "Lambda" to "Λ",
        "Xi" to "Ξ",
        "Pi" to "Π",
        "Sigma" to "Σ",
        "Upsilon" to "Υ",
        "Phi" to "Φ",
        "Psi" to "Ψ",
        "Omega" to "Ω",
        // Math & relation symbols
        "infty" to "∞",
        "pm" to "±",
        "mp" to "∓",
        "leq" to "≤",
        "le" to "≤",
        "geq" to "≥",
        "ge" to "≥",
        "neq" to "≠",
        "ne" to "≠",
        "times" to "×",
        "cdot" to "·",
        "div" to "÷",
        "partial" to "∂",
        "nabla" to "∇",
        "approx" to "≈",
        "equiv" to "≡",
        "propto" to "∝",
        "sim" to "∼",
        "simeq" to "≃",
        "cong" to "≅",
        "to" to "→",
        "rightarrow" to "→",
        "leftarrow" to "←",
        "leftrightarrow" to "↔",
        "Rightarrow" to "⇒",
        "Leftarrow" to "⇐",
        "Leftrightarrow" to "⇔",
        "mapsto" to "↦",
        "in" to "∈",
        "notin" to "∉",
        "subset" to "⊂",
        "subseteq" to "⊆",
        "supset" to "⊃",
        "supseteq" to "⊇",
        "cup" to "∪",
        "cap" to "∩",
        "emptyset" to "∅",
        "varnothing" to "∅",
        "forall" to "∀",
        "exists" to "∃",
        "neg" to "¬",
        "land" to "∧",
        "lor" to "∨",
        "perp" to "⊥",
        "parallel" to "∥",
        "angle" to "∠",
        "circ" to "∘",
        "degree" to "°",
        "prime" to "′",
        "ldots" to "…",
        "dots" to "…",
        "cdots" to "⋯",
        "vdots" to "⋮",
        "ddots" to "⋱",
        "langle" to "⟨",
        "rangle" to "⟩",
        "lfloor" to "⌊",
        "rfloor" to "⌋",
        "lceil" to "⌈",
        "rceil" to "⌉",
        "vert" to "|",
        "Vert" to "‖",
        "hbar" to "ℏ",
        "ell" to "ℓ",
        "Re" to "ℜ",
        "Im" to "ℑ",
        "aleph" to "ℵ",
        "setminus" to "∖",
        "oplus" to "⊕",
        "otimes" to "⊗",
        "star" to "⋆",
        "bullet" to "•",
    )

    private data class NarySpec(val char: String, val limLoc: String)

    private val NARY_OPERATORS: Map<String, NarySpec> = mapOf(
        "int" to NarySpec("∫", "subSup"),
        "iint" to NarySpec("∬", "subSup"),
        "iiint" to NarySpec("∭", "subSup"),
        "oint" to NarySpec("∮", "subSup"),
        "sum" to NarySpec("∑", "undOvr"),
        "prod" to NarySpec("∏", "undOvr"),
        "coprod" to NarySpec("∐", "undOvr"),
        "bigcup" to NarySpec("⋃", "undOvr"),
        "bigcap" to NarySpec("⋂", "undOvr"),
    )

    private val RELATION_COMMANDS: Set<String> = setOf(
        "leq", "le", "geq", "ge", "neq", "ne", "approx", "equiv", "propto",
        "sim", "simeq", "cong", "to", "rightarrow", "leftarrow", "leftrightarrow",
        "Rightarrow", "Leftarrow", "Leftrightarrow", "mapsto",
    )

    private val FRACTION_COMMANDS: Set<String> = setOf("frac", "dfrac", "tfrac", "cfrac")

    private val TEXT_COMMANDS: Set<String> = setOf(
        "text", "textrm", "textup", "mathrm", "operatorname", "mathbf", "mathit", "mathsf", "mathtt",
    )

    private val SPACE_COMMANDS: Map<String, String> = mapOf(
        "," to " ",
        ";" to " ",
        ":" to " ",
        " " to " ",
        "quad" to "  ",
        "qquad" to "    ",
        "!" to "",
    )

    private val ESCAPED_LITERALS: Map<String, String> = mapOf(
        "{" to "{",
        "}" to "}",
        "%" to "%",
        "&" to "&",
        "$" to "$",
        "_" to "_",
        "#" to "#",
        "\\" to " ",
    )

    /**
     * Strips surrounding LaTeX math delimiters (`$$...$$`, `$...$`, `\[...\]`, `\(...\)`)
     * and normalizes outer whitespace.
     */
    fun normalizeLatex(raw: String): String {
        var s = raw.trim()
        when {
            s.length >= 4 && s.startsWith("$$") && s.endsWith("$$") -> {
                s = s.substring(2, s.length - 2).trim()
            }
            s.length >= 4 && s.startsWith("\\[") && s.endsWith("\\]") -> {
                s = s.substring(2, s.length - 2).trim()
            }
            s.length >= 4 && s.startsWith("\\(") && s.endsWith("\\)") -> {
                s = s.substring(2, s.length - 2).trim()
            }
            s.length >= 2 && s.startsWith("$") && s.endsWith("$") -> {
                s = s.substring(1, s.length - 1).trim()
            }
        }
        return s
    }

    /**
     * Converts a LaTeX expression to inline OMML (`<m:oMath>...</m:oMath>`).
     */
    fun convertInline(latex: String): String {
        val normalized = normalizeLatex(latex)
        val node = if (normalized.isEmpty()) {
            MathNode.Empty
        } else {
            Parser(normalized).parseSequence(stopAtRight = false, stopAtRelation = false)
        }
        return buildString {
            append("<m:oMath>")
            renderNode(node, this)
            append("</m:oMath>")
        }
    }

    /**
     * Converts a LaTeX expression to display OMML (`<m:oMathPara>...</m:oMathPara>`).
     */
    fun convertDisplay(latex: String): String {
        return buildString {
            append("<m:oMathPara>")
            append("<m:oMathParaPr><m:jc m:val=\"center\"/></m:oMathParaPr>")
            append(convertInline(latex))
            append("</m:oMathPara>")
        }
    }

    /**
     * Convenience wrapper selecting [convertDisplay] or [convertInline].
     */
    fun convert(latex: String, display: Boolean): String {
        return if (display) convertDisplay(latex) else convertInline(latex)
    }

    // -----------------------------------------------------------------------
    // AST
    // -----------------------------------------------------------------------

    private sealed class MathNode {
        data object Empty : MathNode()
        data class Run(val text: String, val normalText: Boolean = false, val bold: Boolean = false) : MathNode()
        data class Seq(val items: List<MathNode>) : MathNode()
        data class Fraction(val num: MathNode, val den: MathNode) : MathNode()
        data class Subscript(val base: MathNode, val sub: MathNode) : MathNode()
        data class Superscript(val base: MathNode, val sup: MathNode) : MathNode()
        data class SubSup(val base: MathNode, val sub: MathNode, val sup: MathNode) : MathNode()
        data class Radical(val degree: MathNode?, val body: MathNode) : MathNode()
        data class Nary(
            val operatorChar: String,
            val limLoc: String,
            val sub: MathNode?,
            val sup: MathNode?,
            val body: MathNode,
        ) : MathNode()
        data class Delimiter(val open: String, val close: String, val body: MathNode) : MathNode()
    }

    // -----------------------------------------------------------------------
    // Recursive-descent parser
    // -----------------------------------------------------------------------

    private class Parser(private val input: String) {
        private var pos = 0

        private fun hasMore(): Boolean = pos < input.length
        private fun peek(): Char = input[pos]

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) {
                pos++
            }
        }

        private fun readCommandName(): String {
            // Assumes input[pos] == '\\'
            pos++
            if (pos >= input.length) return ""
            val first = input[pos]
            if (!first.isLetter()) {
                pos++
                return first.toString()
            }
            val start = pos
            while (pos < input.length && input[pos].isLetter()) {
                pos++
            }
            return input.substring(start, pos)
        }

        private fun peekCommandName(): String? {
            if (pos >= input.length || input[pos] != '\\') return null
            var i = pos + 1
            if (i >= input.length) return ""
            if (!input[i].isLetter()) return input[i].toString()
            val start = i
            while (i < input.length && input[i].isLetter()) {
                i++
            }
            return input.substring(start, i)
        }

        private fun isRelationAhead(): Boolean {
            if (!hasMore()) return false
            val ch = peek()
            if (ch == '=' || ch == '<' || ch == '>') return true
            val cmd = peekCommandName()
            return cmd != null && cmd in RELATION_COMMANDS
        }

        fun parseSequence(
            stopAtBrace: Boolean = false,
            stopAtBracket: Boolean = false,
            stopAtRight: Boolean = false,
            stopAtRelation: Boolean = false,
        ): MathNode {
            val items = mutableListOf<MathNode>()
            while (hasMore()) {
                skipWhitespace()
                if (!hasMore()) break
                val ch = peek()
                if (stopAtBrace && ch == '}') break
                if (stopAtBracket && ch == ']') break
                if (stopAtRight && peekCommandName() == "right") break
                if (stopAtRelation && isRelationAhead()) break

                val atom = parseScriptedAtom() ?: break
                appendCoalesced(items, atom)
            }
            return when (items.size) {
                0 -> MathNode.Empty
                1 -> items[0]
                else -> MathNode.Seq(items)
            }
        }

        private fun appendCoalesced(items: MutableList<MathNode>, node: MathNode) {
            if (node is MathNode.Empty) return
            if (node is MathNode.Run && items.isNotEmpty()) {
                val prev = items.last()
                if (prev is MathNode.Run &&
                    prev.normalText == node.normalText &&
                    prev.bold == node.bold
                ) {
                    items[items.lastIndex] = prev.copy(text = prev.text + node.text)
                    return
                }
            }
            items.add(node)
        }

        private fun parseScriptedAtom(): MathNode? {
            skipWhitespace()
            if (!hasMore()) return null

            val base = parsePrimary() ?: return null
            // N-ary operators already consume their own _ and ^ limits.
            if (base is MathNode.Nary) return base

            var sub: MathNode? = null
            var sup: MathNode? = null

            while (true) {
                skipWhitespace()
                if (!hasMore()) break
                when (peek()) {
                    '_' -> {
                        pos++
                        val parsedSub = parseRequiredArgument()
                        sub = if (sub == null) parsedSub else MathNode.Seq(listOf(sub, parsedSub))
                    }
                    '^' -> {
                        pos++
                        val parsedSup = parseRequiredArgument()
                        sup = if (sup == null) parsedSup else MathNode.Seq(listOf(sup, parsedSup))
                    }
                    else -> break
                }
            }

            return when {
                sub != null && sup != null -> MathNode.SubSup(base, sub, sup)
                sub != null -> MathNode.Subscript(base, sub)
                sup != null -> MathNode.Superscript(base, sup)
                else -> base
            }
        }

        private fun parseRequiredArgument(): MathNode {
            skipWhitespace()
            if (!hasMore()) return MathNode.Empty
            return if (peek() == '{') {
                pos++ // consume '{'
                val inner = parseSequence(stopAtBrace = true)
                if (hasMore() && peek() == '}') pos++
                inner
            } else {
                parsePrimary() ?: MathNode.Empty
            }
        }

        private fun parseOptionalBracketArg(): MathNode? {
            skipWhitespace()
            if (!hasMore() || peek() != '[') return null
            pos++ // consume '['
            val inner = parseSequence(stopAtBracket = true)
            if (hasMore() && peek() == ']') pos++
            return inner
        }

        private fun readRawBracedText(): String {
            skipWhitespace()
            if (!hasMore()) return ""
            if (peek() != '{') {
                return if (peek() == '\\') {
                    val cmd = readCommandName()
                    GREEK_AND_SYMBOLS[cmd] ?: ESCAPED_LITERALS[cmd] ?: SPACE_COMMANDS[cmd] ?: "\\$cmd"
                } else {
                    input[pos++].toString()
                }
            }
            pos++ // consume '{'
            var depth = 1
            val sb = StringBuilder()
            while (hasMore() && depth > 0) {
                val c = input[pos++]
                when (c) {
                    '{' -> {
                        depth++
                        sb.append(c)
                    }
                    '}' -> {
                        depth--
                        if (depth > 0) sb.append(c)
                    }
                    '\\' -> {
                        if (hasMore()) {
                            val next = input[pos]
                            if (next in charArrayOf('{', '}', '%', '&', '$', '_', '#')) {
                                sb.append(next)
                                pos++
                            } else {
                                sb.append('\\')
                            }
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseDelimiterChar(): String {
            skipWhitespace()
            if (!hasMore()) return ""
            return when (val ch = peek()) {
                '.' -> {
                    pos++
                    ""
                }
                '\\' -> {
                    val cmd = readCommandName()
                    when (cmd) {
                        "{" -> "{"
                        "}" -> "}"
                        "langle" -> "⟨"
                        "rangle" -> "⟩"
                        "lfloor" -> "⌊"
                        "rfloor" -> "⌋"
                        "lceil" -> "⌈"
                        "rceil" -> "⌉"
                        "vert", "|" -> "|"
                        "Vert" -> "‖"
                        else -> GREEK_AND_SYMBOLS[cmd] ?: ESCAPED_LITERALS[cmd] ?: ""
                    }
                }
                else -> {
                    pos++
                    ch.toString()
                }
            }
        }

        private fun parsePrimary(): MathNode? {
            skipWhitespace()
            if (!hasMore()) return null
            val ch = peek()
            return when (ch) {
                '{' -> {
                    pos++
                    val inner = parseSequence(stopAtBrace = true)
                    if (hasMore() && peek() == '}') pos++
                    inner
                }
                '}' -> null
                '\\' -> parseCommand()
                '^', '_' -> {
                    // Leading script with empty base (graceful fallback)
                    MathNode.Empty
                }
                else -> {
                    pos++
                    MathNode.Run(ch.toString())
                }
            }
        }

        private fun parseCommand(): MathNode {
            val cmd = readCommandName()
            if (cmd.isEmpty()) return MathNode.Empty

            if (cmd in FRACTION_COMMANDS) {
                val num = parseRequiredArgument()
                val den = parseRequiredArgument()
                return MathNode.Fraction(num, den)
            }

            if (cmd == "sqrt") {
                val degree = parseOptionalBracketArg()
                val body = parseRequiredArgument()
                return MathNode.Radical(degree, body)
            }

            val nary = NARY_OPERATORS[cmd]
            if (nary != null) {
                var sub: MathNode? = null
                var sup: MathNode? = null
                while (true) {
                    skipWhitespace()
                    if (!hasMore()) break
                    when (peek()) {
                        '_' -> {
                            pos++
                            sub = parseRequiredArgument()
                        }
                        '^' -> {
                            pos++
                            sup = parseRequiredArgument()
                        }
                        else -> break
                    }
                }
                val body = parseSequence(
                    stopAtBrace = true,
                    stopAtBracket = false,
                    stopAtRight = true,
                    stopAtRelation = true,
                )
                return MathNode.Nary(
                    operatorChar = nary.char,
                    limLoc = nary.limLoc,
                    sub = sub,
                    sup = sup,
                    body = body,
                )
            }

            if (cmd == "left") {
                val open = parseDelimiterChar()
                val inner = parseSequence(stopAtBrace = false, stopAtBracket = false, stopAtRight = true)
                var close = ""
                if (peekCommandName() == "right") {
                    readCommandName() // consume \right
                    close = parseDelimiterChar()
                }
                return MathNode.Delimiter(open, close, inner)
            }

            if (cmd == "right") {
                // Unmatched \right — consume its delimiter harmlessly.
                parseDelimiterChar()
                return MathNode.Empty
            }

            if (cmd in TEXT_COMMANDS) {
                val text = readRawBracedText()
                return if (text.isEmpty()) {
                    MathNode.Empty
                } else {
                    MathNode.Run(
                        text = text,
                        normalText = cmd != "mathit",
                        bold = cmd == "mathbf",
                    )
                }
            }

            if (cmd == "limits" || cmd == "nolimits" || cmd == "displaystyle" || cmd == "textstyle") {
                return MathNode.Empty
            }

            SPACE_COMMANDS[cmd]?.let { space ->
                return if (space.isEmpty()) MathNode.Empty else MathNode.Run(space)
            }

            ESCAPED_LITERALS[cmd]?.let { literal ->
                return MathNode.Run(literal)
            }

            GREEK_AND_SYMBOLS[cmd]?.let { symbol ->
                return MathNode.Run(symbol)
            }

            // Fallback: emit unknown command as plain escaped text without crashing.
            return MathNode.Run("\\$cmd")
        }
    }

    // -----------------------------------------------------------------------
    // OMML XML emitter
    // -----------------------------------------------------------------------

    private fun renderNode(node: MathNode, out: StringBuilder) {
        when (node) {
            is MathNode.Empty -> Unit
            is MathNode.Run -> {
                if (node.text.isEmpty()) return
                out.append("<m:r>")
                if (node.normalText || node.bold) {
                    out.append("<m:rPr>")
                    if (node.normalText) out.append("<m:nor/>")
                    if (node.bold) out.append("<m:sty m:val=\"b\"/>")
                    out.append("</m:rPr>")
                }
                val needsPreserve = node.text.first().isWhitespace() ||
                    node.text.last().isWhitespace() ||
                    node.text.contains("  ")
                if (needsPreserve) {
                    out.append("<m:t xml:space=\"preserve\">")
                } else {
                    out.append("<m:t>")
                }
                out.append(xmlEscape(node.text))
                out.append("</m:t></m:r>")
            }
            is MathNode.Seq -> {
                for (item in node.items) {
                    renderNode(item, out)
                }
            }
            is MathNode.Fraction -> {
                out.append("<m:f>")
                out.append("<m:num>")
                renderNode(node.num, out)
                out.append("</m:num>")
                out.append("<m:den>")
                renderNode(node.den, out)
                out.append("</m:den>")
                out.append("</m:f>")
            }
            is MathNode.Subscript -> {
                out.append("<m:sSub>")
                out.append("<m:e>")
                renderNode(node.base, out)
                out.append("</m:e>")
                out.append("<m:sub>")
                renderNode(node.sub, out)
                out.append("</m:sub>")
                out.append("</m:sSub>")
            }
            is MathNode.Superscript -> {
                out.append("<m:sSup>")
                out.append("<m:e>")
                renderNode(node.base, out)
                out.append("</m:e>")
                out.append("<m:sup>")
                renderNode(node.sup, out)
                out.append("</m:sup>")
                out.append("</m:sSup>")
            }
            is MathNode.SubSup -> {
                out.append("<m:sSubSup>")
                out.append("<m:e>")
                renderNode(node.base, out)
                out.append("</m:e>")
                out.append("<m:sub>")
                renderNode(node.sub, out)
                out.append("</m:sub>")
                out.append("<m:sup>")
                renderNode(node.sup, out)
                out.append("</m:sup>")
                out.append("</m:sSubSup>")
            }
            is MathNode.Radical -> {
                out.append("<m:rad>")
                if (node.degree == null || node.degree is MathNode.Empty) {
                    out.append("<m:radPr><m:degHide m:val=\"1\"/></m:radPr>")
                    out.append("<m:deg/>")
                } else {
                    out.append("<m:deg>")
                    renderNode(node.degree, out)
                    out.append("</m:deg>")
                }
                out.append("<m:e>")
                renderNode(node.body, out)
                out.append("</m:e>")
                out.append("</m:rad>")
            }
            is MathNode.Nary -> {
                val hideSub = node.sub == null || node.sub is MathNode.Empty
                val hideSup = node.sup == null || node.sup is MathNode.Empty
                out.append("<m:nary>")
                out.append("<m:naryPr>")
                out.append("<m:chr m:val=\"")
                out.append(xmlEscape(node.operatorChar))
                out.append("\"/>")
                out.append("<m:limLoc m:val=\"")
                out.append(node.limLoc)
                out.append("\"/>")
                if (hideSub) out.append("<m:subHide m:val=\"1\"/>")
                if (hideSup) out.append("<m:supHide m:val=\"1\"/>")
                out.append("</m:naryPr>")
                if (hideSub) {
                    out.append("<m:sub/>")
                } else {
                    out.append("<m:sub>")
                    renderNode(node.sub!!, out)
                    out.append("</m:sub>")
                }
                if (hideSup) {
                    out.append("<m:sup/>")
                } else {
                    out.append("<m:sup>")
                    renderNode(node.sup!!, out)
                    out.append("</m:sup>")
                }
                out.append("<m:e>")
                renderNode(node.body, out)
                out.append("</m:e>")
                out.append("</m:nary>")
            }
            is MathNode.Delimiter -> {
                out.append("<m:d>")
                out.append("<m:dPr>")
                out.append("<m:begChr m:val=\"")
                out.append(xmlEscape(node.open))
                out.append("\"/>")
                out.append("<m:endChr m:val=\"")
                out.append(xmlEscape(node.close))
                out.append("\"/>")
                out.append("</m:dPr>")
                out.append("<m:e>")
                renderNode(node.body, out)
                out.append("</m:e>")
                out.append("</m:d>")
            }
        }
    }
}
