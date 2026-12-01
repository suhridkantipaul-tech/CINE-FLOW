package com.example

import com.example.lut.BuiltInLuts
import com.example.lut.CubeLutParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class CineFlowLutTest {

    @Test
    fun `builtInLuts contains 15 valid 17x17x17 3D LUTs`() {
        val luts = BuiltInLuts.all
        assertEquals(15, luts.size)
        luts.forEach { lut ->
            assertEquals(17, lut.size)
            assertEquals(17 * 17 * 17 * 3, lut.data.size)
            val buf = lut.toRgba8Buffer()
            assertEquals(17 * 17 * 17 * 4, buf.remaining())
        }
    }

    @Test
    fun `cubeLutParser parses valid 2x2x2 cube file and samples trilinearly`() {
        val cubeText = """
            # Test 2x2x2 identity LUT
            TITLE "Identity 2x2x2"
            LUT_3D_SIZE 2
            DOMAIN_MIN 0.0 0.0 0.0
            DOMAIN_MAX 1.0 1.0 1.0
            0.0 0.0 0.0
            1.0 0.0 0.0
            0.0 1.0 0.0
            1.0 1.0 0.0
            0.0 0.0 1.0
            1.0 0.0 1.0
            0.0 1.0 1.0
            1.0 1.0 1.0
        """.trimIndent()

        val result = CubeLutParser.parse(
            inputStream = ByteArrayInputStream(cubeText.toByteArray()),
            id = "test_id",
            fallbackName = "Fallback"
        )
        assertTrue(result is CubeLutParser.ParseResult.Success)
        val lut = (result as CubeLutParser.ParseResult.Success).lut
        assertEquals("Identity 2x2x2", lut.name)
        assertEquals(2, lut.size)

        val sampled = lut.sampleTrilinear(0.25f, 0.5f, 0.75f)
        assertEquals(0.25f, sampled[0], 0.001f)
        assertEquals(0.5f, sampled[1], 0.001f)
        assertEquals(0.75f, sampled[2], 0.001f)
    }

    @Test
    fun `cubeLutParser rejects mismatched entry count`() {
        val badCube = """
            LUT_3D_SIZE 2
            0.0 0.0 0.0
            1.0 1.0 1.0
        """.trimIndent()
        val result = CubeLutParser.parse(ByteArrayInputStream(badCube.toByteArray()), "bad", "Bad")
        assertTrue(result is CubeLutParser.ParseResult.Error)
    }
}
