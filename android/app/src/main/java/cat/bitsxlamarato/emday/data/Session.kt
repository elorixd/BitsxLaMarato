package cat.bitsxlamarato.emday.data

import android.content.Context

/**
 * Qui ha entrat a l'app: un pacient (amb el seu codi) o algú de l'equip clínic (amb el seu nom).
 * Prototip: sense contrasenya. En producció: autenticació real (p. ex. OAuth de l'hospital) i
 * l'equip clínic només veuria els pacients que té assignats.
 */
data class Session(
    val role: String,              // ROLE_PATIENT o ROLE_CLINICIAN
    val patientId: String? = null, // només per al pacient
    val name: String? = null,      // només per a l'equip clínic
) {
    companion object {
        const val ROLE_PATIENT = "patient"
        const val ROLE_CLINICIAN = "clinician"
    }
}

/** Desa la sessió al mòbil perquè no calgui tornar a entrar cada cop que s'obre l'app. */
object SessionStore {
    private const val PREFS = "session"

    fun load(context: Context): Session? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val role = p.getString("role", null) ?: return null
        return Session(role, p.getString("patient_id", null), p.getString("name", null))
    }

    fun save(context: Context, s: Session) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("role", s.role)
            .putString("patient_id", s.patientId)
            .putString("name", s.name)
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
