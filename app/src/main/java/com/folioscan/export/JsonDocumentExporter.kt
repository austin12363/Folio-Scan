package com.folioscan.export

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Pure-Kotlin structured JSON document exporter using `kotlinx.serialization.json`.
 *
 * Emits pretty-printed JSON containing document metadata and all extracted regions
 * (`index`, `pageIndex`, `type`, `label`, `bbox`, `content`, `confidence`, `verified`).
 */
object JsonDocumentExporter {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /**
     * Serializes [document] into pretty-printed UTF-8 JSON respecting [options].
     */
    fun export(
        document: ExportDocument,
        options: ExportOptions = ExportOptions(format = ExportFormat.JSON),
        exportedAtEpochMs: Long = System.currentTimeMillis(),
    ): String {
        val visibleRegions = document.regions
            .sortedWith(compareBy<ExportRegion> { it.pageIndex }.thenBy { it.index })
            .filterNot { options.stripHeadersFooters && MarkdownAssembler.isLikelyHeaderOrFooter(it) }

        val payload: JsonObject = buildJsonObject {
            put("id", document.id)
            put("title", document.title)
            put("model", document.modelToken)
            put("pageCount", document.pageCount)
            put("exportedAtEpochMs", exportedAtEpochMs)
            put("regions", buildJsonArray {
                for (region in visibleRegions) {
                    add(encodeRegion(region))
                }
            })
        }

        return prettyJson.encodeToString(payload) + "\n"
    }

    private fun encodeRegion(region: ExportRegion): JsonObject = buildJsonObject {
        put("index", region.index)
        put("pageIndex", region.pageIndex)
        put("type", region.type.name)
        put("label", defaultLabel(region))
        val bboxElement = region.bbox?.let { coords ->
            JsonArray(coords.map { JsonPrimitive(it) })
        } ?: JsonNull
        put("bbox", bboxElement)
        put("content", region.content)
        put("confidence", region.confidence)
        put("verified", region.verified)
    }

    private fun defaultLabel(region: ExportRegion): String {
        region.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return when (region.type) {
            ExportRegionType.HEADING -> "Heading ${region.headingLevel.coerceIn(1, 3)}"
            ExportRegionType.PARAGRAPH -> "Paragraph"
            ExportRegionType.TABLE -> "Table"
            ExportRegionType.EQUATION -> if (region.isDisplayEquation) "Equation" else "Inline Equation"
            ExportRegionType.CHART -> "Chart"
            ExportRegionType.SEAL -> "Seal"
            ExportRegionType.FIGURE -> "Figure"
        }
    }
}
