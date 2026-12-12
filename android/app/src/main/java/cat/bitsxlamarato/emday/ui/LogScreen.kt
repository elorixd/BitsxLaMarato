package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.DailyLogIn
import cat.bitsxlamarato.emday.data.LogResponse
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Símptomes opcionals: (clau que espera el backend, text que veu l'usuari)
private val SYMPTOMS = listOf(
    "visio_borrosa" to "Visió borrosa",
    "formigueig" to "Formigueig",
    "debilitat" to "Debilitat",
    "equilibri" to "Equilibri",
    "dolor" to "Dolor",
)

/**
 * Pantalla de registre diari: l'usuari mou 4 sliders, marca símptomes i prem "Guardar".
 * [onSaved] es crida quan l'usuari vol anar a veure la predicció de demà.
 */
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

    // --- Estat de la petició al servidor ---
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<LogResponse?>(null) }   // resposta si ha anat bé
    var error by remember { mutableStateOf<String?>(null) }         // missatge si ha fallat

    // Scope per llançar corrutines (crides de xarxa) des d'un onClick
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Com estàs avui?", style = MaterialTheme.typography.headlineMedium)

        // Sliders de 0 a 10 amb passos enters: 10 intervals -> steps = 9 (punts intermedis)
        LabeledSlider("Fatiga", fatigue, { fatigue = it }, 0f..10f, steps = 9, valueText = "${fatigue.roundToInt()}/10")
        // Son de 0 a 12 h amb passos de 0.5: 24 intervals -> steps = 23
        LabeledSlider("Hores de son", sleepHours, { sleepHours = it }, 0f..12f, steps = 23, valueText = "${roundHalf(sleepHours)} h")
        LabeledSlider("Estrès", stress, { stress = it }, 0f..10f, steps = 9, valueText = "${stress.roundToInt()}/10")
        LabeledSlider("Activitat", activity, { activity = it }, 0f..10f, steps = 9, valueText = "${activity.roundToInt()}/10")

        Text("Símptomes (opcional)", style = MaterialTheme.typography.titleMedium)
        // Fila de xips; si no hi caben, es pot fer scroll horitzontal
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SYMPTOMS.forEach { (key, label) ->
                val isSelected = key in selectedSymptoms
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        // Afegim o traiem el símptoma del conjunt
                        selectedSymptoms = if (isSelected) selectedSymptoms - key else selectedSymptoms + key
                    },
                    label = { Text(label) },
                )
            }
        }

        // Casella de símptoma nou > 24 h (possible brot -> el backend mostrarà una alerta clínica)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = newSymptomOver24h, onCheckedChange = { newSymptomOver24h = it })
            Text("Tinc un símptoma nou que dura més de 24 hores")
        }

        Button(
            onClick = {
                loading = true
                error = null
                scope.launch {
                    try {
                        val log = DailyLogIn(
                            fatigue = fatigue.roundToInt(),
                            sleepHours = roundHalf(sleepHours),
                            stress = stress.roundToInt(),
                            activity = activity.roundToInt(),
                            symptoms = selectedSymptoms.toList(),
                            newSymptomOver24h = newSymptomOver24h,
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
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Text("Guardar")
            }
        }

        // Missatge d'error (si n'hi ha)
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }

        // Resultat correcte: ratxa + personalització del model
        result?.let { r ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("🔥 Ratxa de ${r.streakDays} dies", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text("El model ja és un ${r.modelPersonalizationPct}% teu")
                    if (r.message.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(r.message, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onSaved) { Text("Veure demà") }
                }
            }
        }
    }
}

/** Un títol amb el valor actual a la dreta i un Slider a sota. */
@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(valueText, style = MaterialTheme.typography.titleMedium)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range, steps = steps)
    }
}

/** Arrodoneix a la mitja hora més propera (p. ex. 6.74 -> 6.5). */
private fun roundHalf(x: Float): Double = (x * 2).roundToInt() / 2.0
