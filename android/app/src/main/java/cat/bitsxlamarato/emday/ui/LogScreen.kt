package cat.bitsxlamarato.emday.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.DailyLogIn
import cat.bitsxlamarato.emday.data.LogFeedback
import cat.bitsxlamarato.emday.data.LogResponse
import cat.bitsxlamarato.emday.ui.theme.EmAccentCard
import cat.bitsxlamarato.emday.ui.theme.EmCard
import cat.bitsxlamarato.emday.ui.theme.EmColors
import cat.bitsxlamarato.emday.ui.theme.EmScreenHeader
import cat.bitsxlamarato.emday.ui.theme.EmShapes
import cat.bitsxlamarato.emday.ui.theme.LocalSimpleMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import retrofit2.HttpException
import kotlin.math.roundToInt

// Símptomes opcionals: (clau que espera el backend, text que veu l'usuari)
private val LOG_SYMPTOMS = listOf(
    "visio_borrosa" to "Visió borrosa",
    "formigueig" to "Formigueig",
    "debilitat" to "Debilitat",
    "equilibri" to "Equilibri",
    "dolor" to "Dolor",
)

// "Què creus que t'ha afectat?": (clau del backend, text). No entren al model:
// serveixen per comparar el que nota la persona amb el que diuen les seves dades.
private val LOG_PERCEIVED = listOf(
    "calor" to "Calor",
    "son" to "Dormir poc",
    "estres" to "Estrès",
    "activitat" to "Massa activitat",
    "canvi_temps" to "Canvi de temps",
    "altres" to "Altres",
)

/**
 * Pantalla de registre diari: l'usuari mou 4 sliders, marca símptomes i prem "Guardar".
 * [onSaved] es crida quan l'usuari vol anar a veure la predicció de demà.
 * En mode simple ([LocalSimpleMode]) només es mostra l'essencial, en una columna i sense colors.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogScreen(modifier: Modifier = Modifier, patientId: String = ApiClient.patientId, onSaved: () -> Unit) {
    val simple = LocalSimpleMode.current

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

    // Mateixa lògica de guardat per als dos modes. En mode simple no es mostren els xips
    // opcionals, així que enviem llistes buides.
    val save: () -> Unit = {
        loading = true
        error = null
        scope.launch {
            try {
                val log = DailyLogIn(
                    fatigue = fatigueInt,
                    sleepHours = sleep,
                    stress = stressInt,
                    activity = activityInt,
                    symptoms = if (simple) emptyList() else selectedSymptoms.toList(),
                    newSymptomOver24h = newSymptomOver24h,
                    perceivedTriggers = if (!simple && fatigueInt >= 5) perceived.toList() else emptyList(),
                )
                result = ApiClient.api.addLog(patientId, log)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                // El servidor ha respost, però amb un error (4xx/5xx): no és un problema de connexió
                result = null
                error = "No s'ha pogut guardar. Error del servidor (codi ${e.code()})."
            } catch (e: Exception) {
                result = null
                error = "No s'ha pogut guardar. Comprova que el backend està en marxa a " +
                    "10.0.2.2:8000 (${e.message ?: "error desconegut"})."
            } finally {
                loading = false
            }
        }
    }

    if (simple) {
        SimpleLog(
            modifier = modifier,
            fatigue = fatigue, onFatigue = { fatigue = it }, fatigueInt = fatigueInt,
            sleepHours = sleepHours, onSleep = { sleepHours = it }, sleep = sleep,
            stress = stress, onStress = { stress = it }, stressInt = stressInt,
            activity = activity, onActivity = { activity = it }, activityInt = activityInt,
            newSymptom = newSymptomOver24h, onNewSymptom = { newSymptomOver24h = it },
            loading = loading, result = result, error = error,
            onSave = save, onSaved = onSaved,
        )
        return
    }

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

        // --- Sliders, un per targeta (valors en text fosc, slider en verd blavós) ---
        LogSliderCard(
            title = "Fatiga",
            hint = "0 = gens · 10 = extrema",
            value = fatigue,
            onValueChange = { fatigue = it },
            range = 0f..10f,
            steps = 9,
            valueText = "$fatigueInt",
            unit = "/10",
            valueLabel = levelWord(fatigueInt),
        )
        LogSliderCard(
            title = "Hores de son",
            hint = "Aquesta nit passada",
            value = sleepHours,
            onValueChange = { sleepHours = it },
            range = 0f..12f,
            steps = 23,
            valueText = formatHours(sleep),
            unit = " h",
            valueLabel = sleepWord(sleep),
        )
        LogSliderCard(
            title = "Estrès",
            hint = "0 = gens · 10 = molt",
            value = stress,
            onValueChange = { stress = it },
            range = 0f..10f,
            steps = 9,
            valueText = "$stressInt",
            unit = "/10",
            valueLabel = levelWord(stressInt),
        )
        LogSliderCard(
            title = "Activitat",
            hint = "0 = repòs total · 10 = molt activa",
            value = activity,
            onValueChange = { activity = it },
            range = 0f..10f,
            steps = 9,
            valueText = "$activityInt",
            unit = "/10",
            valueLabel = levelWord(activityInt),
        )

        // --- Símptomes ---
        EmCard(title = "Símptomes avui") {
            Text(
                "Opcional. Toca els que hagis notat.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ChipGroup(
                options = LOG_SYMPTOMS,
                selected = selectedSymptoms,
                onToggle = { key ->
                    selectedSymptoms = if (key in selectedSymptoms) selectedSymptoms - key else selectedSymptoms + key
                },
            )
        }

        // --- Què creus que t'ha afectat? (només té sentit si el dia ha estat dur) ---
        if (fatigueInt >= 5) {
            EmCard(title = "Què creus que t'ha afectat avui?") {
                Text(
                    "Opcional. Ho compararem amb el que diuen les teves dades.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChipGroup(
                    options = LOG_PERCEIVED,
                    selected = perceived,
                    onToggle = { key -> perceived = if (key in perceived) perceived - key else perceived + key },
                )
            }
        }

        // --- Símptoma nou > 24 h (possible brot -> el backend mostrarà una alerta clínica) ---
        NewSymptomCard(checked = newSymptomOver24h, onCheckedChange = { newSymptomOver24h = it })

        // --- Botó de guardar ---
        SaveButton(
            text = if (result == null) "Guardar el meu dia" else "Tornar a guardar",
            loading = loading,
            onClick = save,
            height = 60,
        )

        // --- Missatge d'error (si n'hi ha) ---
        error?.let { ErrorCard(it) }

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

// ---------------------------------------------------------------------------
// Mode simple: una sola columna, text fosc, objectius grans i cap animació.
// ---------------------------------------------------------------------------

@Composable
private fun SimpleLog(
    modifier: Modifier,
    fatigue: Float, onFatigue: (Float) -> Unit, fatigueInt: Int,
    sleepHours: Float, onSleep: (Float) -> Unit, sleep: Double,
    stress: Float, onStress: (Float) -> Unit, stressInt: Int,
    activity: Float, onActivity: (Float) -> Unit, activityInt: Int,
    newSymptom: Boolean, onNewSymptom: (Boolean) -> Unit,
    loading: Boolean, result: LogResponse?, error: String?,
    onSave: () -> Unit, onSaved: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text(
            "Com estàs avui?",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )

        SimpleSlider(
            label = "Fatiga (cansament)",
            valueText = "$fatigueInt de 10 · ${levelWord(fatigueInt)}",
            hint = "0 = gens · 10 = extrema",
            value = fatigue, onValueChange = onFatigue, range = 0f..10f, steps = 9,
        )
        HorizontalDivider()
        SimpleSlider(
            label = "Hores de son",
            valueText = "${formatHours(sleep)} hores",
            hint = "Aquesta nit passada",
            value = sleepHours, onValueChange = onSleep, range = 0f..12f, steps = 23,
        )
        HorizontalDivider()
        SimpleSlider(
            label = "Estrès",
            valueText = "$stressInt de 10 · ${levelWord(stressInt)}",
            hint = "0 = gens · 10 = molt",
            value = stress, onValueChange = onStress, range = 0f..10f, steps = 9,
        )
        HorizontalDivider()
        SimpleSlider(
            label = "Activitat",
            valueText = "$activityInt de 10 · ${levelWord(activityInt)}",
            hint = "0 = repòs · 10 = molta activitat",
            value = activity, onValueChange = onActivity, range = 0f..10f, steps = 9,
        )
        HorizontalDivider()

        // Símptoma nou: tota la fila és un objectiu gran que activa/desactiva l'interruptor.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .toggleable(value = newSymptom, role = Role.Switch, onValueChange = onNewSymptom),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Tinc un símptoma nou que dura més de 24 hores",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Switch(checked = newSymptom, onCheckedChange = null)
            }
            Text(
                if (newSymptom) {
                    "Pot ser un brot. Truca al teu equip d'EM."
                } else {
                    "Només si és nou i no ha marxat en més d'un dia."
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (newSymptom) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        SaveButton(text = "Guardar", loading = loading, onClick = onSave, height = 64)

        error?.let {
            Text(
                "No s'ha pogut guardar. Torna-ho a provar.",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (result != null) {
            HorizontalDivider()
            Text(
                "Guardat. Gràcies!",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            result.feedback?.message?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            Button(
                onClick = onSaved,
                shape = EmShapes.Pill,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                Text("Veure demà", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

/** Slider del mode simple: etiqueta, valor gran amb paraula, una línia d'ajuda i un slider gran. */
@Composable
private fun SimpleSlider(
    label: String,
    valueText: String,
    hint: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            valueText,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = tealSliderColors(),
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                // TalkBack: diu què és el control i el valor amb paraules ("4 de 10 · Lleu")
                .semantics {
                    contentDescription = label
                    stateDescription = valueText
                },
        )
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------------------
// Components compartits / mode detallat (més tranquil: un sol color d'accent)
// ---------------------------------------------------------------------------

@Composable
private fun tealSliderColors() = SliderDefaults.colors(
    thumbColor = EmColors.Teal,
    activeTrackColor = EmColors.Teal,
    inactiveTrackColor = EmColors.Teal.copy(alpha = 0.18f),
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)

@Composable
private fun SaveButton(text: String, loading: Boolean, onClick: () -> Unit, height: Int) {
    Button(
        onClick = onClick,
        enabled = !loading,
        shape = EmShapes.Pill,
        modifier = Modifier
            .fillMaxWidth()
            .height(height.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/** Xips amb un sol color de selecció (verd blavós suau). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipGroup(options: List<Pair<String, String>>, selected: Set<String>, onToggle: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (key, label) ->
            val isSelected = key in selected
            FilterChip(
                selected = isSelected,
                onClick = { onToggle(key) },
                label = {
                    Text(
                        label,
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
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = EmColors.Teal,
                ),
            )
        }
    }
}

/** Targeta amb títol, valor gran en text fosc i un slider gruixut (sense colors de semàfor). */
@Composable
private fun LogSliderCard(
    title: String,
    hint: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    unit: String,
    valueLabel: String,
) {
    EmCard {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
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
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        unit,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 5.dp, start = 2.dp),
                    )
                }
                Text(
                    valueLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = tealSliderColors(),
            modifier = Modifier
                .height(48.dp)
                // TalkBack: nom del control i valor amb unitat i paraula ("7 h · Bé")
                .semantics {
                    contentDescription = title
                    stateDescription = "$valueText$unit · $valueLabel"
                },
        )
    }
}

/**
 * Avís clínic: símptoma nou que dura més de 24 h (possible brot). Tota la targeta és clicable.
 * Neutra mentre està desactivat; només es marca en vermell quan l'usuari l'activa.
 */
@Composable
private fun NewSymptomCard(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        shape = EmShapes.Card,
        border = if (checked) BorderStroke(2.dp, EmColors.RiskHigh) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = if (checked) EmColors.RiskHigh.copy(alpha = 0.06f) else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (checked) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = EmColors.RiskHigh,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    "Tinc un símptoma nou que dura més de 24 hores",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = checked,
                    onCheckedChange = null,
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
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                color = if (checked) EmColors.RiskHigh else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = EmShapes.Card,
        colors = CardDefaults.cardColors(containerColor = EmColors.RiskHigh.copy(alpha = 0.08f)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = EmColors.RiskHigh, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(message, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** "Ahir et vam dir…": la predicció d'ahir per a avui, comparada amb com t'has trobat. */
@Composable
private fun FeedbackCard(f: LogFeedback) {
    EmAccentCard(accent = EmColors.Teal) {
        Text(
            "Ahir et vam dir…",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(f.message, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Confirmació després de guardar: ratxa, progrés del model i botó per veure demà (to tranquil). */
@Composable
private fun SavedCard(r: LogResponse, onSaved: () -> Unit) {
    EmAccentCard(accent = EmColors.Teal) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = EmColors.Teal, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text("Registre guardat", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Text(
            if (r.streakDays == 1) "1 dia seguit" else "${r.streakDays} dies seguits",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "El model ja és un ${r.modelPersonalizationPct}% teu",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "${r.totalLogs} registres",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { (r.modelPersonalizationPct / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
            color = EmColors.Teal,
            trackColor = EmColors.Teal.copy(alpha = 0.15f),
            strokeCap = StrokeCap.Round,
        )
        if (r.message.isNotBlank()) {
            Text(r.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = onSaved,
            shape = EmShapes.Pill,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text("Veure com serà demà", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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

/** Paraula curta per a les hores de son. */
private fun sleepWord(h: Double): String = when {
    h < 5.5 -> "Poc"
    h < 7.0 -> "Just"
    h <= 9.0 -> "Bé"
    else -> "Molt"
}

/** 7.0 -> "7", 6.5 -> "6,5" */
private fun formatHours(h: Double): String =
    if (h % 1.0 == 0.0) h.toInt().toString() else h.toString().replace('.', ',')

/** Arrodoneix a la mitja hora més propera (p. ex. 6.74 -> 6.5). */
private fun roundHalf(x: Float): Double = (x * 2).roundToInt() / 2.0
