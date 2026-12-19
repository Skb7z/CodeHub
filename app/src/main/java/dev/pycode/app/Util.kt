package dev.pycode.app

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

fun Context.dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
fun Context.color(id: Int): Int = androidx.core.content.ContextCompat.getColor(this, id)

fun fmtBytes(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.1f KB".format(b / 1024.0)
    b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / 1048576.0)
    else -> "%.2f GB".format(b / 1073741824.0)
}

fun dirSize(f: File): Long = if (f.isFile) f.length() else f.listFiles()?.sumOf { dirSize(it) } ?: 0L

fun linear(ctx: Context, vertical: Boolean = true) = LinearLayout(ctx).apply { orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }

fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun label(ctx: Context, text: String, sizeSp: Float = 14f, colorRes: Int = R.color.text, mono: Boolean = false): TextView =
    TextView(ctx).apply {
        this.text = text; textSize = sizeSp; setTextColor(ctx.color(colorRes))
        if (mono) typeface = android.graphics.Typeface.MONOSPACE
    }

fun View.pad(l: Int, t: Int, r: Int, b: Int) { setPadding(context.dp(l), context.dp(t), context.dp(r), context.dp(b)) }

/**
 * Keeps the screen content away from the status bar, the gesture/navigation bar, the camera cut-out and the keyboard.
 * Two sources are combined, so it also works on phones whose system does not hand out the usual window insets:
 *  1. the window insets, and
 *  2. the area of the screen that is really visible (what is left after the bars), measured after every layout.
 * The padding is the larger of the two, so it never double-counts. On phones that already keep apps away from the bars the padding stays 0.
 */
fun android.app.Activity.fitSystemBars(root: View, bottomForKeyboard: Boolean = true) {
    val fromInsets = intArrayOf(0, 0, 0, 0)
    fun apply() {
        if (root.width == 0 || root.height == 0) return
        val vis = android.graphics.Rect(); root.getWindowVisibleDisplayFrame(vis)
        val loc = IntArray(2); root.getLocationOnScreen(loc)
        val l = maxOf(fromInsets[0], vis.left - loc[0], 0)
        val t = maxOf(fromInsets[1], vis.top - loc[1], 0)
        val r = maxOf(fromInsets[2], (loc[0] + root.width) - vis.right, 0)
        val b = maxOf(fromInsets[3], if (bottomForKeyboard) (loc[1] + root.height) - vis.bottom else 0, 0)
        if (root.paddingLeft != l || root.paddingTop != t || root.paddingRight != r || root.paddingBottom != b) root.setPadding(l, t, r, b)
    }
    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
        val kb = if (bottomForKeyboard) insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom else 0
        fromInsets[0] = bars.left; fromInsets[1] = bars.top; fromInsets[2] = bars.right; fromInsets[3] = maxOf(bars.bottom, kb)
        apply()
        insets
    }
    root.viewTreeObserver.addOnGlobalLayoutListener { apply() }
    androidx.core.view.ViewCompat.requestApplyInsets(root)
}

/** Round "back" arrow button for the top bars. */
fun Context.backButton(onClick: () -> Unit): View = android.widget.ImageView(this).apply {
    setImageResource(R.drawable.ic_arrow_back); setColorFilter(color(R.color.text)); scaleType = android.widget.ImageView.ScaleType.CENTER
    contentDescription = "Back"; isClickable = true
    background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x3335D6A0), null, null)
    setOnClickListener { onClick() }
}

/** A green outline on the item that has keyboard focus (USB / Bluetooth keyboard). */
fun View.focusRing(radiusDp: Int = 14) {
    if (android.os.Build.VERSION.SDK_INT < 23) return
    isFocusable = true
    val ring = android.graphics.drawable.GradientDrawable().apply { cornerRadius = context.dp(radiusDp).toFloat(); setStroke(context.dp(2), context.color(R.color.accent)); setColor(0x2635D6A0) }
    foreground = android.graphics.drawable.StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), ring) }
}


/** True for a symbolic link. A link inside a project could point into CodeHub's private folders, so links are never followed. */
fun File.isLink(): Boolean = try { java.nio.file.Files.isSymbolicLink(toPath()) } catch (_: Exception) { false }

/** Like walkTopDown(), but never lists or enters symbolic links. */
fun File.walkNoLinks(): Sequence<File> = walkTopDown().onEnter { !it.isLink() }.filter { it.path == this.path || !it.isLink() }

/** Deletes a file or folder. A link is removed itself; what it points to is left alone. */
fun File.deleteNoLinks(): Boolean {
    if (isLink()) return delete()
    if (isDirectory) listFiles()?.forEach { it.deleteNoLinks() }
    return delete()
}

/** Copies a file or folder, skipping symbolic links. */
fun File.copyNoLinks(dst: File) {
    if (isLink()) return
    if (isDirectory) { dst.mkdirs(); listFiles()?.forEach { it.copyNoLinks(File(dst, it.name)) } }
    else if (!dst.exists()) copyTo(dst)
}
