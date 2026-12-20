package com.folioscan.update

/**
 * Semantic version comparator supporting optional leading `v`/`V`, build metadata (`+...`),
 * multi-segment numeric cores (`1.2.0` vs `1.2`), and prerelease precedence (`1.0.0-beta.1 < 1.0.0`).
 */
object SemVerComparator {

    private data class ParsedVersion(
        val core: List<Int>,
        val prerelease: List<String>,
    )

    /**
     * Strips leading `v`/`V` and surrounding whitespace from a release tag or version string.
     */
    fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V").trim()
    }

    /**
     * Returns `true` if [remote] represents a strictly newer version than [local].
     */
    fun isNewer(remote: String, local: String): Boolean {
        return compare(remote, local) > 0
    }

    /**
     * Compares two version strings following SemVer 2.0.0 precedence.
     *
     * Returns positive if [a] > [b], negative if [a] < [b], or `0` if equivalent.
     */
    fun compare(a: String, b: String): Int {
        val va = parse(a)
        val vb = parse(b)

        val maxCore = maxOf(va.core.size, vb.core.size)
        for (i in 0 until maxCore) {
            val partA = va.core.getOrElse(i) { 0 }
            val partB = vb.core.getOrElse(i) { 0 }
            if (partA != partB) return partA.compareTo(partB)
        }

        // Core versions are equal; release (no prerelease) > prerelease.
        if (va.prerelease.isEmpty() && vb.prerelease.isEmpty()) return 0
        if (va.prerelease.isEmpty()) return 1
        if (vb.prerelease.isEmpty()) return -1

        val maxPre = maxOf(va.prerelease.size, vb.prerelease.size)
        for (i in 0 until maxPre) {
            val idA = va.prerelease.getOrNull(i) ?: return -1
            val idB = vb.prerelease.getOrNull(i) ?: return 1
            if (idA == idB) continue

            val numA = idA.toIntOrNull()
            val numB = idB.toIntOrNull()
            return when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> -1 // numeric identifiers have lower precedence than alphanumeric
                numB != null -> 1
                else -> idA.compareTo(idB)
            }
        }
        return 0
    }

    private fun parse(raw: String): ParsedVersion {
        val cleaned = normalizeVersion(raw).substringBefore('+')
        val dashIdx = cleaned.indexOf('-')
        val coreStr = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
        val preStr = if (dashIdx >= 0) cleaned.substring(dashIdx + 1) else ""

        val core = coreStr
            .split('.')
            .filter { it.isNotEmpty() }
            .map { segment ->
                val digits = segment.takeWhile { it.isDigit() }
                digits.toIntOrNull() ?: 0
            }
            .ifEmpty { listOf(0) }

        val prerelease = if (preStr.isBlank()) {
            emptyList()
        } else {
            preStr.split('.').filter { it.isNotEmpty() }
        }

        return ParsedVersion(core = core, prerelease = prerelease)
    }
}
