package ds.meterscanner.db.model

import ds.meterscanner.util.formatTimeDate

/**
 * Firebase RTDB record. Needs a no-arg constructor and mutable properties for the Firebase mapper,
 * field names are the stored keys - don't rename.
 */
data class Snapshot(
    var value: Double = 0.0,
    var outsideTemp: Int? = null,
    var boilerTemp: Int = 0,
    var image: String? = null,
    var timestamp: Long = System.currentTimeMillis(),
    var id: String? = null,
) {
    var date: String = formatTimeDate(timestamp)
}
