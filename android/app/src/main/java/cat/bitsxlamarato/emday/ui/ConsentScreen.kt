package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.Consent
import cat.bitsxlamarato.emday.ui.theme.EmCard
import cat.bitsxlamarato.emday.ui.theme.EmColors
import cat.bitsxlamarato.emday.ui.theme.EmHeroCard
import cat.bitsxlamarato.emday.ui.theme.EmPill
import cat.bitsxlamarato.emday.ui.theme.EmShapes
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
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val current = consent

        ConsentHeroHeader(readOnly = readOnly, current = current)

        if (readOnly) ConsentReadOnlyNote()

        when {
            loading && current == null -> {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            current == null -> {
                ConsentErrorCard(error ?: "Error desconegut", onRetry = { reloadKey++ })
            }
            else -> {
                Text(
                    if (readOnly) "Permisos autoritzats pel pacient" else "Tu decideixes per a què serveixen les teves dades",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                )
                ConsentToggleCard(
                    emoji = "👤",
                    accent = EmColors.Teal,
                    title = "Ús personal",
                    explanation = "Necessari per calcular les teves prediccions. No es pot desactivar.",
                    checked = true,
                    enabled = false,
                    required = true,
                    onCheckedChange = {},
                )
                ConsentToggleCard(
                    emoji = "🩺",
                    accent = EmColors.Patient,
                    title = "Compartir amb el meu equip clínic",
                    explanation = "El teu equip clínic veurà a la seva app exactament el mateix que tu a la pestanya Dades, ni més ni menys.",
                    checked = current.shareWithClinician,
                    enabled = !readOnly,
                    onCheckedChange = { save(current.copy(shareWithClinician = it)) },
                )
                ConsentToggleCard(
                    emoji = "🔬",
                    accent = Color(0xFF6A4FB3),
                    title = "Recerca amb dades anonimitzades",
                    explanation = "Les teves dades, sense identificar-te, ajuden a investigar l'EM.",
                    checked = current.researchAnonymized,
                    enabled = !readOnly,
                    onCheckedChange = { save(current.copy(researchAnonymized = it)) },
                )
                ConsentToggleCard(
                    emoji = "🌦️",
                    accent = EmColors.Environment,
                    title = "Ubicació per a dades meteorològiques",
                    explanation = "Només la ciutat, per obtenir la previsió del temps.",
                    checked = current.environmentalLocation,
                    enabled = !readOnly,
                    onCheckedChange = { save(current.copy(environmentalLocation = it)) },
                )
            }
        }

        message?.let { ConsentMessageBox(it) }

        ConsentPrivacyByDesignCard()
    }
}

// Capçalera amb degradat i un cadenat: transmet confiança.
@Composable
private fun ConsentHeroHeader(readOnly: Boolean, current: Consent?) {
    EmHeroCard(colors = listOf(EmColors.Teal, EmColors.TealLight)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Privacitat i consentiment",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    if (readOnly) "Què ha autoritzat aquesta persona" else "Les teves dades, les teves regles",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                )
            }
        }
        if (current != null) {
            val active = 1 + listOf(
                current.shareWithClinician,
                current.researchAnonymized,
                current.environmentalLocation,
            ).count { it }
            Spacer(Modifier.size(12.dp))
            Surface(shape = EmShapes.Pill, color = Color.White.copy(alpha = 0.18f)) {
                Text(
                    "$active de 4 permisos actius",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }
    }
}

// Nota per al metge: aquesta pantalla és només de lectura.
@Composable
private fun ConsentReadOnlyNote() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = EmShapes.Inner,
        color = EmColors.OrangeContainer,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, contentDescription = null, tint = EmColors.Orange, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                "Només el pacient pot canviar aquests permisos. Aquí veus què ha autoritzat.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

// Una targeta amb icona, títol, explicació i interruptor.
@Composable
private fun ConsentToggleCard(
    emoji: String,
    accent: Color,
    title: String,
    explanation: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    required: Boolean = false,
) {
    EmCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(emoji, fontSize = 24.sp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(explanation, style = MaterialTheme.typography.bodySmall, color = EmColors.TextMuted)
                when {
                    required -> EmPill("Sempre actiu", EmColors.Teal)
                    checked -> EmPill("Autoritzat", EmColors.RiskLow)
                    else -> EmPill("No autoritzat", EmColors.TextMuted)
                }
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = EmColors.Teal,
                    disabledCheckedTrackColor = EmColors.Teal.copy(alpha = 0.45f),
                    disabledCheckedThumbColor = Color.White,
                ),
            )
        }
    }
}

// Privacitat des del disseny: com cuidem les dades.
@Composable
private fun ConsentPrivacyByDesignCard() {
    EmCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = EmColors.Teal, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Privacitat des del disseny",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        ConsentBullet("Les dades estan pseudonimitzades: no guardem el teu nom.")
        ConsentBullet("Les dades de salut són una categoria especial segons el RGPD.")
        ConsentBullet("Pots canviar el teu consentiment en qualsevol moment.")
        ConsentBullet("L'app no fa diagnòstics ni substitueix el teu equip clínic.")
    }
}

@Composable
private fun ConsentBullet(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = EmColors.TealLight,
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ConsentErrorCard(text: String, onRetry: () -> Unit) {
    EmCard {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = EmColors.RiskHigh, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = onRetry,
            shape = EmShapes.Pill,
            colors = ButtonDefaults.buttonColors(containerColor = EmColors.Teal),
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Tornar-ho a provar")
        }
    }
}

@Composable
private fun ConsentMessageBox(text: String) {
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
