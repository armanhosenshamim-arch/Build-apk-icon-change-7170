package com.example.data.apk

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ResolvedResourceEntry(
    val resId: Int,
    val zipPath: String,
    val densityDpi: Int
)

/**
 * Pure-Kotlin read-only parser for compiled Android resources.arsc.
 * Resolves exact ZIP entry paths and screen densities for target resource IDs,
 * supporting both standard and compact/sparse ResTable entries.
 */
object ArscResourceParser {

    private const val RES_TABLE_TYPE = 0x0002
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_TABLE_PACKAGE_TYPE = 0x0200
    private const val RES_TABLE_TYPE_TYPE = 0x0201

    private const val TYPE_STRING = 0x03
    private const val FLAG_SPARSE = 0x01
    private const val FLAG_OFFSET16 = 0x02
    private const val ENTRY_FLAG_COMPLEX = 0x0001
    private const val ENTRY_FLAG_COMPACT = 0x0008

    fun resolveFilePathsForResources(
        arscBytes: ByteArray,
        targetResIds: Set<Int>
    ): List<ResolvedResourceEntry> {
        if (targetResIds.isEmpty() || arscBytes.size < 12) return emptyList()
        val buf = ByteBuffer.wrap(arscBytes).order(ByteOrder.LITTLE_ENDIAN)

        val tableType = buf.getShort(0).toInt() and 0xFFFF
        val tableHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        val tableSize = buf.getInt(4)
        if (tableType != RES_TABLE_TYPE || tableSize > arscBytes.size) return emptyList()

        val targetPackages = targetResIds.map { (it ushr 24) and 0xFF }.toSet()
        val targetTypesByPkg = targetResIds.groupBy { (it ushr 24) and 0xFF }
            .mapValues { (_, ids) -> ids.map { (it ushr 16) and 0xFF }.toSet() }

        var globalStringPool: List<String> = emptyList()
        val results = mutableListOf<ResolvedResourceEntry>()
        var offset = tableHeaderSize

        while (offset + 8 <= tableSize) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > tableSize) break

            when (chunkType) {
                RES_STRING_POOL_TYPE -> {
                    if (globalStringPool.isEmpty()) {
                        globalStringPool = AxmlManifestParser.parseStringPool(
                            bytes = arscBytes,
                            chunkOffset = offset,
                            headerSize = chunkHeaderSize,
                            chunkSize = chunkSize
                        )
                    }
                }
                RES_TABLE_PACKAGE_TYPE -> {
                    if (offset + 288 <= offset + chunkSize) {
                        val pkgId = buf.getInt(offset + 8)
                        if (pkgId in targetPackages) {
                            val wantedTypes = targetTypesByPkg[pkgId].orEmpty()
                            parsePackageChunk(
                                bytes = arscBytes,
                                buf = buf,
                                pkgOffset = offset,
                                pkgHeaderSize = chunkHeaderSize,
                                pkgChunkSize = chunkSize,
                                pkgId = pkgId,
                                wantedTypes = wantedTypes,
                                targetResIds = targetResIds,
                                globalStringPool = globalStringPool,
                                out = results
                            )
                        }
                    }
                }
            }
            offset += chunkSize
        }

        return results.distinctBy { "${it.resId}:${it.zipPath}" }
    }

    private fun parsePackageChunk(
        bytes: ByteArray,
        buf: ByteBuffer,
        pkgOffset: Int,
        pkgHeaderSize: Int,
        pkgChunkSize: Int,
        pkgId: Int,
        wantedTypes: Set<Int>,
        targetResIds: Set<Int>,
        globalStringPool: List<String>,
        out: MutableList<ResolvedResourceEntry>
    ) {
        val pkgEnd = pkgOffset + pkgChunkSize
        var offset = pkgOffset + pkgHeaderSize

        while (offset + 8 <= pkgEnd) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > pkgEnd) break

            if (chunkType == RES_TABLE_TYPE_TYPE && chunkHeaderSize >= 68) {
                val typeId = bytes[offset + 8].toInt() and 0xFF
                if (typeId in wantedTypes) {
                    val typeFlags = bytes[offset + 9].toInt() and 0xFF
                    val entryCount = buf.getInt(offset + 12)
                    val entriesStart = buf.getInt(offset + 16)
                    // ResTable_config begins at offset + 20; density (uint16) is at config + 16 = offset + 36
                    val configSize = buf.getInt(offset + 20)
                    val density = if (configSize >= 20 && offset + 38 <= offset + chunkHeaderSize) {
                        buf.getShort(offset + 36).toInt() and 0xFFFF
                    } else {
                        0
                    }

                    val offsetsBase = offset + chunkHeaderSize
                    val entriesDataBase = offset + entriesStart
                    val chunkEnd = offset + chunkSize

                    for (resId in targetResIds) {
                        if (((resId ushr 24) and 0xFF) != pkgId || ((resId ushr 16) and 0xFF) != typeId) {
                            continue
                        }
                        val targetEntryIdx = resId and 0xFFFF
                        val entryRelOffset = resolveEntryOffset(
                            buf = buf,
                            typeFlags = typeFlags,
                            entryCount = entryCount,
                            offsetsBase = offsetsBase,
                            chunkEnd = chunkEnd,
                            targetIndex = targetEntryIdx
                        )
                        if (entryRelOffset < 0) continue

                        val entryAbs = entriesDataBase + entryRelOffset
                        val resolvedStrIdx = readEntryStringIndex(buf, entryAbs, chunkEnd)
                        if (resolvedStrIdx != null) {
                            val path = globalStringPool.getOrNull(resolvedStrIdx)
                            if (!path.isNullOrBlank()) {
                                out.add(
                                    ResolvedResourceEntry(
                                        resId = resId,
                                        zipPath = path,
                                        densityDpi = density
                                    )
                                )
                            }
                        }
                    }
                }
            }

            offset += chunkSize
        }
    }

    private fun resolveEntryOffset(
        buf: ByteBuffer,
        typeFlags: Int,
        entryCount: Int,
        offsetsBase: Int,
        chunkEnd: Int,
        targetIndex: Int
    ): Int {
        if (entryCount <= 0) return -1
        return when {
            (typeFlags and FLAG_SPARSE) != 0 -> {
                for (i in 0 until entryCount) {
                    val pos = offsetsBase + i * 4
                    if (pos + 4 > chunkEnd) break
                    val idx = buf.getShort(pos).toInt() and 0xFFFF
                    if (idx == targetIndex) {
                        val offDiv4 = buf.getShort(pos + 2).toInt() and 0xFFFF
                        return if (offDiv4 == 0xFFFF) -1 else offDiv4 * 4
                    }
                }
                -1
            }
            (typeFlags and FLAG_OFFSET16) != 0 -> {
                if (targetIndex >= entryCount) return -1
                val pos = offsetsBase + targetIndex * 2
                if (pos + 2 > chunkEnd) return -1
                val offDiv4 = buf.getShort(pos).toInt() and 0xFFFF
                if (offDiv4 == 0xFFFF) -1 else offDiv4 * 4
            }
            else -> {
                if (targetIndex >= entryCount) return -1
                val pos = offsetsBase + targetIndex * 4
                if (pos + 4 > chunkEnd) return -1
                buf.getInt(pos)
            }
        }
    }

    private fun readEntryStringIndex(buf: ByteBuffer, entryAbs: Int, chunkEnd: Int): Int? {
        if (entryAbs + 8 > chunkEnd) return null
        val firstShort = buf.getShort(entryAbs).toInt() and 0xFFFF
        val flags = buf.getShort(entryAbs + 2).toInt() and 0xFFFF

        // AGP 8+ compact entry: [uint16 key][uint16 flags (dataType in high byte)][uint32 data]
        if ((flags and ENTRY_FLAG_COMPACT) != 0) {
            if ((flags and ENTRY_FLAG_COMPLEX) != 0) return null
            val dataType = (flags ushr 8) and 0xFF
            if (dataType != TYPE_STRING) return null
            return buf.getInt(entryAbs + 4)
        }

        // Standard ResTable_entry: [uint16 size][uint16 flags][uint32 key] + [Res_value: uint16 size, uint8 res0, uint8 dataType, uint32 data]
        if ((flags and ENTRY_FLAG_COMPLEX) != 0) return null
        val valOffset = entryAbs + firstShort
        if (valOffset + 8 > chunkEnd) return null
        val dataType = buf.get(valOffset + 3).toInt() and 0xFF
        if (dataType != TYPE_STRING) return null
        return buf.getInt(valOffset + 4)
    }
}
