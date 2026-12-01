package com.example.lut

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class CubeLut3D(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val size: Int,
    /** RGB float triplets in [0f, 1f], ordered with R fastest, then G, then B (Adobe .cube & GL_TEXTURE_3D native order). */
    val data: FloatArray,
    val isBuiltIn: Boolean = false,
    val filePath: String? = null
) {
    fun toRgba8Buffer(): ByteBuffer {
        val texels = size * size * size
        val buffer = ByteBuffer.allocateDirect(texels * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until texels) {
            val base = i * 3
            val r = (data[base].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
            val g = (data[base + 1].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
            val b = (data[base + 2].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
            buffer.put(r)
            buffer.put(g)
            buffer.put(b)
            buffer.put(0xFF.toByte())
        }
        buffer.rewind()
        return buffer
    }

    fun sampleTrilinear(rIn: Float, gIn: Float, bIn: Float): FloatArray {
        val maxIdx = (size - 1).toFloat()
        val r = rIn.coerceIn(0f, 1f) * maxIdx
        val g = gIn.coerceIn(0f, 1f) * maxIdx
        val b = bIn.coerceIn(0f, 1f) * maxIdx

        val r0 = r.toInt().coerceIn(0, size - 1)
        val g0 = g.toInt().coerceIn(0, size - 1)
        val b0 = b.toInt().coerceIn(0, size - 1)
        val r1 = (r0 + 1).coerceAtMost(size - 1)
        val g1 = (g0 + 1).coerceAtMost(size - 1)
        val b1 = (b0 + 1).coerceAtMost(size - 1)

        val dr = r - r0
        val dg = g - g0
        val db = b - b0

        val out = FloatArray(3)
        for (c in 0..2) {
            val c000 = data[((b0 * size + g0) * size + r0) * 3 + c]
            val c100 = data[((b0 * size + g0) * size + r1) * 3 + c]
            val c010 = data[((b0 * size + g1) * size + r0) * 3 + c]
            val c110 = data[((b0 * size + g1) * size + r1) * 3 + c]
            val c001 = data[((b1 * size + g0) * size + r0) * 3 + c]
            val c101 = data[((b1 * size + g0) * size + r1) * 3 + c]
            val c011 = data[((b1 * size + g1) * size + r0) * 3 + c]
            val c111 = data[((b1 * size + g1) * size + r1) * 3 + c]

            val c00 = c000 + (c100 - c000) * dr
            val c10 = c010 + (c110 - c010) * dr
            val c01 = c001 + (c101 - c001) * dr
            val c11 = c011 + (c111 - c011) * dr

            val c0 = c00 + (c10 - c00) * dg
            val c1 = c01 + (c11 - c01) * dg

            out[c] = (c0 + (c1 - c0) * db).coerceIn(0f, 1f)
        }
        return out
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CubeLut3D) return false
        return id == other.id && size == other.size && data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + size
        result = 31 * result + data.contentHashCode()
        return result
    }
}

object CubeLutParser {

    sealed class ParseResult {
        data class Success(val lut: CubeLut3D) : ParseResult()
        data class Error(val message: String) : ParseResult()
    }

    fun parse(
        inputStream: InputStream,
        id: String,
        fallbackName: String,
        category: String = "Imported",
        description: String = "User-imported 3D .cube LUT",
        filePath: String? = null
    ): ParseResult {
        return try {
            val reader = BufferedReader(InputStreamReader(inputStream))
            var title = fallbackName
            var lutSize = -1
            val domainMin = floatArrayOf(0f, 0f, 0f)
            val domainMax = floatArrayOf(1f, 1f, 1f)
            val values = ArrayList<Float>(33 * 33 * 33 * 3)

            reader.useLines { lines ->
                lines.forEach { rawLine ->
                    val line = rawLine.substringBefore('#').trim()
                    if (line.isEmpty()) return@forEach

                    when {
                        line.startsWith("TITLE", ignoreCase = true) -> {
                            val parsedTitle = line.substringAfter(' ', "").trim().trim('"')
                            if (parsedTitle.isNotEmpty()) title = parsedTitle
                        }
                        line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                            lutSize = line.substringAfter(' ').trim().toIntOrNull()
                                ?: throw IllegalArgumentException("Invalid LUT_3D_SIZE")
                        }
                        line.startsWith("LUT_1D_SIZE", ignoreCase = true) -> {
                            throw IllegalArgumentException("1D .cube LUTs are not supported; please import a 3D .cube LUT")
                        }
                        line.startsWith("DOMAIN_MIN", ignoreCase = true) -> {
                            val parts = line.split(Regex("\\s+"))
                            if (parts.size >= 4) {
                                domainMin[0] = parts[1].toFloat()
                                domainMin[1] = parts[2].toFloat()
                                domainMin[2] = parts[3].toFloat()
                            }
                        }
                        line.startsWith("DOMAIN_MAX", ignoreCase = true) -> {
                            val parts = line.split(Regex("\\s+"))
                            if (parts.size >= 4) {
                                domainMax[0] = parts[1].toFloat()
                                domainMax[1] = parts[2].toFloat()
                                domainMax[2] = parts[3].toFloat()
                            }
                        }
                        else -> {
                            val parts = line.split(Regex("\\s+"))
                            if (parts.size >= 3) {
                                val r = parts[0].toFloatOrNull()
                                val g = parts[1].toFloatOrNull()
                                val b = parts[2].toFloatOrNull()
                                if (r != null && g != null && b != null) {
                                    val nr = normalizeDomain(r, domainMin[0], domainMax[0])
                                    val ng = normalizeDomain(g, domainMin[1], domainMax[1])
                                    val nb = normalizeDomain(b, domainMin[2], domainMax[2])
                                    values.add(nr)
                                    values.add(ng)
                                    values.add(nb)
                                }
                            }
                        }
                    }
                }
            }

            if (lutSize !in 2..65) {
                return ParseResult.Error("Invalid or missing LUT_3D_SIZE (expected 2..65, found $lutSize)")
            }
            val expectedFloats = lutSize * lutSize * lutSize * 3
            if (values.size != expectedFloats) {
                return ParseResult.Error(
                    "LUT data count mismatch: expected ${expectedFloats / 3} RGB entries for ${lutSize}^3, found ${values.size / 3}"
                )
            }

            ParseResult.Success(
                CubeLut3D(
                    id = id,
                    name = title,
                    category = category,
                    description = description,
                    size = lutSize,
                    data = values.toFloatArray(),
                    isBuiltIn = false,
                    filePath = filePath
                )
            )
        } catch (e: Exception) {
            ParseResult.Error(e.message ?: "Failed to parse .cube LUT file")
        }
    }

    private fun normalizeDomain(value: Float, min: Float, max: Float): Float {
        val span = max - min
        if (span <= 1e-5f) return value.coerceIn(0f, 1f)
        return ((value - min) / span).coerceIn(0f, 1f)
    }
}
