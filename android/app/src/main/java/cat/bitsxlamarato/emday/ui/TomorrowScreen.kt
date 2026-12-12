package cat.bitsxlamarato.emday.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Pantalla "Demà": risc de fatiga previst, per què, què pots fer i desencadenants personals.
// ---------------------------------------------------------------------------

private val TmLocale: Locale = Locale.forLanguageTag("ca-ES")
private val TmProtective = EmColors.RiskLow

/** Els 3 estats possibles de la pantalla. */
private sealed interface TomorrowState {
    data object Loading : TomorrowState
    data class Error(val message: String) : TomorrowState
    data class Loaded(
        val prediction: PredictionResponse,
        val triggers: TriggersResponse,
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

    // S'executa la primera vegada que es mostra la pantalla (i quan canvia el pacient, el visor o reloadKey)
    LaunchedEffect(patientId, viewer, reloadKey) {
        state = TomorrowState.Loading
        state = try {
            val prediction = ApiClient.api.predictTomorrow(patientId, viewer)
            val triggers = ApiClient.api.triggers(patientId, viewer)
            TomorrowState.Loaded(prediction, triggers)
        } catch (e: HttpException) {
            if (e.code() == 403) {
                TomorrowState.Error(
                    "Aquesta persona no ha donat consentiment per compartir les dades amb l'equip clínic."
                )
            } else {
                TomorrowState.Error("No s'han pogut carregar les dades (error ${e.code()}).")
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
            Box(modifier = modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                EmCard {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(56.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        }
                        Text(
                            s.message,
                            color = MaterialTheme.colorScheme.error,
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
            SimpleTomorrow(s.prediction, isClinician, modifier)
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
                    AlertHero(p.clinicalAlert)
                } else {
                    PredictionContent(p)
                }

                // Desencadenants personals
                TriggersCard(s.triggers.triggers, isClinician)

                // Avís legal / mèdic
                p.disclaimer?.let {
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

/** Frase senzilla segons el nivell de risc. */
private fun tmSimpleSentence(level: String?): String = when (level) {
    "alt" -> "Demà pot ser un dia difícil. Reserva energia i descansa."
    "moderat" -> "Demà pot ser un dia cansat. Fes pauses."
    else -> "Demà probablement et trobaràs bé."
}

@Composable
private fun SimpleTomorrow(p: PredictionResponse, isClinician: Boolean, modifier: Modifier) {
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
                    p.clinicalAlert.message,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Parla'n amb el teu equip d'EM.",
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
                Text(tmSimpleSentence(prediction.riskLevel), style = MaterialTheme.typography.titleLarge)
            }

            prediction.reasons.firstOrNull()?.text?.takeIf { it.isNotBlank() }?.let {
                SimpleBlock("El motiu principal", it)
            }
            prediction.tips?.firstOrNull { it.isNotBlank() }?.let {
                SimpleBlock("Un consell", it)
            }
            if (p.pseudobrot?.riskLevel == "alt") {
                Text(
                    "Atenció a la calor: els símptomes poden empitjorar una estona.",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        p.disclaimer?.let {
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

// ---------------------------------------------------------------------------
// Alerta clínica (p. ex. símptoma nou > 24 h): substitueix tota la predicció
// ---------------------------------------------------------------------------

@Composable
private fun AlertHero(alert: ClinicalAlert) {
    EmAccentCard(EmColors.RiskHigh) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = EmColors.RiskHigh)
            Spacer(Modifier.width(12.dp))
            Text("Atenció", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        Text(alert.message, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Avui no mostrem la previsió de fatiga: el més important és que en parlis amb el teu equip d'EM.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------
// Predicció
// ---------------------------------------------------------------------------

@Composable
private fun PredictionContent(response: PredictionResponse) {
    val prediction = response.prediction ?: return   // per seguretat: sense predicció no pintem res

    RiskHero(prediction)
    response.weatherTomorrow?.let { WeatherCard(it) }
    if (prediction.reasons.isNotEmpty() || prediction.protective.isNotEmpty()) {
        ReasonsCard(prediction)
    }
    prediction.tips?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let { TipsCard(it) }
    prediction.whatIf?.filter { !it.text.isNullOrBlank() && it.probability != null }
        ?.takeIf { it.isNotEmpty() }
        ?.let { WhatIfCard(it, prediction.probability) }
    response.pseudobrot?.let { PseudobrotCard(it) }
}

/** Targeta principal tranquil·la: fons tenyit suau amb el color del risc i text fosc. */
@Composable
private fun RiskHero(prediction: Prediction) {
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
        prediction.confidence?.message?.takeIf { it.isNotBlank() }?.let {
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
    val maxEffect = (prediction.reasons + prediction.protective).maxOfOrNull { abs(it.effect) }
        ?.takeIf { it > 0 } ?: 1.0
    EmCard(title = "Per què?") {
        if (prediction.reasons.isNotEmpty()) {
            Text(
                "Pugen el risc",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            prediction.reasons.forEach { EffectRow(it.text, abs(it.effect) / maxEffect, EmColors.TextMuted) }
        }
        if (prediction.protective.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "A favor",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            prediction.protective.forEach { EffectRow(it.text, abs(it.effect) / maxEffect, TmProtective.copy(alpha = 0.6f)) }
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
private fun TipsCard(tips: List<String>) {
    EmAccentCard(EmColors.Teal) {
        Text(
            if (tips.size == 1) "Consell per a avui" else "Consells per a avui",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = EmColors.Teal,
        )
        tips.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun WhatIfCard(items: List<WhatIfScenario>, base: Double) {
    EmCard(title = "I si…?") {
        Text(
            "Com canviaria el teu risc de demà (ara ${tmPct(base)}%)",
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
                                pts > 0 -> "+$pts punts"
                                pts < 0 -> "$pts punts"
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
private fun PseudobrotCard(pb: Pseudobrot) {
    if (pb.message.isNullOrBlank() && pb.probability == null) return
    var expanded by remember { mutableStateOf(false) }
    val color = riskColor(pb.riskLevel)
    EmCard(modifier = Modifier.animateContentSize(tween(200))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Pseudobrot (Uhthoff)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                pb.message?.let {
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
        if (!pb.info.isNullOrBlank()) {
            Text(
                if (expanded) "Amaga l'explicació" else "Què és un pseudobrot?",
                modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (expanded) {
                Text(pb.info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            TriggerRow(t, maxPct)
        }
    }
}

@Composable
private fun TriggerRow(t: Trigger, maxPct: Int) {
    val risk = tmParseRisk(t)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(EmColors.Orange))
            Spacer(Modifier.width(8.dp))
            Text(t.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            t.riskChangePts?.let {
                Spacer(Modifier.width(8.dp))
                EmPill("+${it.roundToInt()} punts", EmColors.Orange)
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
        Text(riskText(t), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Extreu "del 2% al 14%" del text del servidor (per dibuixar la barra). */
private fun tmParseRisk(t: Trigger): Pair<Int, Int>? {
    val m = Regex("del (\\d+)% al (\\d+)%").find(t.text ?: return null) ?: return null
    val a = m.groupValues[1].toIntOrNull() ?: return null
    val b = m.groupValues[2].toIntOrNull() ?: return null
    return a to b
}

/** "el teu risc passa del 2% al 14% (mitjana: del 3% al 6%)": la part de `text` després del títol. */
private fun riskText(t: Trigger): String {
    val text = t.text ?: return "x${formatOne(t.oddsMultiplier)} el risc (mitjana: x${formatOne(t.populationOddsMultiplier)})"
    // `text` comença amb el label ("Fer 4 °C més de calor...: el teu risc..."): no el repetim
    val rest = text.removePrefix(t.label).trimStart(':', ' ')
    return rest.replaceFirstChar { it.uppercase() }
}

// ---------------------------------------------------------------------------
// Formats
// ---------------------------------------------------------------------------

/** Formata un número amb 1 decimal (p. ex. 1.734 -> "1.7"). */
private fun formatOne(x: Double): String = "%.1f".format(x)

private fun tmOne(x: Double): String = String.format(TmLocale, "%.1f", x)

private fun tmPct(p: Double): Int = (p * 100).roundToInt()

/** "2026-12-13" -> "dissabte, 13 de desembre". */
private fun tmLongDate(iso: String?): String? = try {
    iso?.let { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("EEEE, d MMMM", TmLocale)) }
} catch (e: Exception) {
    null
}
