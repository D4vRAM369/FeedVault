package com.d4vram.feedvault.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

class CategoryPaletteTest {
    @Test fun oklch_white_and_black() {
        val white = oklch(1f, 0f, 0f)
        assertEquals(1f, white.red, 0.002f); assertEquals(1f, white.green, 0.002f); assertEquals(1f, white.blue, 0.002f)
        val black = oklch(0f, 0f, 0f)
        assertEquals(0f, black.red, 0.002f)
    }

    // Referencia: oklch(0.6 0.13 185) ≈ #00988A, calculado aparte (Python, mismas matrices de Ottosson). Tolerancia 2/255.
    @Test fun oklch_matches_reference_teal() {
        val c = oklch(0.6f, 0.13f, 185f).toArgbInt()
        fun ch(shift: Int) = (c shr shift) and 0xFF
        assertTrue(abs(ch(16) - 0x00) <= 2); assertTrue(abs(ch(8) - 0x98) <= 2); assertTrue(abs(ch(0) - 0x8A) <= 2)
    }

    @Test fun every_hue_round_trips_through_its_seed() {
        CategoryHue.entries.forEach { assertEquals(it, CategoryHue.fromArgb(it.seedArgb)) }
    }

    @Test fun seeds_are_distinct() = assertEquals(CategoryHue.entries.size, CategoryHue.entries.map { it.seedArgb }.toSet().size)

    /** Promesa del diseño: el nombre de la categoría (tinta) cumple AA sobre la superficie de su tema. */
    @Test fun category_ink_meets_aa_on_surface() {
        val lightSurface = 0xFFF7F5F0.toInt(); val darkSurface = 0xFF0C151B.toInt()
        CategoryHue.entries.forEach { hue ->
            assertTrue("$hue claro", contrast(hue.colors(dark = false).ink.toArgbInt(), lightSurface) >= 4.5)
            assertTrue("$hue oscuro", contrast(hue.colors(dark = true).ink.toArgbInt(), darkSurface) >= 4.5)
        }
    }

    private fun luminance(argb: Int): Double {
        fun lin(c: Int): Double { val s = c / 255.0; return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin((argb shr 16) and 0xFF) + 0.7152 * lin((argb shr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)
    }

    private fun contrast(a: Int, b: Int): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }
}
