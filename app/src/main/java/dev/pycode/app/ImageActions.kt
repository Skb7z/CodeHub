package dev.pycode.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/** Save a picture to the gallery or send a file to another app. */
object ImageActions {
    /** Saves a PNG into the gallery (Pictures/CodeHub). */
    fun save(ctx: Context, f: File) {
        if (!f.isFile) { Toast.makeText(ctx, "The picture is gone - run the program again", Toast.LENGTH_SHORT).show(); return }
        val name = "CodeHub_" + System.currentTimeMillis() + ".png"
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CodeHub")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: throw java.io.IOException("cannot create the picture")
                ctx.contentResolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } }
                Toast.makeText(ctx, "Saved to Pictures/CodeHub", Toast.LENGTH_SHORT).show()
            } else {
                val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "CodeHub").apply { mkdirs() }
                val out = File(dir, name); f.copyTo(out, true)
                Toast.makeText(ctx, "Saved: " + out.absolutePath, Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) { Toast.makeText(ctx, "Could not save: " + e.message, Toast.LENGTH_LONG).show() }
    }

    /** Save all of these pictures to the gallery. */
    fun saveAll(ctx: Context, files: List<File>) {
        if (files.isEmpty()) { Toast.makeText(ctx, "No pictures", Toast.LENGTH_SHORT).show(); return }
        files.forEach { save(ctx, it) }
    }

    /** Share several pictures at once. */
    fun shareAll(ctx: Context, files: List<File>) {
        val ok = files.filter { it.isFile }
        if (ok.isEmpty()) { Toast.makeText(ctx, "No pictures", Toast.LENGTH_SHORT).show(); return }
        if (ok.size == 1) { share(ctx, ok[0]); return }
        try {
            val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
            val uris = ArrayList<android.net.Uri>()
            ok.forEach { f -> val c = File(dir, f.name); f.copyTo(c, true); uris.add(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", c)) }
            val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/png").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, "Share"))
        } catch (e: Exception) { Toast.makeText(ctx, "Could not share: " + e.message, Toast.LENGTH_LONG).show() }
    }

    /** Press and hold on one picture: save or share just that one. */
    fun chooseOne(ctx: Context, f: File) {
        android.app.AlertDialog.Builder(ctx).setItems(arrayOf("Save this picture", "Share this picture")) { _, i -> if (i == 0) save(ctx, f) else share(ctx, f) }.show()
    }

    /** Opens the share sheet for a picture. */
    fun share(ctx: Context, f: File) = shareFile(ctx, f, "image/png")

    /** Opens the share sheet for any file (the app copies it to its cache first, so no other file of the app is exposed). */
    fun shareFile(ctx: Context, f: File, mime: String) {
        if (!f.isFile) { Toast.makeText(ctx, "The file is gone - run the program again", Toast.LENGTH_SHORT).show(); return }
        try {
            val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
            dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3_600_000L) it.delete() }
            val copy = File(dir, f.name); f.copyTo(copy, true)
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", copy)
            val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, "Share"))
        } catch (e: Exception) { Toast.makeText(ctx, "Could not share: " + e.message, Toast.LENGTH_LONG).show() }
    }
}
