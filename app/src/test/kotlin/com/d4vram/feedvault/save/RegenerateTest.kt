package com.d4vram.feedvault.save

import org.junit.Assert.assertEquals
import org.junit.Test

class RegenerateTest {
    @Test fun new_text_replaces_the_old_one_with_its_format() {
        assertEquals("Uno\n\nDos", regeneratedText("Uno Dos", "Uno\n\nDos"))
    }

    @Test fun a_cut_version_of_the_saved_text_does_not_replace_it() {
        // El CDN de X corta el tuit largo que la captura ya guardó entero.
        val full = "Primero\n\n~ Uno\n~ Dos\n~ Tres"
        assertEquals(full, regeneratedText(full, "Primero\n\n~ Uno\n~"))
        assertEquals(full, regeneratedText(full, "Primero\n\n~ Uno…"))
    }

    @Test fun no_new_text_keeps_the_old_one() {
        assertEquals("viejo", regeneratedText("viejo", null))
        assertEquals("nuevo", regeneratedText(null, "nuevo"))
    }
}
