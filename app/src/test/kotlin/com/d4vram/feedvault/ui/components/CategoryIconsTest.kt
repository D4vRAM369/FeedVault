package com.d4vram.feedvault.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryIconsTest {
    @Test fun every_icon_is_in_exactly_one_group() {
        val grouped = CATEGORY_ICON_GROUPS.flatMap { it.second }
        // Un icono sin tema desaparecería del selector; uno repetido saldría dos veces.
        assertEquals(CATEGORY_ICONS.map { it.first }.sorted(), grouped.sorted())
    }

    @Test fun keys_are_unique() {
        val keys = CATEGORY_ICONS.map { it.first }
        // La clave se guarda en Room: dos iconos con la misma clave se confundirían al leer la categoría.
        assertEquals(keys.size, keys.toSet().size)
    }
}
