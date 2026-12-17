package dev.pycode.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LangTest {
    @Test fun languageComesFromTheExtension() {
        assertEquals(Lang.PYTHON, Lang.of("main.py"))
        assertEquals(Lang.HTML, Lang.of("Index.HTML"))
        assertEquals(Lang.CSS, Lang.of("style.css"))
        assertEquals(Lang.JS, Lang.of("app.mjs"))
        assertEquals(Lang.SQL, Lang.of("queries.sql"))
        assertEquals(Lang.TEXT, Lang.of("README"))
        assertEquals(Lang.TEXT, Lang.of("photo.png"))
    }

    @Test fun knownExtensions() {
        assertTrue(Lang.hasKnownExt("a.css"))
        assertTrue(Lang.hasKnownExt("a.JSON"))
        assertFalse(Lang.hasKnownExt("a.exe"))
        assertFalse(Lang.hasKnownExt("noextension"))
        assertFalse(Lang.hasKnownExt("ends.with.dot."))
    }

    @Test fun extensionOf() {
        assertEquals("py", Lang.extOf("x.PY"))
        assertNull(Lang.extOf("x"))
        assertNull(Lang.extOf("x."))
    }

    @Test fun onlyCodeFilesAreRunnable() {
        assertTrue(Lang.PYTHON.runnable); assertTrue(Lang.HTML.runnable); assertTrue(Lang.JS.runnable); assertTrue(Lang.SQL.runnable)
        assertFalse(Lang.JSON.runnable); assertFalse(Lang.MD.runnable); assertFalse(Lang.TEXT.runnable)
    }

    @Test fun everyPickableExtensionIsKnown() {
        Lang.pickable.forEach { assertTrue(it, Lang.hasKnownExt("file$it")) }
    }

    @Test fun anyLanguageFileIsRunnableAndKnown() {
        assertEquals(Lang.AUTO, Lang.of("notes.hub"))
        assertTrue(Lang.AUTO.runnable)
        assertTrue(Lang.pickable.contains(".hub"))
    }

    @Test fun detectsWhatTheCodeIs() {
        assertEquals(Lang.JS, Lang.detect("console.log(1)"))
        assertEquals(Lang.JS, Lang.detect("const a = 1;\nconsole.log(a)"))
        assertEquals(Lang.PYTHON, Lang.detect("print('a')"))
        assertEquals(Lang.PYTHON, Lang.detect("def f():\n    pass"))
        assertEquals(Lang.PYTHON, Lang.detect("x = 5\ny = x * 2"))
        assertEquals(Lang.HTML, Lang.detect("<h1>Hi</h1>"))
        assertEquals(Lang.HTML, Lang.detect("<!DOCTYPE html>\n<html></html>"))
        assertEquals(Lang.SQL, Lang.detect("SELECT * FROM t;"))
        assertEquals(Lang.CSS, Lang.detect("body { color: red; }"))
        assertEquals(Lang.PYTHON, Lang.detect(""))
    }
}
