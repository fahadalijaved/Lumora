package com.fahadali.lumora.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.RenderNode
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import com.fahadali.lumora.R

/**
 * The shell's root (activity_main's `shell_root`). While [keepsPage] it draws the pages
 * (`fragment_container`) through a recording of its own, [page]: the frosted bottom bar ([BarFrost])
 * draws the same recording again, blurred. A recording holds the pages' own ones by reference, so a
 * list that scrolls shows through the bar without anything here being drawn again; nothing is copied
 * or drawn into a bitmap. Off (and always before Android 12): a plain FrameLayout.
 */
class ShellRoot @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {

    /** Kept apart, so the class itself loads where RenderNode doesn't exist (before Android 10). */
    @RequiresApi(Build.VERSION_CODES.S)
    private class Kept {
        val node = RenderNode("lumora.page").apply { setClipToBounds(false) }
    }

    private var kept: Kept? = null

    /** The bar over the pages is frosted: keep their recording. */
    var keepsPage = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) forget()
            invalidate()
        }

    /** The pages as last drawn; null: not kept, or not drawn yet. */
    @get:RequiresApi(Build.VERSION_CODES.S)
    val page: RenderNode? get() = kept?.node?.takeIf { keepsPage && it.hasDisplayList() }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && keepsPage && child.id == R.id.fragment_container &&
            canvas.isHardwareAccelerated && width > 0 && height > 0
        ) {
            val node = (kept ?: Kept().also { kept = it }).node
            node.setPosition(0, 0, width, height)
            val into = node.beginRecording(width, height)
            val more = try {
                super.drawChild(into, child, drawingTime)
            } finally {
                node.endRecording()
            }
            canvas.drawRenderNode(node)
            return more
        }
        return super.drawChild(canvas, child, drawingTime)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        forget()
    }

    private fun forget() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) kept?.node?.discardDisplayList()
    }
}
