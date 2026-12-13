package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.PatientProfile
import cat.bitsxlamarato.emday.data.ProfileIn
import cat.bitsxlamarato.emday.ui.theme.EmAccentCard
import cat.bitsxlamarato.emday.ui.theme.EmCard
import cat.bitsxlamarato.emday.ui.theme.EmColors
import cat.bitsxlamarato.emday.ui.theme.EmPill
import cat.bitsxlamarato.emday.ui.theme.EmShapes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.util.Locale

// ---------------------------------------------------------------------------
// "El meu perfil (opcional)": EDSS, altres malalties cròniques, PHQ-2 (ànim) i
// GAD-2 (ansietat). Ajusta les prediccions des del primer dia (Berrigan et al.,
// Neurology 2016: la depressió és el factor que més pesa en la fatiga de l'EM,
// seguida de l'ansietat, la discapacitat i les comorbiditats).
// El pacient el pot omplir; el metge només el veu (si hi ha consentiment).
// ---------------------------------------------------------------------------

/** Respostes oficials del PHQ-2 / GAD-2 (0-3 cadascuna). */
private val FrequencyOptions = listOf(
    0 to "Gens",
    1 to "Alguns dies",
    2 to "Més de la meitat dels dies",
    3 to "Gairebé cada dia",
)

private const val ScreeningIntro =
    "Durant les últimes 2 setmanes, amb quina freqüència t'han afectat aquests problemes?"

private val Phq2Items = listOf(
    "Poc interès o plaer per fer coses",
    "Sentir-te trist/a, deprimit/da o sense esperança",
)

private val Gad2Items = listOf(
    "Sentir-te nerviós/osa, ansiós/osa o amb els nervis a flor de pell",
    "No poder deixar de preocupar-te o no poder controlar-ho",
)

/** EDSS amb coma decimal (p. ex. "2,0"). */
private fun edssText(edss: Double?): String =
    edss?.let { String.format(Locale.ROOT, "%.1f", it).replace('.', ',') } ?: "Encara no indicat"

@Composable
fun ProfileCard(
    patientId: String,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    var profile by remember(patientId) { mutableStateOf<PatientProfile?>(null) }
    var loading by remember(patientId) { mutableStateOf(true) }
    var loadError by remember(patientId) { mutableStateOf<String?>(null) }
    var noConsent by remember(patientId) { mutableStateOf(false) }
    var reloadKey by remember(patientId) { mutableIntStateOf(0) }
    val viewer = if (readOnly) "clinician" else "patient"

    LaunchedEffect(patientId, readOnly, reloadKey) {
        loading = true
        loadError = null
        noConsent = false
        try {
            profile = ApiClient.api.getProfile(patientId, viewer)
        } catch (e: CancellationException) {
            throw e   // la pantalla s'ha tancat o es torna a carregar: no és un error
        } catch (e: HttpException) {
            profile = null
            if (e.code() == 403) {
                noConsent = true
            } else {
                loadError = "No s'ha pogut carregar el perfil (error ${e.code()})."
            }
        } catch (e: Exception) {
            profile = null
            loadError = "No s'ha pogut connectar amb el servidor per carregar el perfil."
        }
        loading = false
    }

    EmCard(modifier) {
        ProfileHeader(readOnly)
        val current = profile
        when {
            loading && current == null -> {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = EmColors.Teal)
                }
            }
            noConsent -> {
                Text(
                    "Aquesta persona no ha donat consentiment per compartir les dades amb l'equip clínic.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EmColors.TextMuted,
                )
            }
            current == null -> {
                Text(
                    loadError ?: "Error desconegut",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(
                    onClick = { reloadKey++ },
                    shape = EmShapes.Pill,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tornar-ho a provar")
                }
            }
            readOnly -> ProfileClinicianSummary(current)
            else -> ProfilePatientEditor(patientId, current, onSaved = { profile = it })
        }
    }
}

@Composable
private fun ProfileHeader(readOnly: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(EmColors.Teal.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.AccountCircle, contentDescription = null, tint = EmColors.Teal, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (readOnly) "Perfil del pacient" else "El meu perfil (opcional)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
        }
    }
    Text(
        if (readOnly) {
            "Dades que ajusten les prediccions des del primer dia. Només lectura."
        } else {
            "Ens ajuda a ajustar les prediccions des del primer dia. És opcional i només ho veu el teu equip si ho autoritzes."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = EmColors.TextMuted,
    )
}

// ---------------------------------------------------------------------------
// Vista del pacient: pot omplir-ho tot menys l'EDSS
// ---------------------------------------------------------------------------

@Composable
private fun ProfilePatientEditor(
    patientId: String,
    profile: PatientProfile,
    onSaved: (PatientProfile) -> Unit,
) {
    // L'estat del formulari es reinicia quan arriba un perfil nou (p. ex. després de desar).
    var comorbidities by remember(patientId, profile) { mutableStateOf(profile.comorbidities?.coerceAtMost(4)) }
    var phqAnswers by remember(patientId, profile) { mutableStateOf(listOf<Int?>(null, null)) }
    var gadAnswers by remember(patientId, profile) { mutableStateOf(listOf<Int?>(null, null)) }
    var redoPhq by remember(patientId, profile) { mutableStateOf(false) }
    var redoGad by remember(patientId, profile) { mutableStateOf(false) }
    // Això sobreviu al canvi de perfil: és la resposta de l'últim desat.
    var saving by remember(patientId) { mutableStateOf(false) }
    var saveError by remember(patientId) { mutableStateOf<String?>(null) }
    var savedResult by remember(patientId) { mutableStateOf<PatientProfile?>(null) }
    val scope = rememberCoroutineScope()

    // Només s'envia el que ha canviat (null = no es toca al servidor).
    // "4+" envia 4; si ja hi havia 5 desat i no es toca, no se sobreescriu.
    val comorbToSend = comorbidities?.takeIf { it != profile.comorbidities?.coerceAtMost(4) }
    val phqEditing = profile.phq2 == null || redoPhq
    val gadEditing = profile.gad2 == null || redoGad
    val phqSum = if (phqEditing && phqAnswers.all { it != null }) phqAnswers.sumOf { it ?: 0 } else null
    val gadSum = if (gadEditing && gadAnswers.all { it != null }) gadAnswers.sumOf { it ?: 0 } else null
    val phqPartial = phqEditing && phqAnswers.any { it != null } && phqAnswers.any { it == null }
    val gadPartial = gadEditing && gadAnswers.any { it != null } && gadAnswers.any { it == null }
    val hasChanges = comorbToSend != null || phqSum != null || gadSum != null
    val canSave = hasChanges && !phqPartial && !gadPartial && !saving

    fun touched() {
        savedResult = null
        saveError = null
    }

    fun save() {
        if (!canSave) return
        val body = ProfileIn(comorbidities = comorbToSend, phq2 = phqSum, gad2 = gadSum)
        saving = true
        saveError = null
        savedResult = null
        scope.launch {
            try {
                val result = ApiClient.api.setProfile(patientId, body)
                savedResult = result
                onSaved(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                saveError = if (e.code() == 422) {
                    "Algun valor no és vàlid. Revisa les respostes i torna-ho a provar."
                } else {
                    "No s'ha pogut desar el perfil (error ${e.code()}). Torna-ho a provar."
                }
            } catch (e: Exception) {
                saveError = "No s'ha pogut connectar amb el servidor. Torna-ho a provar."
            } finally {
                saving = false
            }
        }
    }

    // --- EDSS: només lectura (el posa l'equip d'EM) ---
    ProfileEdssRow(profile.edss)

    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

    // --- Altres malalties cròniques ---
    ProfileSectionTitle("Altres malalties cròniques")
    Text(
        "A part de l'EM, quantes malalties cròniques tens? (per exemple, hipertensió, diabetis o migranya)",
        style = MaterialTheme.typography.bodySmall,
        color = EmColors.TextMuted,
    )
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (0..4).forEach { n ->
            val selected = comorbidities == n
            val label = if (n == 4) "4+" else "$n"
            val spoken = when (n) {
                0 -> "Cap altra malaltia crònica"
                1 -> "1 altra malaltia crònica"
                4 -> "4 o més altres malalties cròniques"
                else -> "$n altres malalties cròniques"
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .clip(EmShapes.Pill)
                    .background(if (selected) EmColors.TealContainer else Color.Transparent)
                    .border(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) EmColors.Teal else MaterialTheme.colorScheme.outline,
                        shape = EmShapes.Pill,
                    )
                    .selectable(
                        selected = selected,
                        enabled = !saving,
                        role = Role.RadioButton,
                        onClick = { comorbidities = n; touched() },
                    )
                    .semantics { contentDescription = spoken },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) EmColors.Teal else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

    // --- Estat d'ànim (PHQ-2) ---
    ProfileScreeningSection(
        title = "Estat d'ànim",
        items = Phq2Items,
        stored = profile.phq2,
        editing = phqEditing,
        answers = phqAnswers,
        partial = phqPartial,
        enabled = !saving,
        onAnswer = { i, v -> phqAnswers = phqAnswers.toMutableList().also { it[i] = v }; touched() },
        onRedo = { redoPhq = true; touched() },
        onCancel = { redoPhq = false; phqAnswers = listOf(null, null) },
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

    // --- Ansietat (GAD-2) ---
    ProfileScreeningSection(
        title = "Ansietat",
        items = Gad2Items,
        stored = profile.gad2,
        editing = gadEditing,
        answers = gadAnswers,
        partial = gadPartial,
        enabled = !saving,
        onAnswer = { i, v -> gadAnswers = gadAnswers.toMutableList().also { it[i] = v }; touched() },
        onRedo = { redoGad = true; touched() },
        onCancel = { redoGad = false; gadAnswers = listOf(null, null) },
    )

    // --- Desar ---
    Button(
        onClick = { save() },
        enabled = canSave,
        shape = EmShapes.Pill,
        colors = ButtonDefaults.buttonColors(containerColor = EmColors.Teal),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .heightIn(min = 52.dp),
    ) {
        if (saving) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Desant…")
        } else {
            Text("Desar", style = MaterialTheme.typography.titleSmall)
        }
    }

    saveError?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }

    savedResult?.let { result -> ProfileSavedFeedback(result) }
}

@Composable
private fun ProfileSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.semantics { heading() },
    )
}

// EDSS: es mostra, però el pacient no el pot canviar.
@Composable
private fun ProfileEdssRow(edss: Double?) {
    val value = edssText(edss)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = "Discapacitat, EDSS: $value. L'indica el teu equip d'EM; no es pot canviar des d'aquí."
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Discapacitat (EDSS)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text("L'indica el teu equip d'EM", style = MaterialTheme.typography.bodySmall, color = EmColors.TextMuted)
        }
        Icon(Icons.Filled.Lock, contentDescription = null, tint = EmColors.TextMuted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

// Un qüestionari de 2 preguntes (PHQ-2 o GAD-2). La suma (0-6) és el que es desa;
// com que les respostes individuals no es guarden, si ja hi ha puntuació es mostra
// la puntuació i un botó per tornar a respondre (no es pre-omplen les preguntes).
@Composable
private fun ProfileScreeningSection(
    title: String,
    items: List<String>,
    stored: Int?,
    editing: Boolean,
    answers: List<Int?>,
    partial: Boolean,
    enabled: Boolean,
    onAnswer: (index: Int, value: Int) -> Unit,
    onRedo: () -> Unit,
    onCancel: () -> Unit,
) {
    ProfileSectionTitle(title)
    if (!editing && stored != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = EmColors.Teal, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Respost (puntuació $stored de 6)",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedButton(
            onClick = onRedo,
            enabled = enabled,
            shape = EmShapes.Pill,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("Tornar a respondre")
        }
        return
    }

    Text(ScreeningIntro, style = MaterialTheme.typography.bodyMedium, color = EmColors.TextMuted)
    items.forEachIndexed { index, question ->
        Text(
            "${index + 1}. $question",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 6.dp).semantics { heading() },
        )
        Column(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FrequencyOptions.forEach { (value, label) ->
                ProfileAnswerRow(
                    label = label,
                    selected = answers.getOrNull(index) == value,
                    enabled = enabled,
                    onClick = { onAnswer(index, value) },
                )
            }
        }
    }
    if (partial) {
        Text(
            "Respon les dues preguntes per poder desar aquest apartat.",
            style = MaterialTheme.typography.bodySmall,
            color = EmColors.TextMuted,
        )
    }
    if (stored != null) {
        TextButton(onClick = onCancel, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Cancel·lar (mantenir la puntuació $stored de 6)")
        }
    }
}

// Fila tipus "radio": tota la fila és tocable i TalkBack la llegeix com a opció.
@Composable
private fun ProfileAnswerRow(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(EmShapes.Inner)
            .background(if (selected) EmColors.TealContainer else Color.Transparent)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) EmColors.Teal else MaterialTheme.colorScheme.outline,
                shape = EmShapes.Inner,
            )
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,   // el clic el gestiona la fila
            enabled = enabled,
            colors = RadioButtonDefaults.colors(selectedColor = EmColors.Teal),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

// Després de desar: missatge del backend i, si n'hi ha, els avisos suaus (PHQ-2/GAD-2 ≥ 3).
@Composable
private fun ProfileSavedFeedback(result: PatientProfile) {
    Column(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = EmColors.Teal,
                modifier = Modifier.padding(top = 2.dp).size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text("Perfil desat", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                result.message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = EmColors.TextMuted)
                }
            }
        }
        if (result.notes.isNotEmpty()) {
            EmAccentCard(accent = EmColors.TextMuted) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = EmColors.TextMuted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Un apunt per a tu", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                result.notes.forEach { note ->
                    Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Vista del metge: resum només de lectura
// ---------------------------------------------------------------------------

@Composable
private fun ProfileClinicianSummary(profile: PatientProfile) {
    ProfileSummaryRow("Discapacitat (EDSS)", if (profile.edss != null) edssText(profile.edss) else "No indicat")
    ProfileSummaryRow("Altres malalties cròniques", profile.comorbidities?.toString() ?: "No indicat")
    ProfileSummaryRow(
        "Estat d'ànim (PHQ-2)",
        profile.phq2?.let { "$it/6" } ?: "No respost",
        positive = (profile.phq2 ?: 0) >= 3,
    )
    ProfileSummaryRow(
        "Ansietat (GAD-2)",
        profile.gad2?.let { "$it/6" } ?: "No respost",
        positive = (profile.gad2 ?: 0) >= 3,
    )
    Text(
        "PHQ-2 / GAD-2 ≥3: cribratge positiu",
        style = MaterialTheme.typography.labelSmall,
        color = EmColors.TextMuted,
    )
}

@Composable
private fun ProfileSummaryRow(label: String, value: String, positive: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (positive) {
            EmPill("Cribratge positiu", EmColors.Orange)
            Spacer(Modifier.width(8.dp))
        }
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}
