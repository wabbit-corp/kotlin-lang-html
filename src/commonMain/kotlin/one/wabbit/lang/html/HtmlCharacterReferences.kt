package one.wabbit.lang.html

import kotlinx.serialization.Serializable

@Serializable
data class HtmlDecodeResult(
    val text: String,
    val unresolvedReferences: List<String>,
)

/**
 * Resolves one HTML5 named or numeric character reference name (without `&` / `;`), or returns
 * `null` if unknown or outside the valid Unicode scalar range.
 *
 * Applies the WHATWG HTML5 §13.2.5.80 Windows-1252 replacement mapping for numeric C1 control
 * references (`0x80..0x9F`) and encodes supplementary code points (`U+10000..U+10FFFF`) as UTF-16
 * surrogate pairs.
 */
fun decodeHtmlCharacterReference(name: String): String? {
    if (name.isEmpty()) return null
    if (name[0] == '#') {
        val id = name.substring(1)
        val rawCodePoint =
            if (id.startsWith("x") || id.startsWith("X")) {
                val hex = id.substring(1)
                if (
                    hex.isNotEmpty() &&
                        hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
                ) {
                    hex.trimStart('0').ifEmpty { "0" }.toIntOrNull(16)
                } else {
                    null
                }
            } else {
                if (id.isNotEmpty() && id.all { it in '0'..'9' }) {
                    id.trimStart('0').ifEmpty { "0" }.toIntOrNull(10)
                } else {
                    null
                }
            }
        val codePoint = rawCodePoint?.let(::mapHtmlNumericCodePoint) ?: return null
        return if (isValidHtmlScalarCodePoint(codePoint)) encodeHtmlCodePoint(codePoint) else null
    }
    return htmlNamedCharacterReference(name)
}

/**
 * Single-pass WHATWG HTML5 character-reference decoder (never double-decodes: `&amp;lt;` -> `&lt;`).
 *
 * Supports:
 * - All WHATWG HTML5 semicolon-terminated named character references (`&nbsp;` -> `\u00A0`,
 *   `&mdash;`, multi-codepoint entities, etc.).
 * - All 106 WHATWG HTML5 legacy semicolonless named references (e.g. `&copy 2026` -> `© 2026`),
 *   enforcing the WHATWG §13.2.5.73 attribute boundary rule when [inAttribute] is `true` so URLs
 *   like `?a=1&copy=2` are not mangled.
 * - Decimal and hexadecimal numeric character references including supplementary UTF-16 surrogate
 *   pairs (`&#x1F600;`) and WHATWG C1 control replacements (`&#128;` -> `€`).
 * - Unrecognized or invalid semicolon-terminated references stay literal in
 *   [HtmlDecodeResult.text] and are recorded verbatim in [HtmlDecodeResult.unresolvedReferences].
 */
fun decodeHtmlCharacterReferences(
    raw: String,
    inAttribute: Boolean = false,
): HtmlDecodeResult {
    if (raw.isEmpty() || '&' !in raw) {
        return HtmlDecodeResult(text = raw, unresolvedReferences = emptyList())
    }

    val sb = StringBuilder(raw.length)
    var unresolved: MutableList<String>? = null
    var i = 0
    val len = raw.length

    while (i < len) {
        val ch = raw[i]
        if (ch != '&') {
            sb.append(ch)
            i++
            continue
        }

        val nextIndex = i + 1
        if (nextIndex >= len) {
            sb.append('&')
            i++
            continue
        }

        if (raw[nextIndex] == '#') {
            var j = nextIndex + 1
            while (
                j < len &&
                    raw[j] != ';' &&
                    raw[j] != '&' &&
                    raw[j] != '<' &&
                    !raw[j].isHtmlRefWhitespace()
            ) {
                j++
            }
            if (j < len && raw[j] == ';' && j > nextIndex + 1) {
                val refName = raw.substring(nextIndex, j)
                val decoded = decodeHtmlCharacterReference(refName)
                if (decoded != null) {
                    sb.append(decoded)
                } else {
                    val literal = raw.substring(i, j + 1)
                    sb.append(literal)
                    if (unresolved == null) unresolved = mutableListOf()
                    unresolved.add(literal)
                }
                i = j + 1
                continue
            }
            sb.append('&')
            i++
            continue
        }

        if (raw[nextIndex].isAsciiLetter()) {
            var j = nextIndex + 1
            while (j < len && raw[j].isAsciiAlphaNum()) {
                j++
            }
            val nameLen = j - nextIndex

            if (j < len && raw[j] == ';') {
                val name = raw.substring(nextIndex, j)
                val exact =
                    if (nameLen <= MAX_HTML_NAMED_ENTITY_LENGTH) {
                        htmlNamedCharacterReference(name)
                    } else {
                        null
                    }
                if (exact != null) {
                    sb.append(exact)
                    i = j + 1
                    continue
                }

                if (!inAttribute) {
                    val legacyMatch = matchLongestLegacyEntity(raw, nextIndex, nameLen)
                    if (legacyMatch != null) {
                        sb.append(legacyMatch.second)
                        i = nextIndex + legacyMatch.first
                        continue
                    }
                }

                val literal = raw.substring(i, j + 1)
                sb.append(literal)
                if (unresolved == null) unresolved = mutableListOf()
                unresolved.add(literal)
                i = j + 1
                continue
            }

            // Semicolonless candidate: try longest legacy match (max 6 chars).
            val legacyMatch = matchLongestLegacyEntity(raw, nextIndex, nameLen)
            if (legacyMatch != null) {
                val matchLen = legacyMatch.first
                val afterIndex = nextIndex + matchLen
                val blockedByAttributeRule =
                    inAttribute &&
                        afterIndex < len &&
                        (raw[afterIndex] == '=' || raw[afterIndex].isAsciiAlphaNum())
                if (!blockedByAttributeRule) {
                    sb.append(legacyMatch.second)
                    i = afterIndex
                    continue
                }
            }
        }

        sb.append('&')
        i++
    }

    return HtmlDecodeResult(
        text = sb.toString(),
        unresolvedReferences = unresolved ?: emptyList(),
    )
}

private const val MAX_HTML_NAMED_ENTITY_LENGTH = 31
private const val MAX_HTML_LEGACY_ENTITY_LENGTH = 6

private fun matchLongestLegacyEntity(
    raw: String,
    nameStart: Int,
    availableLen: Int,
): Pair<Int, String>? {
    val maxLen = minOf(MAX_HTML_LEGACY_ENTITY_LENGTH, availableLen)
    for (candidateLen in maxLen downTo 2) {
        val candidate = raw.substring(nameStart, nameStart + candidateLen)
        val decoded = htmlLegacySemicolonlessCharacterReference(candidate)
        if (decoded != null) {
            return candidateLen to decoded
        }
    }
    return null
}

private fun Char.isHtmlRefWhitespace(): Boolean =
    this == ' ' || this == '\t' || this == '\r' || this == '\n'

private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

private fun Char.isAsciiAlphaNum(): Boolean = isAsciiLetter() || this in '0'..'9'

private fun mapHtmlNumericCodePoint(codePoint: Int): Int =
    when (codePoint) {
        0x80 -> 0x20AC
        0x82 -> 0x201A
        0x83 -> 0x0192
        0x84 -> 0x201E
        0x85 -> 0x2026
        0x86 -> 0x2020
        0x87 -> 0x2021
        0x88 -> 0x02C6
        0x89 -> 0x2030
        0x8A -> 0x0160
        0x8B -> 0x2039
        0x8C -> 0x0152
        0x8E -> 0x017D
        0x91 -> 0x2018
        0x92 -> 0x2019
        0x93 -> 0x201C
        0x94 -> 0x201D
        0x95 -> 0x2022
        0x96 -> 0x2013
        0x97 -> 0x2014
        0x98 -> 0x02DC
        0x99 -> 0x2122
        0x9A -> 0x0161
        0x9B -> 0x203A
        0x9C -> 0x0153
        0x9E -> 0x017E
        0x9F -> 0x0178
        else -> codePoint
    }

private fun isValidHtmlScalarCodePoint(codePoint: Int): Boolean =
    codePoint in 1..0x10FFFF && codePoint !in 0xD800..0xDFFF

private fun encodeHtmlCodePoint(codePoint: Int): String =
    if (codePoint <= 0xFFFF) {
        codePoint.toChar().toString()
    } else {
        val offset = codePoint - 0x10000
        val high = ((offset ushr 10) + 0xD800).toChar()
        val low = ((offset and 0x3FF) + 0xDC00).toChar()
        charArrayOf(high, low).concatToString()
    }
