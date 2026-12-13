package cat.bitsxlamarato.emday.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.Session
import cat.bitsxlamarato.emday.ui.theme.EmColors
import cat.bitsxlamarato.emday.ui.theme.EmShapes
import kotlinx.coroutines.CancellationException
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
    // No és "saveable": si l'activitat es recrea a mig fer la petició, la corrutina es perd
    // i el botó no s'ha de quedar girant per sempre.
    var checking by remember { mutableStateOf(false) }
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                error = if (e.code() == 404) "No hi ha cap pacient amb el codi $id." else "Error del servidor (${e.code()})."
            } catch (e: Exception) {
                error = "No s'ha pogut connectar amb el servidor. " +
                    "Comprova que el backend està engegat a 10.0.2.2:8000.\n(${e.message})"
            } finally {
                checking = false
            }
        }
    }

    fun enterAsClinician() {
        // Mentre es comprova un codi de pacient no deixem entrar com a equip clínic
        // (el resultat tardà del pacient substituiria la sessió del metge).
        if (checking) return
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
            .background(EmColors.Background)
            .verticalScroll(rememberScrollState()),
    ) {
        LoginHeader()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-24).dp)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LoginRoleCard(
                icon = Icons.Filled.Person,
                title = "Sóc pacient",
                subtitle = "Registro el meu dia, veig la previsió de demà, les meves dades i el cost ocult.",
                accent = EmColors.Teal,
                selected = role == Session.ROLE_PATIENT,
                onClick = { role = Session.ROLE_PATIENT; error = null },
            ) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it; error = null },
                    label = { Text("Codi de pacient") },
                    placeholder = { Text("P001") },
                    singleLine = true,
                    shape = EmShapes.Inner,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (!checking) enterAsPatient() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "El codi te'l dona la teva unitat d'EM. No guardem el teu nom. (Demo: de P001 a P060.)",
                    style = MaterialTheme.typography.bodySmall,
                    color = EmColors.TextMuted,
                )
                LoginEnterButton(
                    text = "Entrar com a pacient",
                    loading = checking,
                    color = EmColors.Teal,
                    onClick = { enterAsPatient() },
                )
            }

            LoginRoleCard(
                icon = Icons.Filled.AccountBox,
                title = "Sóc de l'equip clínic",
                subtitle = "Metge/essa o infermer/a. Veig els meus pacients que m'han donat permís: el mateix que veuen ells.",
                accent = EmColors.Teal,
                selected = role == Session.ROLE_CLINICIAN,
                onClick = { role = Session.ROLE_CLINICIAN; error = null },
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Nom") },
                    placeholder = { Text("Dra. Puig") },
                    singleLine = true,
                    shape = EmShapes.Inner,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { enterAsClinician() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                LoginEnterButton(
                    text = "Entrar com a equip clínic",
                    loading = false,
                    enabled = !checking,
                    color = EmColors.Teal,
                    onClick = { enterAsClinician() },
                )
            }

            error?.let { LoginErrorBox(it) }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = EmColors.TextMuted,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Prototip de hackató: sense contrasenya. No substitueix el criteri de l'equip clínic.",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    color = EmColors.TextMuted,
                )
            }
        }
    }
}

// Capçalera tranquil·la: fons verd-blau suau, la cinta de l'EM petita i el nom de l'app.
@Composable
private fun LoginHeader() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .background(Brush.verticalGradient(listOf(EmColors.Teal, EmColors.Teal.copy(alpha = 0.92f))))
            .padding(start = 24.dp, end = 24.dp, top = 40.dp, bottom = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // "Logo": cinta de l'EM dins d'un cercle blanc
        Surface(shape = CircleShape, color = Color.White, modifier = Modifier.size(52.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text("🎗️", fontSize = 24.sp)
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            "El meu dia amb EM",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Text(
            "Anticipar la fatiga, entendre-la i fer visible el cost ocult.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.88f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Qui ets?",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
        )
    }
}

// Targeta gran de rol. Quan està seleccionada, s'obre amb el formulari a dins.
@Composable
private fun LoginRoleCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    form: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = EmShapes.Card,
        colors = CardDefaults.cardColors(containerColor = EmColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else Color(0xFFE1E6EA)),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(EmColors.Background),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = EmColors.TextMuted, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = EmColors.TextMuted)
                }
                Spacer(Modifier.width(8.dp))
                if (selected) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Seleccionat", tint = accent)
                } else {
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, Color(0xFFC5CDD3), CircleShape),
                    )
                }
            }
            AnimatedVisibility(visible = selected) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    form()
                }
            }
        }
    }
}

@Composable
private fun LoginEnterButton(
    text: String,
    loading: Boolean,
    color: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        shape = EmShapes.Pill,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
        } else {
            Text(text, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun LoginErrorBox(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = EmShapes.Inner,
        color = EmColors.RiskHigh.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, EmColors.RiskHigh.copy(alpha = 0.3f)),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = EmColors.RiskHigh, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = EmColors.RiskHigh)
        }
    }
}
