package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.Session
import kotlinx.coroutines.launch
import retrofit2.HttpException

// ---------------------------------------------------------------------------
// Pantalla principal d'entrada: la persona diu si és pacient o de l'equip clínic.
// Segons el rol, l'app mostra una interfície o l'altra (MainActivity).
// ---------------------------------------------------------------------------

@Composable
fun LoginScreen(onLogin: (Session) -> Unit) {
    var role by rememberSaveable { mutableStateOf<String?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var checking by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun enterAsPatient() {
        val id = code.trim().uppercase()
        if (id.isEmpty()) {
            error = "Escriu el teu codi de pacient."
            return
        }
        checking = true
        error = null
        scope.launch {
            try {
                ApiClient.api.getPatient(id)   // comprova que el codi existeix
                onLogin(Session(Session.ROLE_PATIENT, patientId = id))
            } catch (e: HttpException) {
                error = if (e.code() == 404) "No hi ha cap pacient amb el codi $id." else "Error del servidor (${e.code()})."
            } catch (e: Exception) {
                error = "No s'ha pogut connectar amb el servidor. " +
                    "Comprova que el backend està engegat a 10.0.2.2:8000.\n(${e.message})"
            }
            checking = false
        }
    }

    fun enterAsClinician() {
        val n = name.trim()
        if (n.isEmpty()) {
            error = "Escriu el teu nom."
            return
        }
        onLogin(Session(Session.ROLE_CLINICIAN, name = n))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Text("El meu dia amb EM", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Anticipar la fatiga, entendre-la i fer visible el cost ocult.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text("Qui ets?", style = MaterialTheme.typography.titleLarge)

        RoleCard(
            emoji = "🙋",
            title = "Sóc pacient",
            subtitle = "Registro el meu dia, veig la previsió de demà, les meves dades i el cost ocult.",
            selected = role == Session.ROLE_PATIENT,
            onClick = { role = Session.ROLE_PATIENT; error = null },
        )
        RoleCard(
            emoji = "🩺",
            title = "Sóc de l'equip clínic",
            subtitle = "Metge/essa o infermer/a. Veig els meus pacients que m'han donat permís: el mateix que veuen ells.",
            selected = role == Session.ROLE_CLINICIAN,
            onClick = { role = Session.ROLE_CLINICIAN; error = null },
        )

        when (role) {
            Session.ROLE_PATIENT -> {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it; error = null },
                    label = { Text("Codi de pacient") },
                    placeholder = { Text("P001") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "El codi te'l dona la teva unitat d'EM. No guardem el teu nom. (Demo: de P001 a P060.)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { enterAsPatient() }, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
                    if (checking) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Entrar")
                    }
                }
            }
            Session.ROLE_CLINICIAN -> {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Nom") },
                    placeholder = { Text("Dra. Puig") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { enterAsClinician() }, modifier = Modifier.fillMaxWidth()) { Text("Entrar") }
            }
        }

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Spacer(Modifier.height(8.dp))
        Text(
            "Prototip de hackató: sense contrasenya. No substitueix el criteri de l'equip clínic.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RoleCard(emoji: String, title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
        ),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 32.sp)
            Spacer(Modifier.size(16.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
