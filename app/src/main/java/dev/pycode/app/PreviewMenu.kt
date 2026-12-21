package dev.pycode.app

import android.content.Context
import android.view.Menu

/** The three-dot menu of a preview: what it offers depends on what is shown (a page, pictures or SQL tables). */
object PreviewMenu {
    fun fill(menu: Menu, pane: PreviewPane) {
        when (pane.mode) {
            "images" -> { menu.add("Save pictures to gallery"); menu.add("Share pictures") }
            "result" -> menu.add("Share result as CSV")
            else -> menu.add("Screen Resolution")
        }
    }

    fun run(ctx: Context, title: String, pane: PreviewPane, changed: () -> Unit) {
        when (title) {
            "Save pictures to gallery" -> ImageActions.saveAll(ctx, pane.imageFiles())
            "Share pictures" -> ImageActions.shareAll(ctx, pane.imageFiles())
            "Share result as CSV" -> pane.resultCsv()?.let { ImageActions.shareFile(ctx, it, "text/csv") } ?: android.widget.Toast.makeText(ctx, "No result to share", android.widget.Toast.LENGTH_SHORT).show()
            else -> pane.resolutionDialog { changed() }
        }
    }
}

/** An error in a script of a preview page: remembered, so the editor can mark that line when it is in front again. */
object JsErrors {
    var pending: Pair<java.io.File, Int>? = null
    var listener: (() -> Unit)? = null
    fun report(f: java.io.File, line: Int) { pending = f to line; listener?.invoke() }
}
