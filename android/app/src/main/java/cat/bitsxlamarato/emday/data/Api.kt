package cat.bitsxlamarato.emday.data

import cat.bitsxlamarato.emday.BuildConfig
import com.google.gson.annotations.SerializedName
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

// ---------------------------------------------------------------------------
// Models (mateixos camps que el backend; veure docs/API.md)
// ---------------------------------------------------------------------------

data class DailyLogIn(
    val fatigue: Int,                       // 0-10
    @SerializedName("sleep_hours") val sleepHours: Double,
    val stress: Int,                        // 0-10
    val activity: Int,                      // 0-10
    val symptoms: List<String> = emptyList(),
    @SerializedName("new_symptom_over_24h") val newSymptomOver24h: Boolean = false,
    val date: String? = null,               // null -> avui (el posa el servidor)
    // Què creu la persona que l'ha afectat: calor | son | estres | activitat | canvi_temps | altres
    @SerializedName("perceived_triggers") val perceivedTriggers: List<String> = emptyList(),
)

data class LogResponse(
    val saved: Boolean,
    @SerializedName("streak_days") val streakDays: Int,
    @SerializedName("total_logs") val totalLogs: Int,
    @SerializedName("model_personalization_pct") val modelPersonalizationPct: Int,
    val message: String,
    // "Ahir et vam dir…": la predicció d'ahir per a avui comparada amb la fatiga registrada (null si no n'hi havia)
    val feedback: LogFeedback? = null,
)

data class LogFeedback(
    @SerializedName("predicted_probability") val predictedProbability: Double?,
    @SerializedName("predicted_risk_level") val predictedRiskLevel: String?,
    @SerializedName("actual_fatigue") val actualFatigue: Int?,
    val hit: Boolean?,
    val outcome: String?,   // encert_dolent | encert_bo | fals_alarma | no_previst
    val message: String,
)

data class Reason(val factor: String, val text: String, val effect: Double)

data class Prediction(
    val probability: Double,
    @SerializedName("risk_level") val riskLevel: String,   // "baix" | "moderat" | "alt"
    val reasons: List<Reason>,
    val protective: List<Reason>,
    @SerializedName("personalization_days") val personalizationDays: Int,
    // Extres (ia-joel): interval del 90%, confiança, consells i escenaris "I si…?"
    val interval: PredictionInterval? = null,
    val confidence: PredictionConfidence? = null,
    val tips: List<String>? = null,
    @SerializedName("what_if") val whatIf: List<WhatIfScenario>? = null,
)

/** Interval de probabilitat (p. ex. del 31% al 69%, nivell 0,9 = 90%). */
data class PredictionInterval(val low: Double?, val high: Double?, val level: Double?)

/** label = "alta" | "mitjana" | "baixa". */
data class PredictionConfidence(val label: String?, val message: String?)

/** "Si avui limites l'activitat…": probabilitat nova i canvi (delta, en tant per u). */
data class WhatIfScenario(val action: String?, val text: String?, val probability: Double?, val delta: Double?)

/** Risc de pseudobrot (fenomen d'Uhthoff: empitjorament temporal amb la calor). */
data class Pseudobrot(
    val probability: Double?,
    @SerializedName("risk_level") val riskLevel: String?,
    val reasons: List<Reason>? = null,
    val message: String?,
    val info: String? = null,
)

data class WeatherDay(
    val tmax: Double,
    val tmin: Double,
    val humidity: Double,
    val pressure: Double,
    @SerializedName("daylight_h") val daylightH: Double,
    val source: String,
)

data class ClinicalAlert(val type: String, val message: String)

data class PredictionResponse(
    val date: String?,
    val prediction: Prediction?,             // null si hi ha alerta clínica
    @SerializedName("weather_tomorrow") val weatherTomorrow: WeatherDay?,
    @SerializedName("clinical_alert") val clinicalAlert: ClinicalAlert?,
    val disclaimer: String?,
    val pseudobrot: Pseudobrot? = null,
)

data class Trigger(
    val factor: String,
    val label: String,
    @SerializedName("odds_multiplier") val oddsMultiplier: Double,
    @SerializedName("population_odds_multiplier") val populationOddsMultiplier: Double,
    // Nous (ia-joel, 16:00): canvi de risc realista, en punts percentuals, i frase llesta per mostrar
    @SerializedName("risk_change_pts") val riskChangePts: Double? = null,
    val text: String? = null,
)

data class TriggersResponse(
    @SerializedName("personalization_days") val personalizationDays: Int,
    val triggers: List<Trigger>,
)

data class ExpenseIn(
    val category: String,   // fisioterapia | desplacaments | adaptacions | material | cures_informals | altres
    @SerializedName("amount_eur") val amountEur: Double? = null,
    val hours: Double? = null,   // només per a cures_informals
    val description: String = "",
    val date: String? = null,
    // Qui l'afegeix: "patient" (per defecte) o "clinician" (el metge, sense consentiment -> 403)
    @SerializedName("added_by") val addedBy: String = "patient",
)

/** Una despesa de la llista (GET /patients/{id}/expenses). */
data class Expense(
    val id: Int,
    val date: String,
    val category: String,
    @SerializedName("amount_eur") val amountEur: Double,
    val hours: Double? = null,
    val description: String? = null,
    // "pacient" = afegida pel pacient des de l'app ("app" antic = també pacient);
    // "metge" = afegida per l'equip clínic; "sintetic" = dades d'exemple
    val source: String? = null,
)

data class ExpenseCreated(val id: Int, @SerializedName("amount_eur") val amountEur: Double)

data class AidCost(
    @SerializedName("aid_type") val aidType: String?,
    @SerializedName("request_date") val requestDate: String,
    @SerializedName("resolution_date") val resolutionDate: String?,
    val status: String,   // "resolt" | "en_espera"
    @SerializedName("waiting_days") val waitingDays: Int,
    @SerializedName("legal_max_days") val legalMaxDays: Int,
    @SerializedName("pla_cura_target_days") val plaCuraTargetDays: Int,
    @SerializedName("days_beyond_legal") val daysBeyondLegal: Int,
    @SerializedName("out_of_pocket_before_aid_eur") val outOfPocketBeforeAidEur: Double,
    @SerializedName("out_of_pocket_during_wait_eur") val outOfPocketDuringWaitEur: Double,
    @SerializedName("cost_per_waiting_day_eur") val costPerWaitingDayEur: Double,
    @SerializedName("cost_of_delay_beyond_legal_eur") val costOfDelayBeyondLegalEur: Double,
    @SerializedName("cost_of_delay_beyond_pla_cura_eur") val costOfDelayBeyondPlaCuraEur: Double,
)

data class HiddenCost(
    @SerializedName("total_eur") val totalEur: Double,
    @SerializedName("by_category") val byCategory: Map<String, Double>,
    @SerializedName("informal_care_hours") val informalCareHours: Double,
    val aid: AidCost?,
)

data class Consent(
    @SerializedName("personal_use") val personalUse: Boolean = true,
    @SerializedName("share_with_clinician") val shareWithClinician: Boolean = false,
    @SerializedName("research_anonymized") val researchAnonymized: Boolean = false,
    @SerializedName("environmental_location") val environmentalLocation: Boolean = true,
)

// --- Visor de dades (pacient / metge). Veure docs/API.md, secció "Visor de dades" ---

/** El que registra el pacient a l'app. */
data class PatientDay(
    val fatigue: Int,
    @SerializedName("sleep_hours") val sleepHours: Double,
    val stress: Int,
    val activity: Int,
    val symptoms: List<String> = emptyList(),
    @SerializedName("new_symptom_over_24h") val newSymptomOver24h: Boolean = false,
)

/** El que NO ve del pacient: meteo del lloc on viu. */
data class EnvironmentDay(
    val tmax: Double,
    val tmin: Double,
    val humidity: Double,
    val pressure: Double,
    @SerializedName("daylight_h") val daylightH: Double,
    val source: String,
)

data class ExternalPredictionBrief(val model: String, val probability: Double)

data class TimelineDay(
    val date: String,
    val pacient: PatientDay?,      // null = aquell dia no hi ha registre
    val entorn: EnvironmentDay?,   // null = sense consentiment d'ubicació o sense meteo
    @SerializedName("high_fatigue") val highFatigue: Boolean?,
    @SerializedName("external_predictions") val externalPredictions: List<ExternalPredictionBrief> = emptyList(),
)

data class TimelineSummary(
    @SerializedName("n_days") val nDays: Int,
    @SerializedName("n_logs") val nLogs: Int,
    @SerializedName("adherence_pct") val adherencePct: Double,
    @SerializedName("high_fatigue_days") val highFatigueDays: Int? = null,
    @SerializedName("mean_fatigue") val meanFatigue: Double? = null,
    @SerializedName("mean_sleep_hours") val meanSleepHours: Double? = null,
    @SerializedName("mean_stress") val meanStress: Double? = null,
    @SerializedName("mean_activity") val meanActivity: Double? = null,
    @SerializedName("possible_brot_days") val possibleBrotDays: Int? = null,
    @SerializedName("hot_days") val hotDays: Int? = null,
)

data class TimelineResponse(
    @SerializedName("patient_id") val patientId: String,
    val viewer: String,
    val from: String,
    val to: String,
    @SerializedName("high_fatigue_threshold") val highFatigueThreshold: Int,
    @SerializedName("environment_shared") val environmentShared: Boolean,
    val summary: TimelineSummary,
    val days: List<TimelineDay>,
)

// --- Resum per a la consulta (GET /patients/{id}/clinician-summary). El pacient i el metge veuen el MATEIX ---

data class WeeklyAverage(
    val week: String,
    val fatigue: Double?,
    @SerializedName("sleep_hours") val sleepHours: Double?,
    val stress: Double?,
    val activity: Double?,
)

data class PerceivedItem(
    val trigger: String,
    val label: String,
    @SerializedName("perceived_pct") val perceivedPct: Double?,
    @SerializedName("risk_usual") val riskUsual: Double?,
    @SerializedName("risk_with_change") val riskWithChange: Double?,
    val agreement: String?,   // coincideix | infravalorat | sobrevalorat | poc_rellevant ...
)

data class PerceivedVsModel(
    @SerializedName("n_bad_days") val nBadDays: Int? = null,
    val items: List<PerceivedItem> = emptyList(),
    val insights: List<String> = emptyList(),
)

data class AccuracySummary(
    @SerializedName("n_days") val nDays: Int? = null,
    val hits: Int? = null,
    @SerializedName("hit_rate") val hitRate: Double? = null,
    @SerializedName("bad_days") val badDays: Int? = null,
    @SerializedName("bad_days_anticipated") val badDaysAnticipated: Int? = null,
)

data class ClinicalSummary(
    @SerializedName("period_days") val periodDays: Int,
    @SerializedName("n_logs") val nLogs: Int,
    @SerializedName("adherence_pct") val adherencePct: Double,
    @SerializedName("high_fatigue_days") val highFatigueDays: Int,
    val weekly: List<WeeklyAverage> = emptyList(),
    @SerializedName("symptom_counts") val symptomCounts: Map<String, Int> = emptyMap(),
    val triggers: List<Trigger> = emptyList(),
    @SerializedName("perceived_vs_model") val perceivedVsModel: PerceivedVsModel? = null,
    val accuracy: AccuracySummary? = null,
    val trend: TrendAlert? = null,   // alerta de canvi de tendència (pot ser null si el backend no la calcula)
)

// --- Semàfor de la setmana (GET /patients/{id}/prediction/week) ---

data class PseudobrotBrief(val probability: Double?, @SerializedName("risk_level") val riskLevel: String?)

data class WeekDay(
    val date: String,
    val weekday: String,                                   // "dilluns"...
    val probability: Double,
    @SerializedName("risk_level") val riskLevel: String,   // baix | moderat | alt
    val reasons: List<String> = emptyList(),
    @SerializedName("weather_reasons") val weatherReasons: List<String> = emptyList(),
    val tmax: Double?,
    val tmin: Double?,
    @SerializedName("based_on") val basedOn: String?,      // "registre d'avui" | "últim registre (dd/mm)" | "dia habitual"
    val pseudobrot: PseudobrotBrief? = null,
)

data class WeekResponse(
    val days: List<WeekDay> = emptyList(),
    @SerializedName("best_days") val bestDays: List<String> = emptyList(),
    @SerializedName("risky_days") val riskyDays: List<String> = emptyList(),
    @SerializedName("plan_message") val planMessage: String? = null,
    @SerializedName("as_of") val asOf: String? = null,
    @SerializedName("demo_mode") val demoMode: Boolean = false,
    @SerializedName("clinical_alert") val clinicalAlert: ClinicalAlert? = null,
    val disclaimer: String? = null,
)

// --- Alerta de canvi de tendència (GET /patients/{id}/trend; també dins de clinician-summary) ---

data class TrendPoint(
    val date: String,
    val expected: Double,                                  // probabilitat esperada de dia dolent
    @SerializedName("observed_high") val observedHigh: Int, // 1 si ha estat un dia dolent
    val cusum: Double,
)

data class TrendAlert(
    val alert: Boolean = false,
    val level: String = "cap",                             // consultar | observar | cap
    @SerializedName("days_worse") val daysWorse: Int = 0,
    @SerializedName("expected_bad_days") val expectedBadDays: Double = 0.0,
    @SerializedName("excess_bad_days") val excessBadDays: Double = 0.0,
    val since: String? = null,
    @SerializedName("window_days") val windowDays: Int = 21,
    val series: List<TrendPoint> = emptyList(),
    val message: String = "",
)

data class ClinicianPatient(
    @SerializedName("patient_id") val patientId: String,
    val sex: String?,
    val age: Int?,
    val edss: Double?,
    @SerializedName("last_log") val lastLog: String?,
    @SerializedName("logs_last_30d") val logsLast30d: Int,
    @SerializedName("mean_fatigue_30d") val meanFatigue30d: Double?,
    @SerializedName("high_fatigue_days_30d") val highFatigueDays30d: Int,
    @SerializedName("possible_brot_30d") val possibleBrot30d: Boolean,
    // Alerta de canvi de tendència: consultar | observar | cap (null si el backend no la calcula)
    @SerializedName("trend_level") val trendLevel: String? = null,
)

// --- Perfil del pacient (GET/PUT /patients/{id}/profile). Ajusta les prediccions des del primer dia ---

/**
 * EDSS (discapacitat, 0-10; el posa l'equip d'EM), nombre d'altres malalties cròniques,
 * PHQ-2 (estat d'ànim, 0-6) i GAD-2 (ansietat, 0-6). null = encara no respost.
 * notes = missatges suaus si PHQ-2 ≥ 3 o GAD-2 ≥ 3 (parlar-ne amb l'equip d'EM).
 */
data class PatientProfile(
    val edss: Double? = null,
    val comorbidities: Int? = null,
    val phq2: Int? = null,
    val gad2: Int? = null,
    val complete: Boolean = false,
    @SerializedName("baseline_shift") val baselineShift: Double? = null,
    val notes: List<String> = emptyList(),
    val message: String? = null,
)

/** Només s'actualitzen els camps no nuls (Gson no envia els null). */
data class ProfileIn(
    val edss: Double? = null,           // 0-10
    val comorbidities: Int? = null,     // 0-20
    val phq2: Int? = null,              // 0-6
    val gad2: Int? = null,              // 0-6
)

// ---------------------------------------------------------------------------
// Endpoints
// ---------------------------------------------------------------------------

/** Dades bàsiques d'un pacient (GET /patients/{id}). Serveix per comprovar el codi en entrar. */
data class PatientInfo(
    @SerializedName("patient_id") val patientId: String,
    val sex: String? = null,
    val age: Int? = null,
    val edss: Double? = null,
    @SerializedName("n_logs") val nLogs: Int? = null,
    @SerializedName("streak_days") val streakDays: Int? = null,
)

interface EmApi {
    @GET("patients/{id}")
    suspend fun getPatient(@Path("id") id: String): PatientInfo

    @POST("patients/{id}/logs")
    suspend fun addLog(@Path("id") id: String, @Body log: DailyLogIn): LogResponse

    /** viewer = "patient" (per defecte) o "clinician" (el metge rep 403 si no hi ha consentiment). */
    @GET("patients/{id}/prediction/tomorrow")
    suspend fun predictTomorrow(
        @Path("id") id: String,
        @Query("viewer") viewer: String = "patient",
    ): PredictionResponse

    @GET("patients/{id}/triggers")
    suspend fun triggers(
        @Path("id") id: String,
        @Query("viewer") viewer: String = "patient",
    ): TriggersResponse

    @GET("patients/{id}/expenses")
    suspend fun expenses(@Path("id") id: String): List<Expense>

    @POST("patients/{id}/expenses")
    suspend fun addExpense(@Path("id") id: String, @Body e: ExpenseIn): ExpenseCreated

    @GET("patients/{id}/hidden-cost")
    suspend fun hiddenCost(
        @Path("id") id: String,
        @Query("viewer") viewer: String = "patient",
    ): HiddenCost

    @GET("patients/{id}/consent")
    suspend fun getConsent(
        @Path("id") id: String,
        @Query("viewer") viewer: String = "patient",
    ): Consent

    /** Només el pacient pot canviar el consentiment (sense viewer). */

    @PUT("patients/{id}/consent")
    suspend fun setConsent(@Path("id") id: String, @Body c: Consent): Consent

    /** viewer = "patient" o "clinician" (el metge rep 403 si no hi ha consentiment). */
    @GET("patients/{id}/timeline")
    suspend fun timeline(
        @Path("id") id: String,
        @Query("days") days: Int,
        @Query("viewer") viewer: String,
    ): TimelineResponse

    @GET("patients/{id}/prediction/week")
    suspend fun predictWeek(
        @Path("id") id: String,
        @Query("viewer") viewer: String = "patient",
        @Query("as_of") asOf: String? = null,   // mode demo: p. ex. "2026-07-10" (setmana de calor)
    ): WeekResponse

    @GET("patients/{id}/trend")
    suspend fun trend(
        @Path("id") id: String,
        @Query("viewer") viewer: String = "patient",
    ): TrendAlert

    @GET("clinician/patients")
    suspend fun clinicianPatients(): List<ClinicianPatient>

    /** viewer = "patient" (sempre permès: és el seu resum) o "clinician" (cal consentiment, si no 403). */
    @GET("patients/{id}/clinician-summary")
    suspend fun clinicalSummary(
        @Path("id") id: String,
        @Query("days") days: Int,
        @Query("viewer") viewer: String,
    ): ClinicalSummary

    /** viewer = "patient" o "clinician" (el metge rep 403 si no hi ha consentiment). */
    @GET("patients/{id}/profile")
    suspend fun getProfile(
        @Path("id") id: String,
        @Query("viewer") viewer: String = "patient",
    ): PatientProfile

    /** El pacient desa el seu perfil (només els camps no nuls). 422 si un valor és fora de rang. */
    @PUT("patients/{id}/profile")
    suspend fun setProfile(@Path("id") id: String, @Body body: ProfileIn): PatientProfile
}

object ApiClient {
    /** Pacient actual. El fixa la pantalla d'entrada (LoginScreen); per defecte, el de la demo. */
    var patientId: String = BuildConfig.PATIENT_ID

    val api: EmApi by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(EmApi::class.java)
    }
}
