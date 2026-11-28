package code.name.monkey.retromusic.views

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.util.Season
import code.name.monkey.retromusic.util.SeasonTheme
import kotlin.math.sin

/**
 * The season tree as one full-screen picture (art by the owner, keyed from the green screen): the trunk
 * leaves the bottom of the screen and the limbs wrap around the player cover. The picture is placed so
 * the round gap in the tree sits exactly on the cover (cx, cy, r given by the player screen).
 * Autumn 5 and the winter states use the bare tree; the classic scene draws the snow over it.
 */
internal class SeasonArtTree(private val context: Context, private val season: Season) {

    /** Where the round gap is inside the picture: centre x as a fraction of the width, centre y and radius in pixels. */
    private class Art(val res: Int, val holeCx: Float, val holeCy: Float, val holeR: Float)

    private val art: Art = pick()
    private var bitmap: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()

    private var w = 0f
    private var h = 0f
    private var cx = 0f
    private var cy = 0f
    private var r = 0f
    private var haveCover = false

    private fun pick(): Art {
        val state = SeasonTheme.treeState(season)
        val wide = { res: Int -> Art(res, 0.5f, 502f, 219f) }
        return when (season) {
            Season.SPRING -> when (state) {
                1 -> wide(R.drawable.tree2_spring_1)
                2 -> wide(R.drawable.tree2_spring_2)
                else -> Art(R.drawable.tree2_spring_3, 0.5f, 568f, 236f)
            }
            Season.SUMMER -> wide(if (state == 1) R.drawable.tree2_summer_1 else R.drawable.tree2_summer_2)
            Season.AUTUMN -> when (state) {
                1 -> wide(R.drawable.tree2_autumn_1)
                2 -> wide(R.drawable.tree2_autumn_2)
                3 -> wide(R.drawable.tree2_autumn_3)
                4 -> wide(R.drawable.tree2_autumn_4)
                else -> wide(R.drawable.tree2_summer_2)
            }
            Season.WINTER -> wide(R.drawable.tree2_summer_2)
        }
    }

    fun resize(width: Int, height: Int) {
        w = width.toFloat()
        h = height.toFloat()
        if (!haveCover) {
            cx = w / 2f; cy = h * 0.32f; r = w * 0.375f
        }
    }

    fun setCover(centerX: Float, centerY: Float, radius: Float) {
        if (radius <= 0f) return
        haveCover = true
        cx = centerX; cy = centerY; r = radius
    }

    fun draw(c: Canvas, t: Float, @Suppress("UNUSED_PARAMETER") dt: Float) {
        if (w <= 0f || r <= 0f) return
        val bm = bitmap ?: BitmapFactory.decodeResource(context.resources, art.res)?.also { bitmap = it } ?: return
        // the tree's gap should sit on the cover, a little larger so the limbs wrap around its ring
        val s = r * 1.12f / art.holeR
        val hx = art.holeCx * bm.width
        matrix.reset()
        matrix.postScale(s, s)
        matrix.postTranslate(cx - hx * s, cy - art.holeCy * s)
        val save = c.save()
        // a very slow sway around the foot of the trunk, as if in a light wind
        val footX = cx
        val footY = cy - art.holeCy * s + bm.height * s
        c.rotate(0.35f * sin(t * 0.5f), footX, footY)
        c.drawBitmap(bm, matrix, paint)
        c.restoreToCount(save)
    }

    fun release() {
        bitmap?.recycle()
        bitmap = null
    }
}
