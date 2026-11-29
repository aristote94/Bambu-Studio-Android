package io.github.aristote94.bambumobile

import android.content.Context

/** Réglages persistants (stockage privé, jamais publiés). */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Taille de l'écran virtuel X11, par ex. 1600x900. */
    var geometry: String
        get() = prefs.getString(KEY_GEOMETRY, DEFAULT_GEOMETRY)?.takeIf { isValidGeometry(it) } ?: DEFAULT_GEOMETRY
        set(value) { if (isValidGeometry(value)) prefs.edit().putString(KEY_GEOMETRY, value).apply() }

    /** Désactive l'accélération seccomp de PRoot (utile sur certains noyaux). */
    var noSeccomp: Boolean
        get() = prefs.getBoolean(KEY_NO_SECCOMP, false)
        set(value) { prefs.edit().putBoolean(KEY_NO_SECCOMP, value).apply() }

    companion object {
        const val DEFAULT_GEOMETRY = "1600x900"
        private const val KEY_GEOMETRY = "geometry"
        private const val KEY_NO_SECCOMP = "no_seccomp"
        private val GEOMETRY = Regex("""^(\d{3,4})x(\d{3,4})$""")

        fun isValidGeometry(value: String): Boolean {
            val m = GEOMETRY.matchEntire(value.trim()) ?: return false
            val w = m.groupValues[1].toInt()
            val h = m.groupValues[2].toInt()
            return w in 800..3840 && h in 600..2160
        }
    }
}
