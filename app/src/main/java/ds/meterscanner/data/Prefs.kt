package ds.meterscanner.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Keep the existing preference file for the first signed-in account. */
class Prefs(private val context: Context) {
    private val legacy = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    private var sharedPreferences = legacy

    fun select(uid: String, demo: Boolean) {
        if (!demo && !legacy.contains("owner")) legacy.edit { putString("owner",uid) }
        sharedPreferences = if (!demo && legacy.getString("owner",null)==uid) legacy
            else context.getSharedPreferences("meter_settings_$uid",Context.MODE_PRIVATE)
        persistDefaults()
    }

    var city by StringPref("city", "Kharkiv")
    var currentTemperature by FloatPref("currentTemperature", 0f)
    var jpegQuality by IntPref("jpegQuality", 50)
    var correctionThreshold by IntPref("correctionThreshold", 100)
    var saveImages by BoolPref("saveImages", true)
    var saveTemperature by BoolPref("saveTemperature", true)
    var boilerTemp by IntPref("boilerTemp", 0)

    /** how many consecutive equal frames are needed to accept a reading */
    var scanVotes by IntPref("scanVotes", 3)

    /** minimal per-digit confidence of the recognizer, percent */
    var minConfidence by IntPref("minConfidence", 70)

    init {
        persistDefaults()
    }

    private fun persistDefaults() {
        sharedPreferences.edit {
            for ((key, value) in defaults) if (!sharedPreferences.contains(key)) when (value) {
                is String -> putString(key, value)
                is Int -> putInt(key, value)
                is Float -> putFloat(key, value)
                is Boolean -> putBoolean(key, value)
            }
        }
    }

    private val defaults: Map<String, Any>
        get() = mapOf(
            "city" to "Kharkiv",
            "currentTemperature" to 0f,
            "jpegQuality" to 50,
            "correctionThreshold" to 100,
            "saveImages" to true,
            "saveTemperature" to true,
            "boilerTemp" to 0,
            "scanVotes" to 3,
            "minConfidence" to 70,
        )

    private inner class StringPref(val key: String, val def: String) : ReadWriteProperty<Any, String> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sharedPreferences.getString(key, def) ?: def
        override fun setValue(thisRef: Any, property: KProperty<*>, value: String) = sharedPreferences.edit { putString(key, value) }
    }

    private inner class IntPref(val key: String, val def: Int) : ReadWriteProperty<Any, Int> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sharedPreferences.getInt(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Int) = sharedPreferences.edit { putInt(key, value) }
    }

    private inner class FloatPref(val key: String, val def: Float) : ReadWriteProperty<Any, Float> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sharedPreferences.getFloat(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Float) = sharedPreferences.edit { putFloat(key, value) }
    }

    private inner class BoolPref(val key: String, val def: Boolean) : ReadWriteProperty<Any, Boolean> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sharedPreferences.getBoolean(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Boolean) = sharedPreferences.edit { putBoolean(key, value) }
    }

    companion object {
        const val NAME = "main_prefs"
    }
}
