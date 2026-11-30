package com.example.data.apk

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ManifestIconRefs(
    val packageName: String?,
    val iconResId: Int?,
    val roundIconResId: Int?,
    val activityIconResIds: List<Int> = emptyList(),
    val activityRoundIconResIds: List<Int> = emptyList()
)

data class AdaptiveIconRefs(
    val isAdaptiveIconXml: Boolean,
    val foregroundResId: Int?,
    val backgroundResId: Int?,
    val monochromeResId: Int?
)

data class NestedXmlIconInfo(
    val rootTag: String?,
    val drawableResIds: List<Int>
)

/**
 * Pure-Kotlin read-only parser for compiled Android Binary XML (AXML).
 * Reads AndroidManifest.xml, adaptive-icon XMLs, and layer-list/bitmap XMLs without modifying them.
 */
object AxmlManifestParser {

    private const val CHUNK_AXML_FILE = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_XML_START_TAG = 0x0102

    private const val ATTR_TYPE_REFERENCE = 0x01
    private const val ATTR_TYPE_STRING = 0x03

    fun parseManifestIconRefs(axmlBytes: ByteArray): ManifestIconRefs? {
        val tags = parseStartTags(axmlBytes) ?: return null
        var packageName: String? = null
        var iconResId: Int? = null
        var roundIconResId: Int? = null
        val activityIcons = linkedSetOf<Int>()
        val activityRoundIcons = linkedSetOf<Int>()

        for (tag in tags) {
            when (tag.name) {
                "manifest" -> {
                    packageName = tag.attributes.firstOrNull { it.name == "package" }?.stringValue
                }
                "application" -> {
                    for (attr in tag.attributes) {
                        if (attr.name == "icon" && attr.valueType == ATTR_TYPE_REFERENCE && attr.intValue != 0) {
                            iconResId = attr.intValue
                        } else if (attr.name == "roundIcon" && attr.valueType == ATTR_TYPE_REFERENCE && attr.intValue != 0) {
                            roundIconResId = attr.intValue
                        }
                    }
                }
                "activity", "activity-alias" -> {
                    for (attr in tag.attributes) {
                        if (attr.name == "icon" && attr.valueType == ATTR_TYPE_REFERENCE && attr.intValue != 0) {
                            activityIcons.add(attr.intValue)
                        } else if (attr.name == "roundIcon" && attr.valueType == ATTR_TYPE_REFERENCE && attr.intValue != 0) {
                            activityRoundIcons.add(attr.intValue)
                        }
                    }
                }
            }
        }
        return ManifestIconRefs(
            packageName = packageName,
            iconResId = iconResId,
            roundIconResId = roundIconResId,
            activityIconResIds = activityIcons.toList(),
            activityRoundIconResIds = activityRoundIcons.toList()
        )
    }

    fun parseAdaptiveIconXml(axmlBytes: ByteArray): AdaptiveIconRefs? {
        val tags = parseStartTags(axmlBytes) ?: return null
        val hasRoot = tags.firstOrNull()?.name == "adaptive-icon"
        if (!hasRoot) {
            return AdaptiveIconRefs(
                isAdaptiveIconXml = false,
                foregroundResId = null,
                backgroundResId = null,
                monochromeResId = null
            )
        }

        var fg: Int? = null
        var bg: Int? = null
        var mono: Int? = null

        for (tag in tags) {
            val drawableId = tag.attributes.firstOrNull {
                it.name == "drawable" && it.valueType == ATTR_TYPE_REFERENCE && it.intValue != 0
            }?.intValue
            when (tag.name) {
                "foreground" -> if (fg == null) fg = drawableId
                "background" -> if (bg == null) bg = drawableId
                "monochrome" -> if (mono == null) mono = drawableId
            }
        }

        return AdaptiveIconRefs(
            isAdaptiveIconXml = true,
            foregroundResId = fg,
            backgroundResId = bg,
            monochromeResId = mono
        )
    }

    fun parseNestedIconXml(axmlBytes: ByteArray): NestedXmlIconInfo? {
        val tags = parseStartTags(axmlBytes) ?: return null
        val rootTag = tags.firstOrNull()?.name
        val resIds = mutableListOf<Int>()
        for (tag in tags) {
            for (attr in tag.attributes) {
                if ((attr.name == "drawable" || attr.name == "src") &&
                    attr.valueType == ATTR_TYPE_REFERENCE &&
                    attr.intValue != 0
                ) {
                    resIds.add(attr.intValue)
                }
            }
        }
        return NestedXmlIconInfo(rootTag = rootTag, drawableResIds = resIds.distinct())
    }

    private data class ParsedAttribute(
        val name: String,
        val valueType: Int,
        val intValue: Int,
        val stringValue: String?
    )

    private data class ParsedStartTag(
        val name: String,
        val attributes: List<ParsedAttribute>
    )

    private fun parseStartTags(axmlBytes: ByteArray): List<ParsedStartTag>? {
        if (axmlBytes.size < 8) return null
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.short.toInt() and 0xFFFF
        val headerSize = buf.short.toInt() and 0xFFFF
        val fileSize = buf.int
        if (fileType != CHUNK_AXML_FILE || fileSize > axmlBytes.size) return null

        var offset = headerSize
        var stringPool: List<String> = emptyList()
        val tags = mutableListOf<ParsedStartTag>()

        while (offset + 8 <= axmlBytes.size) {
            buf.position(offset)
            val chunkType = buf.short.toInt() and 0xFFFF
            val chunkHeaderSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int
            if (chunkSize < 8 || offset + chunkSize > axmlBytes.size) break

            when (chunkType) {
                CHUNK_STRING_POOL -> {
                    stringPool = parseStringPool(axmlBytes, offset, chunkHeaderSize, chunkSize)
                }
                CHUNK_XML_START_TAG -> {
                    if (offset + 36 <= axmlBytes.size) {
                        buf.position(offset + 16) // skip lineNumber(4), comment(4), ns(4) -> wait:
                        // StartTag Ext: ns(4) at +16, name(4) at +20, attrStart(2) at +24, attrSize(2) at +26, attrCount(2) at +28
                        val nameIdx = buf.getInt(offset + 20)
                        val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                        val attrSize = buf.getShort(offset + 26).toInt() and 0xFFFF
                        val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF
                        val tagName = stringPool.getOrNull(nameIdx).orEmpty()

                        val attrs = mutableListOf<ParsedAttribute>()
                        val attrsBase = offset + chunkHeaderSize + attrStart
                        val step = attrSize.coerceAtLeast(20)
                        for (i in 0 until attrCount) {
                            val aOff = attrsBase + i * step
                            if (aOff + 20 > offset + chunkSize) break
                            val attrNameIdx = buf.getInt(aOff + 4)
                            val rawValueIdx = buf.getInt(aOff + 8)
                            val valueType = buf.get(aOff + 15).toInt() and 0xFF
                            val data = buf.getInt(aOff + 16)
                            val attrName = stringPool.getOrNull(attrNameIdx).orEmpty()
                            val strVal = when {
                                valueType == ATTR_TYPE_STRING -> stringPool.getOrNull(data)
                                rawValueIdx >= 0 -> stringPool.getOrNull(rawValueIdx)
                                else -> null
                            }
                            attrs.add(
                                ParsedAttribute(
                                    name = attrName,
                                    valueType = valueType,
                                    intValue = data,
                                    stringValue = strVal
                                )
                            )
                        }
                        tags.add(ParsedStartTag(tagName, attrs))
                    }
                }
            }
            offset += chunkSize
        }

        return tags
    }

    internal fun parseStringPool(
        bytes: ByteArray,
        chunkOffset: Int,
        headerSize: Int,
        chunkSize: Int
    ): List<String> {
        if (chunkOffset + 28 > bytes.size) return emptyList()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val stringCount = buf.getInt(chunkOffset + 8)
        val flags = buf.getInt(chunkOffset + 16)
        val stringsStart = buf.getInt(chunkOffset + 20)
        val isUtf8 = (flags and (1 shl 8)) != 0

        if (stringCount <= 0 || stringCount > 200_000) return emptyList()
        val offsetsStart = chunkOffset + headerSize
        val poolDataStart = chunkOffset + stringsStart
        val chunkEnd = (chunkOffset + chunkSize).coerceAtMost(bytes.size)
        if (offsetsStart + stringCount * 4 > chunkEnd) return emptyList()

        val result = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val strRelOffset = buf.getInt(offsetsStart + i * 4)
            val strPos = poolDataStart + strRelOffset
            if (strPos < 0 || strPos >= chunkEnd) {
                result.add("")
                continue
            }
            val decoded = if (isUtf8) {
                decodeUtf8PoolString(bytes, strPos, chunkEnd)
            } else {
                decodeUtf16PoolString(bytes, strPos, chunkEnd)
            }
            result.add(decoded)
        }
        return result
    }

    private fun decodeUtf8PoolString(bytes: ByteArray, startPos: Int, limit: Int): String {
        var pos = startPos
        // Skip char count (1 or 2 bytes)
        if (pos >= limit) return ""
        val c1 = bytes[pos++].toInt() and 0xFF
        if ((c1 and 0x80) != 0 && pos < limit) pos++
        // Read byte length (1 or 2 bytes)
        if (pos >= limit) return ""
        var byteLen = bytes[pos++].toInt() and 0xFF
        if ((byteLen and 0x80) != 0 && pos < limit) {
            val b2 = bytes[pos++].toInt() and 0xFF
            byteLen = ((byteLen and 0x7F) shl 8) or b2
        }
        val safeLen = byteLen.coerceIn(0, (limit - pos).coerceAtLeast(0))
        return String(bytes, pos, safeLen, Charsets.UTF_8)
    }

    private fun decodeUtf16PoolString(bytes: ByteArray, startPos: Int, limit: Int): String {
        if (startPos + 2 > limit) return ""
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = startPos
        var charLen = buf.getShort(pos).toInt() and 0xFFFF
        pos += 2
        if ((charLen and 0x8000) != 0) {
            if (pos + 2 > limit) return ""
            val low = buf.getShort(pos).toInt() and 0xFFFF
            pos += 2
            charLen = ((charLen and 0x7FFF) shl 16) or low
        }
        val safeByteLen = (charLen * 2).coerceIn(0, (limit - pos).coerceAtLeast(0))
        return String(bytes, pos, safeByteLen, Charsets.UTF_16LE)
    }
}
