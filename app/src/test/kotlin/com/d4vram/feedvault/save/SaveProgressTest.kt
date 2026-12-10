package com.d4vram.feedvault.save

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SaveProgressTest {
    @Test
    fun `never goes back, skips sub-percent steps and always reaches 100`() {
        val id = 999L
        SaveProgress.clear(id)
        SaveProgress.set(id, 0.5f)
        SaveProgress.set(id, 0.1f) // el audio de YouTube empieza en 0: no retrocede
        assertEquals(0.5f, SaveProgress.byPost.value[id])
        SaveProgress.set(id, 0.505f) // menos de 1 %: no repinta
        assertEquals(0.5f, SaveProgress.byPost.value[id])
        SaveProgress.set(id, 0.995f)
        SaveProgress.set(id, 1f) // el 100 % entra aunque falte menos de 1 %
        assertEquals(1f, SaveProgress.byPost.value[id])
        SaveProgress.clear(id)
        assertNull(SaveProgress.byPost.value[id])
    }
}
