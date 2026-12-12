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
)

data class LogResponse(
    val saved: Boolean,
    @SerializedName("streak_days") val streakDays: Int,
    @SerializedName("total_logs") val totalLogs: Int,
    @SerializedName("model_personalization_pct") val modelPersonalizationPct: Int,
    val message: String,
)

data class Reason(val factor: String, val text: String, val effect: Double)

data class Prediction(
    val probability: Double,
    @SerializedName("risk_level") val riskLevel: String,   // "baix" | "moderat" | "alt"
    val reasons: List<Reason>,
    val protective: List<Reason>,
    @SerializedName("personalization_days") val personalizationDays: Int,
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
)

data class Trigger(
    val factor: String,
    val label: String,
    @SerializedName("odds_multiplier") val oddsMultiplier: Double,
    @SerializedName("population_odds_multiplier") val populationOddsMultiplier: Double,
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

// ---------------------------------------------------------------------------
// Endpoints
// ---------------------------------------------------------------------------

interface EmApi {
    @POST("patients/{id}/logs")
    suspend fun addLog(@Path("id") id: String, @Body log: DailyLogIn): LogResponse

    @GET("patients/{id}/prediction/tomorrow")
    suspend fun predictTomorrow(@Path("id") id: String): PredictionResponse

    @GET("patients/{id}/triggers")
    suspend fun triggers(@Path("id") id: String): TriggersResponse

    @POST("patients/{id}/expenses")
    suspend fun addExpense(@Path("id") id: String, @Body e: ExpenseIn): ExpenseCreated

    @GET("patients/{id}/hidden-cost")
    suspend fun hiddenCost(@Path("id") id: String): HiddenCost

    @GET("patients/{id}/consent")
    suspend fun getConsent(@Path("id") id: String): Consent

    @PUT("patients/{id}/consent")
    suspend fun setConsent(@Path("id") id: String, @Body c: Consent): Consent
}

object ApiClient {
    val patientId: String = BuildConfig.PATIENT_ID

    val api: EmApi by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(EmApi::class.java)
    }
}
