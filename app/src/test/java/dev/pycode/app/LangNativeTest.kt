package dev.pycode.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LangNativeTest {
    @Test fun cAndCppAreRecognised() {
        assertEquals(Lang.C, Lang.of("main.c"))
        assertEquals(Lang.CPP, Lang.of("main.cpp"))
        assertEquals(Lang.CPP, Lang.of("Main.CC"))
        assertEquals(Lang.C, Lang.of("util.h"))
        assertEquals(Lang.CPP, Lang.of("util.hpp"))
    }

    @Test fun cAndCppCanBePickedAndRun() {
        assertTrue(Lang.pickable.contains(".c")); assertTrue(Lang.pickable.contains(".cpp"))
        assertTrue(Lang.C.runnable); assertTrue(Lang.CPP.runnable)
        assertTrue(Lang.C.isNative); assertTrue(Lang.CPP.isNative)
        assertFalse(Lang.PYTHON.isNative)
    }

    @Test fun headersCannotBeRunAlone() {
        assertTrue(Lang.isHeader("a.h")); assertTrue(Lang.isHeader("a.HPP"))
        assertFalse(Lang.isHeader("a.c")); assertFalse(Lang.isHeader("a.cpp"))
    }
}
