package cat.bitsxlamarato.emday.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.ClinicalAlert
import cat.bitsxlamarato.emday.data.Prediction
import cat.bitsxlamarato.emday.data.PredictionResponse
import cat.bitsxlamarato.emday.data.Pseudobrot
import cat.bitsxlamarato.emday.data.WhatIfScenario
import cat.bitsxlamarato.emday.data.Reason
import cat.bitsxlamarato.emday.data.Trigger
import cat.bitsxlamarato.emday.data.TriggersResponse
import cat.bitsxlamarato.emday.data.WeatherDay
import cat.bitsxlamarato.emday.data.WeekDay
import cat.bitsxlamarato.emday.data.WeekResponse
import cat.bitsxlamarato.emday.ui.theme.EmAccentCard
import cat.bitsxlamarato.emday.ui.theme.EmCard
import cat.bitsxlamarato.emday.ui.theme.EmColors
import cat.bitsxlamarato.emday.ui.theme.LocalSimpleMode
import cat.bitsxlamarato.emday.ui.theme.EmPill
import cat.bitsxlamarato.emday.ui.theme.EmScreenHeader
import cat.bitsxlamarato.emday.ui.theme.EmShapes
import cat.bitsxlamarato.emday.ui.theme.riskColor
import cat.bitsxlamarato.emday.ui.theme.riskLabel
import retrofit2.HttpException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Pantalla "Demà": risc de fatiga previst, per què, què pots fer i desencadenants personals.
// ---------------------------------------------------------------------------

private val TmLocale: Locale = Locale.forLanguageTag("ca-ES")
private val TmProtective = EmColors.RiskLow

/** Mode demo del semàfor setmanal: una setmana de calor real (juliol de 2026) amb meteo històrica. */
private const val TmDemoAsOf = "2026-07-10"

/** Els 3 estats possibles de la pantalla. */
private sealed interface TomorrowState {
    data object Loading : TomorrowState

    /** [calm] = no és cap fallada (p. ex. encara no hi ha registres): to tranquil, sense vermell. */
    data class Error(val message: String, val calm: Boolean = false) : TomorrowState
    data class Loaded(
        val prediction: PredictionResponse,
        val triggers: TriggersResponse?,   // null si no s'han pogut carregar (la predicció es mostra igualment)
    ) : TomorrowState
}

/** Pantalla "Demà": risc de fatiga previst, motius i desencadenants personals. */
@Composable
fun TomorrowScreen(
    modifier: Modifier = Modifier,
    patientId: String = ApiClient.patientId,
    viewer: String = "patient",
) {
    val isClinician = viewer == "clinician"
    val simple = LocalSimpleMode.current
    // L'estat és de cada pacient: si canvia el pacient (app del metge), es reinicia
    var state by remember(patientId, viewer) { mutableStateOf<TomorrowState>(TomorrowState.Loading) }
    // Cada cop que aquest número canvia, el LaunchedEffect torna a carregar (botó "Torna-ho a provar")
    var reloadKey by remember { mutableIntStateOf(0) }

    // Semàfor de la setmana: es carrega a part; si falla (409 sense registres, xarxa...) només amaguem la targeta
    var week by remember(patientId, viewer) { mutableStateOf<WeekResponse?>(null) }
    // Mode demo (mantenir premut el títol "La setmana"): setmana passada amb meteo real (p. ex. onada de calor)
    var weekAsOf by remember(patientId, viewer) { mutableStateOf<String?>(null) }
    // true mentre es carrega una setmana nova (p. ex. en activar la demo): `week` encara és l'anterior
    var weekLoading by remember(patientId, viewer) { mutableStateOf(false) }
    LaunchedEffect(patientId, viewer, reloadKey, weekAsOf) {
        weekLoading = true
        val asOf = weekAsOf
        val result = try {
            ApiClient.api.predictWeek(patientId, viewer, asOf)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (asOf != null && (result == null || result.days.isNullOrEmpty() || result.clinicalAlert != null)) {
            // La demo no es pot mostrar: tornem a la setmana real. Si no, la targeta desapareixeria
            // i ja no es podria desactivar la demo (el gest és al títol de la targeta).
            weekAsOf = null
        } else {
            week = result
            weekLoading = false
        }
    }

    // S'executa la primera vegada que es mostra la pantalla (i quan canvia el pacient, el visor o reloadKey)
    LaunchedEffect(patientId, viewer, reloadKey) {
        state = TomorrowState.Loading
        state = try {
            val prediction = ApiClient.api.predictTomorrow(patientId, viewer)
            // Els desencadenants són secundaris: si fallen, mostrem igualment la predicció
            val triggers = try {
                ApiClient.api.triggers(patientId, viewer)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            TomorrowState.Loaded(prediction, triggers)
        } catch (e: CancellationException) {
            throw e   // pantalla tancada o pacient canviat: no és un error
        } catch (e: HttpException) {
            when (e.code()) {
                403 -> TomorrowState.Error(
                    "Aquesta persona no ha donat consentiment per compartir les dades amb l'equip clínic."
                )
                // 409: encara no hi ha cap registre (persona nova). No és cap error.
                409 -> TomorrowState.Error(
                    if (isClinician) {
                        "Aquest pacient encara no té cap registre: no es pot calcular la previsió."
                    } else {
                        "Encara no hi ha cap registre. Fes el registre d'avui i et direm com pot anar demà."
                    },
                    calm = true,
                )
                else -> TomorrowState.Error("No s'han pogut carregar les dades (error ${e.code()}).")
            }
        } catch (e: Exception) {
            TomorrowState.Error(
                "No s'han pogut carregar les dades. Comprova que el backend està en marxa a " +
                    "10.0.2.2:8000 (${e.message ?: "error desconegut"})."
            )
        }
    }

    when (val s = state) {
        TomorrowState.Loading -> {
            Column(
                modifier = modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text(
                    "Calculant com serà demà…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        is TomorrowState.Error -> {
            // Sense registres encara (calm): to neutre; fallada real: vermell
            val tone = if (s.calm) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
            Box(modifier = modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                EmCard {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(56.dp).clip(CircleShape)
                                .background(tone.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (s.calm) Icons.Filled.Info else Icons.Filled.Warning,
                                contentDescription = null,
                                tint = tone,
                            )
                        }
                        Text(
                            s.message,
                            color = if (s.calm) MaterialTheme.colorScheme.onSurface else tone,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Button(
                            onClick = { reloadKey++ },
                            modifier = if (simple) Modifier.fillMaxWidth().heightIn(min = 56.dp) else Modifier,
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Torna-ho a provar")
                        }
                    }
                }
            }
        }

        is TomorrowState.Loaded -> if (simple) {
            // Mode simple: res de spinners; mentre es carrega una setmana nova no ensenyem l'anterior
            SimpleTomorrow(
                p = s.prediction,
                week = tmVisibleWeek(week, s.prediction)?.takeIf { !weekLoading },
                isClinician = isClinician,
                modifier = modifier,
                onToggleDemo = { weekAsOf = if (weekAsOf == null) TmDemoAsOf else null },
            )
        } else {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val p = s.prediction
                EmScreenHeader(
                    title = "Demà",
                    subtitle = tmLongDate(p.date)?.let { "Previsió per a $it" } ?: "Previsió de fatiga",
                )
                if (isClinician) {
                    EmPill("Vista de l'equip clínic · només lectura", EmColors.Teal)
                }

                if (p.clinicalAlert != null) {
                    // Alerta clínica: té prioritat i NO mostrem la predicció
                    AlertHero(p.clinicalAlert, isClinician)
                } else {
                    PredictionContent(p, isClinician)
                }

                // Semàfor de la setmana (amagat si hi ha alerta clínica o si no s'ha pogut carregar)
                tmVisibleWeek(week, p)?.let { w ->
                    WeekCard(
                        week = w,
                        isClinician = isClinician,
                        loading = weekLoading,
                        onToggleDemo = { weekAsOf = if (weekAsOf == null) TmDemoAsOf else null },
                    )
                }

                // Desencadenants personals (si no s'han pogut carregar, simplement no hi són)
                s.triggers?.let { TriggersCard(it.triggers.orEmpty(), isClinician) }

                // Avís legal / mèdic
                tmDisclaimer(p.disclaimer, isClinician)?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Mode simple: només l'essencial, una columna, frases curtes i molt contrast
// ---------------------------------------------------------------------------

/** Frase senzilla segons el nivell de risc (a l'equip clínic, en 3a persona i sense consells). */
private fun tmSimpleSentence(level: String?, isClinician: Boolean): String = when (level) {
    "alt" -> if (isClinician) "Demà pot ser un dia difícil per al pacient." else "Demà pot ser un dia difícil. Reserva energia i descansa."
    "moderat" -> if (isClinician) "Demà pot ser un dia cansat per al pacient." else "Demà pot ser un dia cansat. Fes pauses."
    else -> if (isClinician) "Demà el pacient probablement es trobarà bé." else "Demà probablement et trobaràs bé."
}

@Composable
private fun SimpleTomorrow(
    p: PredictionResponse,
    week: WeekResponse?,
    isClinician: Boolean,
    modifier: Modifier,
    onToggleDemo: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        EmScreenHeader(title = "Demà", subtitle = tmLongDate(p.date))
        if (isClinician) {
            EmPill("Vista de l'equip clínic · només lectura", EmColors.Teal)
        }

        val prediction = p.prediction
        if (p.clinicalAlert != null) {
            // Alerta clínica: substitueix la predicció
            EmAccentCard(EmColors.RiskHigh) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = EmColors.RiskHigh,
                        modifier = Modifier.size(32.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("Atenció", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                Text(
                    tmAlertMessage(p.clinicalAlert, isClinician),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (isClinician) "Cal valoració de l'equip clínic." else "Parla'n amb el teu equip d'EM.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else if (prediction != null) {
            val color = riskColor(prediction.riskLevel)
            EmAccentCard(color) {
                Text(
                    riskLabel(prediction.riskLevel),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${tmPct(prediction.probability)} %",
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(tmSimpleSentence(prediction.riskLevel, isClinician), style = MaterialTheme.typography.titleLarge)
            }

            prediction.reasons.orEmpty().firstOrNull()?.text?.takeIf { it.isNotBlank() }?.let {
                SimpleBlock("El motiu principal", it)
            }
            // El consell del servidor parla al pacient ("Avui has fet molt…")
            prediction.tips?.firstOrNull { it.isNotBlank() }?.let {
                SimpleBlock(if (isClinician) "Consell que rep el pacient" else "Un consell", it)
            }
            if (p.pseudobrot?.riskLevel == "alt") {
                Text(
                    "Atenció a la calor: els símptomes poden empitjorar una estona.",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Semàfor de la setmana, en versió mínima (ja ve filtrat: sense alerta clínica i amb dies)
        week?.let { SimpleWeek(it, isClinician, onToggleDemo) }

        tmDisclaimer(p.disclaimer, isClinician)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SimpleBlock(title: String, text: String) {
    EmCard {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * "Aquesta setmana": la frase del pla i una línia per dia ("dilluns — Risc baix"). Sense percentatges.
 * Mantenir premut el títol també activa/desactiva la demo (si s'ha activat en mode detallat, aquí es pot treure).
 */
@Composable
private fun SimpleWeek(week: WeekResponse, isClinician: Boolean, onToggleDemo: () -> Unit) {
    val toggleDemo by rememberUpdatedState(onToggleDemo)
    EmCard {
        Text(
            "Aquesta setmana",
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) { detectTapGestures(onLongPress = { toggleDemo() }) },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        if (week.demoMode) {
            Text(
                tmDemoLabel(week.asOf),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        week.planMessage?.takeIf { it.isNotBlank() }?.let {
            if (isClinician) {
                // La frase del servidor parla al pacient ("Reserva les activitats…")
                Text(
                    "Pla suggerit al pacient",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(it, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(4.dp))
        val tomorrow = tmNextDay(week.asOf)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            week.days.orEmpty().forEach { d ->
                val name = tmWeekdayName(d) + if (d.date == tomorrow) " (demà)" else ""
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(riskColor(d.riskLevel)))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "$name — ${riskLabel(d.riskLevel)}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (d.riskLevel == "alt") FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Alerta clínica (p. ex. símptoma nou > 24 h): substitueix tota la predicció
// ---------------------------------------------------------------------------

@Composable
private fun AlertHero(alert: ClinicalAlert, isClinician: Boolean) {
    EmAccentCard(EmColors.RiskHigh) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = EmColors.RiskHigh)
            Spacer(Modifier.width(12.dp))
            Text("Atenció", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        Text(
            tmAlertMessage(alert, isClinician),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            if (isClinician) {
                "No es mostra la previsió de fatiga ni la de la setmana: cal valoració de l'equip clínic."
            } else {
                "Avui no mostrem la previsió de fatiga: el més important és que en parlis amb el teu equip d'EM."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------
// Predicció
// ---------------------------------------------------------------------------

@Composable
private fun PredictionContent(response: PredictionResponse, isClinician: Boolean) {
    val prediction = response.prediction ?: return   // per seguretat: sense predicció no pintem res

    RiskHero(prediction, isClinician)
    response.weatherTomorrow?.let { WeatherCard(it) }
    if (prediction.reasons.orEmpty().isNotEmpty() || prediction.protective.orEmpty().isNotEmpty()) {
        ReasonsCard(prediction)
    }
    prediction.tips?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let { TipsCard(it, isClinician) }
    prediction.whatIf?.filter { !it.text.isNullOrBlank() && it.probability != null }
        ?.takeIf { it.isNotEmpty() }
        ?.let { WhatIfCard(it, prediction.probability, isClinician) }
    response.pseudobrot?.let { PseudobrotCard(it, isClinician) }
}

/** Targeta principal tranquil·la: fons tenyit suau amb el color del risc i text fosc. */
@Composable
private fun RiskHero(prediction: Prediction, isClinician: Boolean) {
    val low = prediction.interval?.low
    val high = prediction.interval?.high
    val color = riskColor(prediction.riskLevel)
    EmAccentCard(color) {
        Text(
            "Risc de fatiga demà",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            RiskGauge(prediction.probability, low, high, color)
            Spacer(Modifier.width(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    riskLabel(prediction.riskLevel),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (low != null && high != null) {
                    Text(
                        "Probablement entre ${tmPct(low)}% i ${tmPct(high)}%",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                prediction.confidence?.label?.let {
                    Text(
                        "Confiança: $it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        // El missatge del servidor parla al pacient ("et coneixem bé"): a l'equip clínic n'hi ha prou amb l'etiqueta
        prediction.confidence?.message?.takeIf { it.isNotBlank() && !isClinician }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            "Personalitzat amb ${prediction.personalizationDays} dies de registres",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Indicador circular (arc de 270°), fi i amb el color del risc sobre una pista clara. */
@Composable
private fun RiskGauge(probability: Double, low: Double?, high: Double?, color: Color) {
    val target = probability.toFloat().coerceIn(0f, 1f)
    val anim = remember { Animatable(target) }
    LaunchedEffect(target) {
        anim.animateTo(target, tween(durationMillis = 400, easing = FastOutSlowInEasing))
    }
    Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val inset = stroke / 2 + 2.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            val start = 135f
            val sweep = 270f
            // Pista
            drawArc(
                color = color.copy(alpha = 0.12f), startAngle = start, sweepAngle = sweep,
                useCenter = false, topLeft = topLeft, size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            // Interval de confiança (franja clara)
            if (low != null && high != null && high > low) {
                val l = low.toFloat().coerceIn(0f, 1f)
                val h = high.toFloat().coerceIn(0f, 1f)
                drawArc(
                    color = color.copy(alpha = 0.25f), startAngle = start + sweep * l,
                    sweepAngle = sweep * (h - l), useCenter = false, topLeft = topLeft, size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Butt),
                )
            }
            // Valor
            if (anim.value > 0f) {
                drawArc(
                    color = color, startAngle = start, sweepAngle = sweep * anim.value,
                    useCenter = false, topLeft = topLeft, size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "${(anim.value * 100).roundToInt()}%",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "probabilitat",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Temps de demà
// ---------------------------------------------------------------------------

@Composable
private fun WeatherCard(w: WeatherDay) {
    EmCard(title = "El temps de demà") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            WeatherStat("${w.tmax.roundToInt()}° / ${w.tmin.roundToInt()}°", "màx / mín")
            WeatherStat("${w.humidity.roundToInt()}%", "humitat")
            WeatherStat("${tmOne(w.daylightH)} h", "de llum")
            WeatherStat("${w.pressure.roundToInt()}", "hPa")
        }
    }
}

@Composable
private fun WeatherStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------------------
// Per què: motius que pugen el risc i factors a favor
// ---------------------------------------------------------------------------

@Composable
private fun ReasonsCard(prediction: Prediction) {
    // orEmpty(): Gson pot deixar les llistes a null si el camp no ve
    val reasons = prediction.reasons.orEmpty()
    val protective = prediction.protective.orEmpty()
    val maxEffect = (reasons + protective).maxOfOrNull { abs(it.effect) }
        ?.takeIf { it > 0 } ?: 1.0
    EmCard(title = "Per què?") {
        if (reasons.isNotEmpty()) {
            Text(
                "Pugen el risc",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            reasons.forEach { EffectRow(it.text, abs(it.effect) / maxEffect, EmColors.TextMuted) }
        }
        if (protective.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "A favor",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            protective.forEach { EffectRow(it.text, abs(it.effect) / maxEffect, TmProtective.copy(alpha = 0.6f)) }
        }
    }
}

@Composable
private fun EffectRow(text: String, fraction: Double, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        Box(
            Modifier.fillMaxWidth().height(4.dp).clip(EmShapes.Pill).background(color.copy(alpha = 0.12f))
        ) {
            Box(
                Modifier.fillMaxHeight()
                    .fillMaxWidth(fraction.toFloat().coerceIn(0.04f, 1f))
                    .clip(EmShapes.Pill)
                    .background(color.copy(alpha = 0.55f))
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Consells i escenaris "I si…?"
// ---------------------------------------------------------------------------

@Composable
private fun TipsCard(tips: List<String>, isClinician: Boolean) {
    EmAccentCard(EmColors.Teal) {
        Text(
            when {
                // Els consells del servidor parlen al pacient ("Avui has fet molt…")
                isClinician -> if (tips.size == 1) "Consell que rep el pacient" else "Consells que rep el pacient"
                tips.size == 1 -> "Consell per a avui"
                else -> "Consells per a avui"
            },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = EmColors.Teal,
        )
        tips.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun WhatIfCard(items: List<WhatIfScenario>, base: Double, isClinician: Boolean) {
    EmCard(title = "I si…?") {
        Text(
            if (isClinician) {
                // Els escenaris del servidor parlen al pacient ("Si aquesta nit només dorms…")
                "Escenaris que veu el pacient (risc de demà ara ${tmPct(base)}%)"
            } else {
                "Com canviaria el teu risc de demà (ara ${tmPct(base)}%)"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        items.forEach { w ->
            val prob = w.probability ?: return@forEach
            val delta = w.delta ?: (prob - base)
            val pts = (delta * 100).roundToInt()
            val deltaColor = when {
                pts <= -1 -> TmProtective
                pts >= 1 -> EmColors.RiskHigh
                else -> EmColors.TextMuted
            }
            Surface(
                shape = EmShapes.Inner,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        w.text ?: "",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            "${tmPct(prob)}%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            when {
                                pts > 0 -> "+$pts " + if (pts == 1) "punt" else "punts"
                                pts < 0 -> "$pts " + if (pts == -1) "punt" else "punts"
                                else -> "sense canvi"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = deltaColor,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Pseudobrot (fenomen d'Uhthoff)
// ---------------------------------------------------------------------------

@Composable
private fun PseudobrotCard(pb: Pseudobrot, isClinician: Boolean) {
    if (pb.message.isNullOrBlank() && pb.probability == null) return
    var expanded by remember { mutableStateOf(false) }
    val color = riskColor(pb.riskLevel)
    // El missatge del servidor aconsella al pacient ("Mantén-te fresc"): a l'equip clínic, un de neutre
    val message = if (isClinician && pb.riskLevel != null) "${riskLabel(pb.riskLevel)} de pseudobrot demà." else pb.message
    EmCard(modifier = Modifier.animateContentSize(tween(200))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Pseudobrot (Uhthoff)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                message?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            pb.probability?.let {
                Spacer(Modifier.width(8.dp))
                EmPill("${tmPct(it)}%", color)
            }
        }
        pb.reasons?.filter { it.text.isNotBlank() }?.forEach {
            Text("• ${it.text}", style = MaterialTheme.typography.bodyMedium)
        }
        // L'explicació és per al pacient ("contacta amb el teu equip d'EM"): no cal a l'equip clínic
        if (!isClinician && !pb.info.isNullOrBlank()) {
            // Zona tàctil d'almenys 48 dp (abans el text sol feia ~36 dp)
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(EmShapes.Inner)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    if (expanded) "Amaga l'explicació" else "Què és un pseudobrot?",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                Text(pb.info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Semàfor de la setmana (GET /patients/{id}/prediction/week)
// ---------------------------------------------------------------------------

/**
 * Targeta tranquil·la: la frase del pla, una fila de 7 columnes (dia, punt de color, % i màxima)
 * i, en tocar un dia, els seus motius. Mantenir premut el títol activa/desactiva el mode demo.
 */
@Composable
private fun WeekCard(week: WeekResponse, isClinician: Boolean, loading: Boolean, onToggleDemo: () -> Unit) {
    val days = week.days.orEmpty()
    val toggleDemo by rememberUpdatedState(onToggleDemo)
    var selected by remember(week) { mutableStateOf<String?>(null) }
    val selectedDay = days.firstOrNull { it.date == selected }

    EmCard(modifier = Modifier.animateContentSize(tween(200))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "La setmana",
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { toggleDemo() }) },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            // S'està carregant una setmana nova (p. ex. en activar/desactivar la demo): el que es veu és l'anterior
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp).semantics { contentDescription = "Actualitzant la setmana" },
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (week.demoMode) {
            EmPill(tmDemoLabel(week.asOf), EmColors.Teal)
        }
        week.planMessage?.takeIf { it.isNotBlank() }?.let {
            if (isClinician) {
                // La frase del servidor parla al pacient ("Reserva les activitats…")
                Text(
                    "Pla suggerit al pacient",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(it, style = MaterialTheme.typography.bodyLarge)
        }

        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            days.forEach { d ->
                WeekDayCell(
                    d = d,
                    isSelected = d.date == selected,
                    modifier = Modifier.weight(1f),
                    onClick = { selected = if (selected == d.date) null else d.date },
                )
            }
        }

        if (selectedDay != null) {
            WeekDayDetails(selectedDay, isClinician)
        } else {
            Text(
                "Toca un dia per veure'n els motius.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Dies sense registre: es calculen suposant un dia habitual
        val habitual = days.count { it.basedOn == "dia habitual" }
        if (habitual > 0) {
            val whose = if (isClinician) "del pacient" else "teu"
            // El primer dia: "registre d'avui" o "últim registre (dd/mm)" si avui encara no n'hi ha
            val firstLog = tmLogPhrase(days.first().basedOn, isClinician)
            val text = if (firstLog != null && habitual == days.size - 1) {
                "El primer dia es calcula amb $firstLog; a partir del 2n dia es suposa un dia habitual $whose."
            } else {
                "Els dies sense registre suposen un dia habitual $whose."
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // Pseudobrot: només si el risc és alt, com a nota breu
        val hot = days.filter { it.pseudobrot?.riskLevel == "alt" }
        if (hot.isNotEmpty()) {
            val which = if (hot.size == days.size) "tota la setmana" else tmJoin(hot.map { tmWeekdayName(it) })
            Text(
                "Atenció a la calor ($which): risc de pseudobrot, un empitjorament temporal dels símptomes.",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        week.disclaimer?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Una columna del semàfor: "dl", "14", punt de color, "33%" i "16°". */
@Composable
private fun WeekDayCell(d: WeekDay, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val description = "${tmDayTitle(d)}: ${riskLabel(d.riskLevel).lowercase(TmLocale)}, ${tmPct(d.probability)}%"
    Column(
        modifier = modifier
            .clip(EmShapes.Inner)
            .background(if (isSelected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable(onClickLabel = if (isSelected) "Amaga els motius" else "Mostra els motius", onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                selected = isSelected
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            tmShortWeekday(d),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(tmDayOfMonth(d.date), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Box(Modifier.padding(vertical = 2.dp).size(10.dp).clip(CircleShape).background(riskColor(d.riskLevel)))
        Text(
            "${tmPct(d.probability)}%",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        d.tmax?.let {
            Text(
                "${it.roundToInt()}°",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Detall del dia tocat: motius (inclosos els del temps), temperatures i en què es basa. */
@Composable
private fun WeekDayDetails(d: WeekDay, isClinician: Boolean) {
    Surface(
        shape = EmShapes.Inner,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tmDayTitle(d),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                EmPill("${riskLabel(d.riskLevel)} · ${tmPct(d.probability)}%", riskColor(d.riskLevel))
            }
            // `reasons` ja inclou els del temps; els unim igualment per si el servidor els separa.
            // `?: emptyList()`: Gson pot deixar llistes a null si el camp no ve
            @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
            val reasons = ((d.reasons ?: emptyList()) + (d.weatherReasons ?: emptyList()))
                .filter { it.isNotBlank() }.distinct()
            if (reasons.isEmpty()) {
                Text(
                    "Cap motiu destacat.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
            val temps = listOfNotNull(
                d.tmax?.let { "màx. ${it.roundToInt()}°" },
                d.tmin?.let { "mín. ${it.roundToInt()}°" },
            )
            if (temps.isNotEmpty()) {
                Text(
                    "Temperatura: ${temps.joinToString(" · ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (d.basedOn) {
                "dia habitual" -> if (isClinician) "Sense registre: es suposa un dia habitual del pacient." else "Sense registre: es suposa un dia habitual teu."
                // "registre d'avui" o "últim registre (dd/mm)"
                else -> tmLogPhrase(d.basedOn, isClinician)?.let { "Calculat amb $it." }
            }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (d.pseudobrot?.riskLevel == "alt") {
                Text(
                    "Atenció a la calor: risc de pseudobrot (els símptomes poden empitjorar una estona).",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Desencadenants personals
// ---------------------------------------------------------------------------

/** Llista dels desencadenants que realment augmenten el risc (> 1 punt percentual). */
@Composable
private fun TriggersCard(triggers: List<Trigger>, isClinician: Boolean) {
    // Si el servidor ja envia el canvi de risc en punts, el fem servir; si no (backend antic), el multiplicador.
    val relevant = triggers.filter { t ->
        t.riskChangePts?.let { it > 1.0 } ?: (t.oddsMultiplier > 1.05)
    }   // mantenim l'ordre del servidor
    EmCard(title = if (isClinician) "Desencadenants personals" else "Els teus desencadenants") {
        if (relevant.isEmpty()) {
            Text(
                "Encara no hem trobat cap desencadenant clar.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@EmCard
        }
        val maxPct = relevant.mapNotNull { tmParseRisk(it)?.second }.maxOrNull()?.takeIf { it > 0 } ?: 1
        relevant.forEachIndexed { i, t ->
            if (i > 0) Spacer(Modifier.height(4.dp))
            TriggerRow(t, maxPct, isClinician)
        }
    }
}

@Composable
private fun TriggerRow(t: Trigger, maxPct: Int, isClinician: Boolean) {
    val risk = tmParseRisk(t)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(EmColors.Orange))
            Spacer(Modifier.width(8.dp))
            Text(t.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            t.riskChangePts?.let {
                val pts = it.roundToInt()
                Spacer(Modifier.width(8.dp))
                EmPill("+$pts " + if (pts == 1) "punt" else "punts", EmColors.Orange)
            }
        }
        if (risk != null) {
            // Barra: part fosca = risc habitual, part taronja = risc amb el desencadenant
            val (from, to) = risk
            Box(Modifier.fillMaxWidth().height(6.dp).clip(EmShapes.Pill).background(EmColors.OrangeContainer)) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth((to.toFloat() / maxPct).coerceIn(0.03f, 1f))
                        .clip(EmShapes.Pill).background(EmColors.OrangeLight)
                )
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth((from.toFloat() / maxPct).coerceIn(0.02f, 1f))
                        .clip(EmShapes.Pill).background(EmColors.Orange)
                )
            }
        }
        Text(
            riskText(t, isClinician),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Extreu "del 2% al 14%" del text del servidor (per dibuixar la barra). */
private fun tmParseRisk(t: Trigger): Pair<Int, Int>? {
    val m = Regex("del (\\d+)% al (\\d+)%").find(t.text ?: return null) ?: return null
    val a = m.groupValues[1].toIntOrNull() ?: return null
    val b = m.groupValues[2].toIntOrNull() ?: return null
    return a to b
}

/**
 * "El teu risc passa del 2% al 14% (mitjana: del 3% al 6%)": la part de `text` després del títol.
 * A l'equip clínic: "El seu risc passa…" (el text del servidor parla al pacient).
 */
private fun riskText(t: Trigger, isClinician: Boolean): String {
    val text = t.text ?: return "x${formatOne(t.oddsMultiplier)} el risc (mitjana: x${formatOne(t.populationOddsMultiplier)})"
    // `text` comença amb el label ("Fer 4 °C més de calor...: el teu risc..."): no el repetim
    var rest = text.removePrefix(t.label).trimStart(':', ' ')
    if (isClinician) rest = rest.replaceFirst("el teu risc", "el seu risc", ignoreCase = true)
    return rest.replaceFirstChar { it.uppercase() }
}

// ---------------------------------------------------------------------------
// Formats
// ---------------------------------------------------------------------------

/** Formata un número amb 1 decimal i coma decimal (p. ex. 1.734 -> "1,7"). */
private fun formatOne(x: Double): String = tmOne(x)

/** Missatge de l'alerta clínica. El del servidor parla al pacient ("Has indicat…"); el metge en llegeix un de neutre. */
private fun tmAlertMessage(alert: ClinicalAlert, isClinician: Boolean): String {
    @Suppress("USELESS_ELVIS")
    val message: String = alert.message ?: ""
    return when {
        isClinician && alert.type == "possible_brot" ->
            "El pacient ha indicat un símptoma nou que dura més de 24 hores: pot ser un brot."
        message.isNotBlank() -> message
        else -> "Hi ha una alerta clínica: no es mostra la previsió."
    }
}

/** L'avís del servidor ("…el criteri del teu equip clínic") adaptat si qui el llegeix és l'equip clínic. */
private fun tmDisclaimer(text: String?, isClinician: Boolean): String? {
    val t = text?.takeIf { it.isNotBlank() } ?: return null
    return if (isClinician) t.replace("el criteri del teu equip clínic", "el criteri clínic") else t
}

/**
 * Amb quin registre es calcula un dia, segons `based_on`:
 * "registre d'avui" -> "el teu registre d'avui"; "últim registre (09/07)" -> "el teu últim registre (09/07)".
 * null si no es basa en cap registre ("dia habitual") o el valor és desconegut.
 */
private fun tmLogPhrase(basedOn: String?, isClinician: Boolean): String? {
    val b = basedOn?.trim() ?: return null
    return when {
        b == "registre d'avui" -> if (isClinician) "el registre d'avui del pacient" else "el teu registre d'avui"
        b.startsWith("últim registre") -> {
            val date = Regex("\\(([^)]+)\\)").find(b)?.groupValues?.get(1)?.let { " ($it)" } ?: ""
            if (isClinician) "l'últim registre del pacient$date" else "el teu últim registre$date"
        }
        else -> null
    }
}

private fun tmOne(x: Double): String = String.format(TmLocale, "%.1f", x)

private fun tmPct(p: Double): Int = (p * 100).roundToInt()

/** "2026-12-13" -> "dissabte, 13 de desembre". */
private fun tmLongDate(iso: String?): String? = try {
    iso?.let { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("EEEE, d MMMM", TmLocale)) }
} catch (e: Exception) {
    null
}

private fun tmParseDate(iso: String?): LocalDate? = try {
    iso?.let { LocalDate.parse(it) }
} catch (e: Exception) {
    null
}

// --- Setmana ---

/** La setmana només es mostra si s'ha carregat, té dies i no hi ha cap alerta clínica (ni avui ni a la setmana). */
private fun tmVisibleWeek(week: WeekResponse?, p: PredictionResponse): WeekResponse? =
    week?.takeIf { !it.days.isNullOrEmpty() && it.clinicalAlert == null && p.clinicalAlert == null }

/** "2026-07-10" -> "Demo · com si avui fos 10 de juliol". */
private fun tmDemoLabel(asOf: String?): String {
    val d = tmParseDate(asOf)?.format(DateTimeFormatter.ofPattern("d MMMM", TmLocale))
    return if (d != null) "Demo · com si avui fos $d" else "Demo"
}

/** Dia següent a `as_of` (el primer de la setmana, és a dir, "demà"). */
private fun tmNextDay(asOf: String?): String? = tmParseDate(asOf)?.plusDays(1)?.toString()

/** Nom complet del dia ("dilluns"): el del servidor o, si no n'hi ha, calculat de la data. */
private fun tmWeekdayName(d: WeekDay): String =
    d.weekday.takeIf { it.isNotBlank() }
        ?: tmParseDate(d.date)?.format(DateTimeFormatter.ofPattern("EEEE", TmLocale))
        ?: d.date

/** Abreviatura catalana: dl, dt, dc, dj, dv, ds, dg. */
private fun tmShortWeekday(d: WeekDay): String = when (tmParseDate(d.date)?.dayOfWeek) {
    DayOfWeek.MONDAY -> "dl"
    DayOfWeek.TUESDAY -> "dt"
    DayOfWeek.WEDNESDAY -> "dc"
    DayOfWeek.THURSDAY -> "dj"
    DayOfWeek.FRIDAY -> "dv"
    DayOfWeek.SATURDAY -> "ds"
    DayOfWeek.SUNDAY -> "dg"
    null -> d.weekday.take(2)
}

private fun tmDayOfMonth(iso: String): String = tmParseDate(iso)?.dayOfMonth?.toString() ?: ""

/** "Dimecres, 15 de juliol". */
private fun tmDayTitle(d: WeekDay): String =
    (tmLongDate(d.date) ?: tmWeekdayName(d)).replaceFirstChar { it.titlecase(TmLocale) }

/** ["a", "b", "c"] -> "a, b i c". */
private fun tmJoin(items: List<String>): String = when (items.size) {
    0 -> ""
    1 -> items[0]
    else -> items.dropLast(1).joinToString(", ") + " i " + items.last()
}
