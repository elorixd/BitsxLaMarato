package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.Consent
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Pantalla "Privacitat": l'usuari decideix per a què es poden fer servir les
// seves dades. Cada interruptor es desa al servidor immediatament.
// ---------------------------------------------------------------------------

@Composable
fun ConsentScreen(modifier: Modifier = Modifier) {
    var consent by remember { mutableStateOf<Consent?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }      // error en carregar
    var message by remember { mutableStateOf<String?>(null) }    // error en desar
    var reloadKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    // Carrega el consentiment actual del servidor.
    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        try {
            consent = ApiClient.api.getConsent(ApiClient.patientId)
        } catch (e: Exception) {
            error = "No s'ha pogut connectar amb el servidor. " +
                "Comprova que el backend està engegat a 10.0.2.2:8000.\n(${e.message})"
        }
        loading = false
    }

    // Desa un consentiment nou. Primer actualitzem la pantalla (resposta ràpida)
    // i, si el servidor falla, tornem al valor anterior.
    fun save(updated: Consent) {
        val previous = consent
        consent = updated
        message = null
        scope.launch {
            try {
                consent = ApiClient.api.setConsent(ApiClient.patientId, updated)
            } catch (e: Exception) {
                consent = previous
                message = "No s'ha pogut desar el canvi. Torna-ho a provar.\n(${e.message})"
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Privacitat i consentiment", style = MaterialTheme.typography.headlineSmall)

        PrivacyNoteCard()

        val current = consent
        when {
            loading && current == null -> {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            current == null -> {
                Text(error ?: "Error desconegut", color = MaterialTheme.colorScheme.error)
                Button(onClick = { reloadKey++ }) { Text("Tornar-ho a provar") }
            }
            else -> {
                ConsentRow(
                    title = "Ús personal",
                    explanation = "Necessari per calcular les teves prediccions. No es pot desactivar.",
                    checked = true,
                    enabled = false,
                    onCheckedChange = {},
                )
                ConsentRow(
                    title = "Compartir amb el meu equip clínic",
                    explanation = "El teu equip clínic veurà a la seva app exactament el mateix que tu a la pestanya Dades, ni més ni menys.",
                    checked = current.shareWithClinician,
                    onCheckedChange = { save(current.copy(shareWithClinician = it)) },
                )
                ConsentRow(
                    title = "Recerca amb dades anonimitzades",
                    explanation = "Les teves dades, sense identificar-te, ajuden a investigar l'EM.",
                    checked = current.researchAnonymized,
                    onCheckedChange = { save(current.copy(researchAnonymized = it)) },
                )
                ConsentRow(
                    title = "Ubicació per a dades meteorològiques",
                    explanation = "Només la ciutat, per obtenir la previsió del temps.",
                    checked = current.environmentalLocation,
                    onCheckedChange = { save(current.copy(environmentalLocation = it)) },
                )
            }
        }

        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

// Nota breu sobre com tractem les dades.
@Composable
private fun PrivacyNoteCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Com cuidem les teves dades", style = MaterialTheme.typography.titleMedium)
            Text("• Les dades estan pseudonimitzades: no guardem el teu nom.")
            Text("• Les dades de salut són una categoria especial segons el RGPD.")
            Text("• Pots canviar el teu consentiment en qualsevol moment.")
            Text("• L'app no fa diagnòstics ni substitueix el teu equip clínic.")
        }
    }
}

// Una fila amb títol, explicació i interruptor.
@Composable
private fun ConsentRow(
    title: String,
    explanation: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(explanation, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
    }
}
