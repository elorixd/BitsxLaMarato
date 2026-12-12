package cat.bitsxlamarato.emday.data

import android.content.Context

/**
 * Preferència de visualització del pacient, desada al mòbil:
 * mode "simple" (lletra gran, més contrast, només l'essencial) o "detallat" (tota la informació).
 */
object DisplayPrefs {
    private const val PREFS = "display"
    private const val KEY_SIMPLE = "simple_mode"

    fun isSimple(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SIMPLE, false)

    fun setSimple(context: Context, simple: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SIMPLE, simple).apply()
    }
}
