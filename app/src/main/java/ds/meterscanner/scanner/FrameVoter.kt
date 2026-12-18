package ds.meterscanner.scanner

import android.graphics.Bitmap

/**
 * Accepts a reading only after [votes] consecutive frames agree on the same digits,
 * each confident enough. Any disagreeing or weak frame restarts the count.
 */
class FrameVoter(
    private val votes: Int,
    private val minConfidence: Float,
    private val digits: Int = 5,
) {
    var streakText: String? = null
        private set
    var streak = 0
        private set

    private var bestCrop: Bitmap? = null
    private var bestConfidence = -1f

    /** returns the accepted value with its best crop, or null while still voting */
    fun offer(reading: Reading, crop: Bitmap): Pair<String, Bitmap>? {
        val valid = reading.text.length == digits && reading.confidence >= minConfidence
        if (!valid) {
            reset()
            crop.recycle()
            return null
        }
        if (reading.text != streakText) reset()
        streakText = reading.text
        streak++

        if (reading.confidence > bestConfidence) {
            bestCrop?.recycle()
            bestCrop = crop
            bestConfidence = reading.confidence
        } else {
            crop.recycle()
        }

        return if (streak >= votes) reading.text to bestCrop!! else null
    }

    private fun reset() {
        streakText = null
        streak = 0
        bestCrop?.recycle()
        bestCrop = null
        bestConfidence = -1f
    }
}
