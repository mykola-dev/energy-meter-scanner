package ds.meterscanner.ui.scanner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import ds.meterscanner.scanner.MeterRecognizer

/** dims everything except the meter window, which matches the aspect of the training crops */
class CutoutView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    val cutout = RectF()
    var onCutoutChanged: ((RectF) -> Unit)? = null

    /** stroke turns green while frames agree */
    var highlight = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val dim = Paint().apply { color = 0xAA041E19.toInt() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2
    }
    private val path = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val width = w * 0.85f
        val height = width / MeterRecognizer.CROP_ASPECT
        val left = (w - width) / 2
        val top = h * 0.40f - height / 2
        cutout.set(left, top, left + width, top + height)
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        path.addRect(cutout, Path.Direction.CW)
        onCutoutChanged?.invoke(RectF(cutout))
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(path, dim)
        stroke.color = if (highlight) 0xFF7CB342.toInt() else Color.WHITE
        val d = resources.displayMetrics.density
        stroke.strokeWidth = 1.5f*d
        canvas.drawRect(cutout, stroke)
        stroke.strokeWidth = 4*d
        stroke.strokeCap = Paint.Cap.BUTT
        for (i in 0..3) {
            val left = i%2==0
            val top = i<2
            val x = if(left) cutout.left else cutout.right
            val y = if(top) cutout.top else cutout.bottom
            canvas.drawLine(x,y,x+(if(left) 16 else -16)*d,y,stroke)
            canvas.drawLine(x,y,x,y+(if(top) 16 else -16)*d,stroke)
        }
    }
}
