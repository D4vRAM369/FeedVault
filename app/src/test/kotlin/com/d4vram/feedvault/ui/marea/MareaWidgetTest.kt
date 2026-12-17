package com.d4vram.feedvault.ui.marea

import org.junit.Assert.assertEquals
import org.junit.Test

class MareaWidgetTest {
    /** Flechas del widget: desde el primero sin ver (3) en una marea de 12, dando la vuelta por los dos lados. */
    @Test fun arrows_wrap_both_ways() {
        assertEquals(4, MareaWidget.wrap(3, 1, 12))
        assertEquals(0, MareaWidget.wrap(11, 1, 12))
        assertEquals(11, MareaWidget.wrap(0, -1, 12))
        assertEquals(10, MareaWidget.wrap(3, -17, 12))
    }
}
