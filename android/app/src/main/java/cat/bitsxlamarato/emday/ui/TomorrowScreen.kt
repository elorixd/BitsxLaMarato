package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.ClinicalAlert
import cat.bitsxlamarato.emday.data.PredictionResponse
import cat.bitsxlamarato.emday.data.Trigger
import cat.bitsxlamarato.emday.data.TriggersResponse
import kotlin.math.roundToInt
import retrofit2.HttpException

// Colors per nivell de risc
private val RiskHigh = Color(0xFFE4572E)      // taronja/vermell
private val RiskModerate = Color(0xFFF2A900)  // ambre
private val RiskLow = Color(0xFF2E9E5B)       // verd

/** Els 3 estats possibles de la pantalla. */
private sealed interface TomorrowState {
    data object Loading : TomorrowState
    data class Error(val message: String) : TomorrowState
    data class Loaded(val prediction: PredictionResponse, val triggers: TriggersResponse) : TomorrowState
}

/** Pantalla "Demà": risc de fatiga previst, motius i desencadenants personals. */
@Composable
fun TomorrowScreen(
    modifier: Modifier = Modifier,
    patientId: String = ApiClient.patientId,
    viewer: String = "patient",
) {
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
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        is TomorrowState.Error -> {
            Column(
                modifier = modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(s.message, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { reloadKey++ }) { Text("Torna-ho a provar") }
            }
        }

        is TomorrowState.Loaded -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val p = s.prediction
                if (p.clinicalAlert != null) {
                    // Alerta clínica: té prioritat i NO mostrem la predicció
                    AlertCard(p.clinicalAlert)
                } else {
                    PredictionCard(p)
                }

                // Desencadenants personals
                TriggersSection(s.triggers.triggers)

                // Avís legal / mèdic
                p.disclaimer?.let {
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

/** Targeta vermella amb l'alerta clínica (p. ex. possible brot). */
@Composable
private fun AlertCard(alert: ClinicalAlert) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("⚠️ Atenció", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(alert.message, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Targeta principal amb el risc de demà, motius, factors a favor i temps. */
@Composable
private fun PredictionCard(response: PredictionResponse) {
    val prediction = response.prediction ?: return   // per seguretat: sense predicció no pintem res

    // Color segons el nivell de risc
    val riskColor = when (prediction.riskLevel) {
        "alt" -> RiskHigh
        "moderat" -> RiskModerate
        else -> RiskLow
    }
    val percent = (prediction.probability * 100).roundToInt()

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = riskColor, contentColor = Color.White),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("DEMÀ · Risc ${prediction.riskLevel} de fatiga", style = MaterialTheme.typography.titleLarge)
            Text("$percent%", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
        }
    }

    // Motius que pugen el risc
    if (prediction.reasons.isNotEmpty()) {
        Text("Motius", style = MaterialTheme.typography.titleMedium)
        prediction.reasons.forEach { Text("• ${it.text}") }
    }

    // Factors protectors
    if (prediction.protective.isNotEmpty()) {
        Text("A favor", style = MaterialTheme.typography.titleMedium)
        prediction.protective.forEach { Text("• ${it.text}") }
    }

    // Temps previst per a demà
    response.weatherTomorrow?.let { w ->
        Text(
            "Temps: màx ${w.tmax.roundToInt()} °C · mín ${w.tmin.roundToInt()} °C · humitat ${w.humidity.roundToInt()} %",
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    Text(
        "Personalitzat amb ${prediction.personalizationDays} dies de registres",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Llista dels desencadenants que realment augmenten el risc (> 1 punt percentual). */
@Composable
private fun TriggersSection(triggers: List<Trigger>) {
    HorizontalDivider()
    Text("Els teus desencadenants", style = MaterialTheme.typography.titleMedium)

    // Si el servidor ja envia el canvi de risc en punts, el fem servir; si no (backend antic), el multiplicador.
    val relevant = triggers.filter { t ->
        t.riskChangePts?.let { it > 1.0 } ?: (t.oddsMultiplier > 1.05)
    }   // mantenim l'ordre del servidor
    if (relevant.isEmpty()) {
        Text("Encara no hem trobat cap desencadenant clar.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    relevant.forEach { t ->
        Column {
            Text(t.label, fontWeight = FontWeight.SemiBold)
            Text(
                riskText(t),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** "el teu risc passa del 2% al 14% (mitjana: del 3% al 6%)": la part de `text` després del títol. */
private fun riskText(t: Trigger): String {
    val text = t.text ?: return "x${formatOne(t.oddsMultiplier)} el risc (mitjana: x${formatOne(t.populationOddsMultiplier)})"
    // `text` comença amb el label ("Fer 4 °C més de calor...: el teu risc..."): no el repetim
    val rest = text.removePrefix(t.label).trimStart(':', ' ')
    return rest.replaceFirstChar { it.uppercase() }
}

/** Formata un número amb 1 decimal (p. ex. 1.734 -> "1.7"). */
private fun formatOne(x: Double): String = "%.1f".format(x)
