package cat.bitsxlamarato.emday.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.DailyLogIn
import cat.bitsxlamarato.emday.data.LogFeedback
import cat.bitsxlamarato.emday.data.LogResponse
import cat.bitsxlamarato.emday.ui.theme.EmCard
import cat.bitsxlamarato.emday.ui.theme.EmColors
import cat.bitsxlamarato.emday.ui.theme.EmHeroCard
import cat.bitsxlamarato.emday.ui.theme.EmPill
import cat.bitsxlamarato.emday.ui.theme.EmScreenHeader
import cat.bitsxlamarato.emday.ui.theme.EmShapes
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Símptomes opcionals: (clau que espera el backend, emoji, text que veu l'usuari)
private val LOG_SYMPTOMS = listOf(
    Triple("visio_borrosa", "👁️", "Visió borrosa"),
    Triple("formigueig", "✋", "Formigueig"),
    Triple("debilitat", "🦵", "Debilitat"),
    Triple("equilibri", "⚖️", "Equilibri"),
    Triple("dolor", "🤕", "Dolor"),
)

// "Què creus que t'ha afectat?": (clau del backend, emoji, text). No entren al model:
// serveixen per comparar el que nota la persona amb el que diuen les seves dades.
private val LOG_PERCEIVED = listOf(
    Triple("calor", "🌡️", "Calor"),
    Triple("son", "😴", "Dormir poc"),
    Triple("estres", "😣", "Estrès"),
    Triple("activitat", "🏃", "Massa activitat"),
    Triple("canvi_temps", "🌦️", "Canvi de temps"),
    Triple("altres", "❓", "Altres"),
)

/**
 * Pantalla de registre diari: l'usuari mou 4 sliders, marca símptomes i prem "Guardar".
 * [onSaved] es crida quan l'usuari vol anar a veure la predicció de demà.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogScreen(modifier: Modifier = Modifier, patientId: String = ApiClient.patientId, onSaved: () -> Unit) {
    // --- Estat del formulari (valors per defecte raonables) ---
    // Els Slider treballen amb Float, per això guardem Float i convertim en enviar.
    var fatigue by remember { mutableFloatStateOf(4f) }
    var sleepHours by remember { mutableFloatStateOf(7f) }
    var stress by remember { mutableFloatStateOf(4f) }
    var activity by remember { mutableFloatStateOf(5f) }
    var selectedSymptoms by remember { mutableStateOf(setOf<String>()) }
    var newSymptomOver24h by remember { mutableStateOf(false) }
    var perceived by remember { mutableStateOf(setOf<String>()) }

    // --- Estat de la petició al servidor ---
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<LogResponse?>(null) }   // resposta si ha anat bé
    var error by remember { mutableStateOf<String?>(null) }         // missatge si ha fallat

    // Scope per llançar corrutines (crides de xarxa) des d'un onClick
    val scope = rememberCoroutineScope()

    val fatigueInt = fatigue.roundToInt()
    val stressInt = stress.roundToInt()
    val activityInt = activity.roundToInt()
    val sleep = roundHalf(sleepHours)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        EmScreenHeader(
            title = "Com estàs avui?",
            subtitle = "Menys d'un minut. Mou els controls i prem Guardar.",
        )

        // --- Sliders, un per targeta ---
        LogSliderCard(
            emoji = "🔋",
            title = "Fatiga",
            hint = "0 = gens · 10 = extrema",
            value = fatigue,
            onValueChange = { fatigue = it },
            range = 0f..10f,
            steps = 9,
            valueText = "$fatigueInt",
            unit = "/10",
            valueLabel = levelWord(fatigueInt),
            color = scaleColor(fatigueInt / 10f, badIsHigh = true),
        )
        LogSliderCard(
            emoji = "😴",
            title = "Hores de son",
            hint = "Aquesta nit passada",
            value = sleepHours,
            onValueChange = { sleepHours = it },
            range = 0f..12f,
            steps = 23,
            valueText = formatHours(sleep),
            unit = " h",
            valueLabel = when {
                sleep < 5.5 -> "Poc"
                sleep < 7.0 -> "Just"
                sleep <= 9.0 -> "Bé"
                else -> "Molt"
            },
            color = when {
                sleep < 5.5 -> EmColors.RiskHigh
                sleep < 7.0 -> EmColors.RiskMid
                else -> EmColors.RiskLow
            },
        )
        LogSliderCard(
            emoji = "😣",
            title = "Estrès",
            hint = "0 = gens · 10 = molt",
            value = stress,
            onValueChange = { stress = it },
            range = 0f..10f,
            steps = 9,
            valueText = "$stressInt",
            unit = "/10",
            valueLabel = levelWord(stressInt),
            color = scaleColor(stressInt / 10f, badIsHigh = true),
        )
        LogSliderCard(
            emoji = "🚶",
            title = "Activitat",
            hint = "0 = repòs total · 10 = molt activa",
            value = activity,
            onValueChange = { activity = it },
            range = 0f..10f,
            steps = 9,
            valueText = "$activityInt",
            unit = "/10",
            valueLabel = levelWord(activityInt),
            color = EmColors.Teal,
        )

        // --- Símptomes ---
        EmCard(title = "🩺 Símptomes avui") {
            Text(
                "Opcional. Toca els que hagis notat.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LOG_SYMPTOMS.forEach { (key, emoji, label) ->
                    val isSelected = key in selectedSymptoms
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            // Afegim o traiem el símptoma del conjunt
                            selectedSymptoms = if (isSelected) selectedSymptoms - key else selectedSymptoms + key
                        },
                        label = {
                            Text(
                                "$emoji  $label",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        },
                        leadingIcon = if (isSelected) {
                            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        } else null,
                        shape = EmShapes.Pill,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmColors.TealContainer,
                            selectedLabelColor = EmColors.Teal,
                            selectedLeadingIconColor = EmColors.Teal,
                        ),
                    )
                }
            }
        }

        // --- Què creus que t'ha afectat? (només té sentit si el dia ha estat dur) ---
        if (fatigueInt >= 5) {
            EmCard(title = "🤔 Què creus que t'ha afectat avui?") {
                Text(
                    "Opcional. Ho compararem amb el que diuen les teves dades.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LOG_PERCEIVED.forEach { (key, emoji, label) ->
                        val isSelected = key in perceived
                        FilterChip(
                            selected = isSelected,
                            onClick = { perceived = if (isSelected) perceived - key else perceived + key },
                            label = {
                                Text(
                                    "$emoji  $label",
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(vertical = 10.dp),
                                )
                            },
                            leadingIcon = if (isSelected) {
                                { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                            } else null,
                            shape = EmShapes.Pill,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmColors.OrangeContainer,
                                selectedLabelColor = EmColors.Orange,
                                selectedLeadingIconColor = EmColors.Orange,
                            ),
                        )
                    }
                }
            }
        }

        // --- Símptoma nou > 24 h (possible brot -> el backend mostrarà una alerta clínica) ---
        NewSymptomCard(checked = newSymptomOver24h, onCheckedChange = { newSymptomOver24h = it })

        // --- Botó de guardar ---
        Button(
            onClick = {
                loading = true
                error = null
                scope.launch {
                    try {
                        val log = DailyLogIn(
                            fatigue = fatigueInt,
                            sleepHours = sleep,
                            stress = stressInt,
                            activity = activityInt,
                            symptoms = selectedSymptoms.toList(),
                            newSymptomOver24h = newSymptomOver24h,
                            perceivedTriggers = if (fatigueInt >= 5) perceived.toList() else emptyList(),
                        )
                        result = ApiClient.api.addLog(patientId, log)
                    } catch (e: Exception) {
                        error = "No s'ha pogut guardar. Comprova que el backend està en marxa a " +
                            "10.0.2.2:8000 (${e.message ?: "error desconegut"})."
                    } finally {
                        loading = false
                    }
                }
            },
            enabled = !loading,
            shape = EmShapes.Pill,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Text(
                    if (result == null) "💾  Guardar el meu dia" else "💾  Tornar a guardar",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // --- Missatge d'error (si n'hi ha) ---
        error?.let {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = EmShapes.Card,
                colors = CardDefaults.cardColors(containerColor = EmColors.RiskHigh.copy(alpha = 0.10f)),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("⚠️", fontSize = 22.sp)
                    Spacer(Modifier.width(12.dp))
                    Text(it, color = EmColors.RiskHigh, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // --- Resultat correcte: ratxa + personalització del model ---
        AnimatedVisibility(visible = result?.feedback != null) {
            result?.feedback?.let { FeedbackCard(it) }
        }
        AnimatedVisibility(visible = result != null) {
            result?.let { r -> SavedCard(r, onSaved) }
        }

        Spacer(Modifier.height(8.dp))
    }
}

/** Targeta amb emoji, títol, valor gran de color i un slider gruixut. */
@Composable
private fun LogSliderCard(
    emoji: String,
    title: String,
    hint: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    unit: String,
    valueLabel: String,
    color: Color,
) {
    val animColor by animateColorAsState(color, label = "sliderColor")
    EmCard {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(animColor.copy(alpha = 0.12f), EmShapes.Inner),
                contentAlignment = Alignment.Center,
            ) {
                Text(emoji, fontSize = 26.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        valueText,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = animColor,
                    )
                    Text(
                        unit,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp, start = 2.dp),
                    )
                }
                EmPill(valueLabel, animColor)
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = animColor,
                activeTrackColor = animColor,
                inactiveTrackColor = animColor.copy(alpha = 0.18f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.height(48.dp),
        )
    }
}

/** Avís clínic: símptoma nou que dura més de 24 h (possible brot). Tota la targeta és clicable. */
@Composable
private fun NewSymptomCard(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val border by animateColorAsState(
        if (checked) EmColors.RiskHigh else EmColors.Orange.copy(alpha = 0.35f),
        label = "newSymptomBorder",
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        shape = EmShapes.Card,
        border = BorderStroke(if (checked) 2.dp else 1.dp, border),
        colors = CardDefaults.cardColors(
            containerColor = if (checked) EmColors.RiskHigh.copy(alpha = 0.08f) else EmColors.OrangeContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🚩", fontSize = 26.sp)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Tinc un símptoma nou que dura més de 24 hores",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = EmColors.RiskHigh,
                        checkedThumbColor = Color.White,
                    ),
                )
            }
            Text(
                if (checked) {
                    "Podria ser un brot. Contacta amb el teu equip de neurologia o infermeria d'EM."
                } else {
                    "Marca-ho només si és nou (no l'habitual) i no ha marxat en més d'un dia."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (checked) EmColors.RiskHigh else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "Ahir et vam dir…": la predicció d'ahir per a avui, comparada amb com t'has trobat. */
@Composable
private fun FeedbackCard(f: LogFeedback) {
    val (emoji, color) = when (f.outcome) {
        "encert_dolent", "encert_bo" -> "🎯" to EmColors.RiskLow
        "fals_alarma" -> "🙂" to EmColors.RiskMid
        else -> "📝" to EmColors.Orange   // no_previst: no ho vam veure venir
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = EmShapes.Card,
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Text(emoji, fontSize = 26.sp)
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Ahir et vam dir…",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
                Text(f.message, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Confirmació després de guardar: ratxa, progrés del model i botó per veure demà. */
@Composable
private fun SavedCard(r: LogResponse, onSaved: () -> Unit) {
    EmHeroCard(colors = listOf(EmColors.Teal, EmColors.TealLight)) {
        Text("✅ Registre guardat", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (r.streakDays == 1) "🔥 1 dia seguit" else "🔥 ${r.streakDays} dies seguits",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("El model ja és un ${r.modelPersonalizationPct}% teu", style = MaterialTheme.typography.bodyMedium)
            Text("${r.totalLogs} registres", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
        }
        LinearProgressIndicator(
            progress = { (r.modelPersonalizationPct / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            color = EmColors.OrangeLight,
            trackColor = Color.White.copy(alpha = 0.3f),
            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        if (r.message.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(r.message, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.9f))
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onSaved,
            shape = EmShapes.Pill,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = EmColors.Teal),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text("🔮  Veure com serà demà", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/** Paraula curta per a un valor 0-10. */
private fun levelWord(v: Int): String = when {
    v <= 2 -> "Poc"
    v <= 4 -> "Lleu"
    v <= 6 -> "Moderat"
    v <= 8 -> "Alt"
    else -> "Molt alt"
}

/** Verd -> groc -> vermell segons [t] (0..1). */
private fun scaleColor(t: Float, badIsHigh: Boolean): Color {
    val x = if (badIsHigh) t else 1f - t
    return if (x < 0.5f) lerp(EmColors.RiskLow, EmColors.RiskMid, x * 2f)
    else lerp(EmColors.RiskMid, EmColors.RiskHigh, (x - 0.5f) * 2f)
}

/** 7.0 -> "7", 6.5 -> "6,5" */
private fun formatHours(h: Double): String =
    if (h % 1.0 == 0.0) h.toInt().toString() else h.toString().replace('.', ',')

/** Arrodoneix a la mitja hora més propera (p. ex. 6.74 -> 6.5). */
private fun roundHalf(x: Float): Double = (x * 2).roundToInt() / 2.0
