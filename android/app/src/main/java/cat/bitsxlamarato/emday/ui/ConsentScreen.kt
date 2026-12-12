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
import retrofit2.HttpException

// ---------------------------------------------------------------------------
// Pantalla "Privacitat": l'usuari decideix per a què es poden fer servir les
// seves dades. Cada interruptor es desa al servidor immediatament.
// ---------------------------------------------------------------------------

@Composable
fun ConsentScreen(
    modifier: Modifier = Modifier,
    patientId: String = ApiClient.patientId,
    readOnly: Boolean = false,   // true = app del metge: només veu els permisos, no els pot canviar
) {
    // L'estat és de cada pacient: si canvia el pacient, es reinicia
    var consent by remember(patientId) { mutableStateOf<Consent?>(null) }
    var loading by remember(patientId) { mutableStateOf(true) }
    var error by remember(patientId) { mutableStateOf<String?>(null) }      // error en carregar
    var message by remember(patientId) { mutableStateOf<String?>(null) }    // error en desar
    var reloadKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val viewer = if (readOnly) "clinician" else "patient"

    // Carrega el consentiment actual del servidor (també en canviar de pacient).
    LaunchedEffect(patientId, readOnly, reloadKey) {
        loading = true
        error = null
        try {
            consent = ApiClient.api.getConsent(patientId, viewer)
        } catch (e: HttpException) {
            consent = null
            error = if (e.code() == 403) {
                "Aquesta persona no ha donat consentiment per compartir les dades amb l'equip clínic."
            } else {
                "No s'han pogut carregar els permisos (error ${e.code()})."
            }
        } catch (e: Exception) {
            error = "No s'ha pogut connectar amb el servidor. " +
                "Comprova que el backend està engegat a 10.0.2.2:8000.\n(${e.message})"
        }
        loading = false
    }

    // Desa un consentiment nou. Primer actualitzem la pantalla (resposta ràpida)
    // i, si el servidor falla, tornem al valor anterior.
    fun save(updated: Consent) {
        if (readOnly) return   // el metge mai no canvia el consentiment
        val previous = consent
        consent = updated
        message = null
        scope.launch {
            try {
                consent = ApiClient.api.setConsent(patientId, updated)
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

        if (readOnly) ReadOnlyNoteCard()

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
                    enabled = !readOnly,
                    onCheckedChange = { save(current.copy(shareWithClinician = it)) },
                )
                ConsentRow(
                    title = "Recerca amb dades anonimitzades",
                    explanation = "Les teves dades, sense identificar-te, ajuden a investigar l'EM.",
                    checked = current.researchAnonymized,
                    enabled = !readOnly,
                    onCheckedChange = { save(current.copy(researchAnonymized = it)) },
                )
                ConsentRow(
                    title = "Ubicació per a dades meteorològiques",
                    explanation = "Només la ciutat, per obtenir la previsió del temps.",
                    checked = current.environmentalLocation,
                    enabled = !readOnly,
                    onCheckedChange = { save(current.copy(environmentalLocation = it)) },
                )
            }
        }

        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

// Nota per al metge: aquesta pantalla és només de lectura.
@Composable
private fun ReadOnlyNoteCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Text(
            "Només el pacient pot canviar aquests permisos. Aquí veus què ha autoritzat.",
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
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
