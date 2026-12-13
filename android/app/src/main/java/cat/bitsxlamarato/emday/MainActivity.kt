package cat.bitsxlamarato.emday

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.DisplayPrefs
import cat.bitsxlamarato.emday.data.Session
import cat.bitsxlamarato.emday.data.SessionStore
import cat.bitsxlamarato.emday.ui.ClinicianPatientPicker
import cat.bitsxlamarato.emday.ui.ConsentScreen
import cat.bitsxlamarato.emday.ui.CostScreen
import cat.bitsxlamarato.emday.ui.DataScreen
import cat.bitsxlamarato.emday.ui.LoginScreen
import cat.bitsxlamarato.emday.ui.LogScreen
import cat.bitsxlamarato.emday.ui.TomorrowScreen
import cat.bitsxlamarato.emday.ui.theme.EmTheme

private data class Tab(val label: String, val icon: ImageVector)

/** En mode simple, el pacient només veu l'essencial: registrar, demà i despeses. */
private val simplePatientTabs = setOf("Registre", "Demà", "Cost ocult")

/** Pestanyes de l'app del pacient. */
private val patientTabs = listOf(
    Tab("Registre", Icons.Filled.Edit),
    Tab("Demà", Icons.Filled.DateRange),
    Tab("Dades", Icons.Filled.Info),
    Tab("Cost ocult", Icons.Filled.ShoppingCart),
    Tab("Privacitat", Icons.Filled.Lock),
)

/** Pestanyes de l'app de l'equip clínic: les mateixes, excepte Registre. */
private val clinicianTabs = listOf(
    Tab("Demà", Icons.Filled.DateRange),
    Tab("Dades", Icons.Filled.Info),
    Tab("Cost ocult", Icons.Filled.ShoppingCart),
    Tab("Privacitat", Icons.Filled.Lock),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = LocalContext.current
            // Mode simple / detallat: preferència del pacient desada al mòbil
            var simple by remember { mutableStateOf(DisplayPrefs.isSimple(context)) }
            val setSimple = { value: Boolean ->
                DisplayPrefs.setSimple(context, value)
                simple = value
            }
            // Sessió desada al mòbil: si no n'hi ha, primer la pantalla d'entrada
            var session by remember { mutableStateOf(SessionStore.load(context)) }
            // El mode simple només és per al pacient (l'entrada i l'equip clínic, sempre detallats)
            EmTheme(simple = simple && session?.role == Session.ROLE_PATIENT) {
                val logout = {
                    SessionStore.clear(context)
                    ApiClient.patientId = BuildConfig.PATIENT_ID   // torna al valor per defecte
                    session = null
                }
                val s = session
                when {
                    s == null -> LoginScreen(onLogin = {
                        SessionStore.save(context, it)
                        session = it
                    })
                    s.role == Session.ROLE_CLINICIAN -> ClinicianApp(s.name ?: "Equip clínic", onLogout = logout)
                    else -> {
                        val id = s.patientId ?: ApiClient.patientId
                        ApiClient.patientId = id   // pantalles que encara fan servir el valor per defecte
                        PatientApp(id, simple = simple, onSimpleChange = setSimple, onLogout = logout)
                    }
                }
            }
        }
    }
}

@Composable
private fun TabBar(tabs: List<Tab>, selected: Int, onSelect: (Int) -> Unit) {
    NavigationBar {
        tabs.forEachIndexed { i, tab ->
            NavigationBarItem(
                selected = selected == i,
                onClick = { onSelect(i) },
                // L'etiqueta ja és visible: la icona és decorativa (TalkBack no la repeteix)
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label) },
            )
        }
    }
}

/** Interfície del pacient: 5 pestanyes (3 en mode simple). */
@Composable
private fun PatientApp(
    patientId: String,
    simple: Boolean,
    onSimpleChange: (Boolean) -> Unit,
    onLogout: () -> Unit,
) {
    val tabs = if (simple) patientTabs.filter { it.label in simplePatientTabs } else patientTabs
    // Recordem la pestanya pel nom: en canviar de mode, si existeix, es queda on era
    var selectedLabel by rememberSaveable { mutableStateOf(tabs.first().label) }
    if (tabs.none { it.label == selectedLabel }) selectedLabel = tabs.first().label
    val selected = tabs.indexOfFirst { it.label == selectedLabel }

    Scaffold(
        topBar = {
            SessionHeader(
                title = "Pacient $patientId",
                subtitle = "El meu dia amb EM",
                actionText = "Tancar sessió",
                onAction = onLogout,
                confirmText = LOGOUT_CONFIRM,
                simple = simple,
                onSimpleChange = onSimpleChange,
            )
        },
        bottomBar = { TabBar(tabs, selected) { selectedLabel = tabs[it].label } },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (selectedLabel) {
            "Registre" -> LogScreen(modifier, patientId = patientId, onSaved = { selectedLabel = "Demà" })
            "Demà" -> TomorrowScreen(modifier, patientId = patientId)
            "Dades" -> DataScreen(modifier, patientId = patientId)
            "Cost ocult" -> CostScreen(modifier, patientId = patientId)
            else -> ConsentScreen(modifier, patientId = patientId)
        }
    }
}

/**
 * Interfície de l'equip clínic: primer la llista de pacients que han donat consentiment;
 * després, per al pacient triat, les mateixes pestanyes que veu ell (excepte Registre).
 * Transparència: el metge veu exactament el mateix que el pacient, ni més ni menys.
 */
@Composable
private fun ClinicianApp(name: String, onLogout: () -> Unit) {
    var patientId by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableIntStateOf(0) }

    // Amb un pacient obert, el botó enrere del sistema torna a la llista
    BackHandler(enabled = patientId != null) { patientId = null }

    val id = patientId
    if (id == null) {
        Scaffold(
            topBar = {
                SessionHeader(
                    title = name,
                    subtitle = "Equip clínic",
                    actionText = "Tancar sessió",
                    onAction = onLogout,
                    confirmText = LOGOUT_CONFIRM,
                )
            },
        ) { padding ->
            ClinicianPatientPicker(
                modifier = Modifier.padding(padding),
                onOpen = {
                    selected = 0
                    patientId = it
                },
            )
        }
    } else {
        Scaffold(
            topBar = {
                SessionHeader(
                    title = "Pacient $id",
                    subtitle = "$name · vista de l'equip clínic (sense Registre)",
                    actionText = "Canviar de pacient",
                    onAction = { patientId = null },
                )
            },
            bottomBar = { TabBar(clinicianTabs, selected) { selected = it } },
        ) { padding ->
            val modifier = Modifier.padding(padding)
            when (selected) {
                0 -> TomorrowScreen(modifier, patientId = id, viewer = "clinician")
                1 -> DataScreen(modifier, patientId = id, viewer = "clinician")
                2 -> CostScreen(modifier, patientId = id, viewer = "clinician")
                else -> ConsentScreen(modifier, patientId = id, readOnly = true)
            }
        }
    }
}

/** Pregunta abans de tancar la sessió (el botó és al costat de l'interruptor "Mode simple"). */
private const val LOGOUT_CONFIRM = "Vols tancar la sessió?"

/**
 * Capçalera sempre visible: qui és (o quin pacient es mira) i una acció (tancar sessió / canviar de pacient).
 * Per al pacient ([onSimpleChange] no nul) inclou l'interruptor "Mode simple".
 * Si [confirmText] no és nul, l'acció es confirma abans amb un diàleg (Sí / No).
 */
@Composable
private fun SessionHeader(
    title: String,
    subtitle: String,
    actionText: String,
    onAction: () -> Unit,
    confirmText: String? = null,
    simple: Boolean = false,
    onSimpleChange: ((Boolean) -> Unit)? = null,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (confirming && confirmText != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            text = { Text(confirmText, style = MaterialTheme.typography.titleMedium) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onAction()
                }) { Text("Sí") }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("No") }
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
            if (onSimpleChange != null) {
                // Tota la columna és l'interruptor: TalkBack llegeix "Mode simple" i l'estat
                Column(
                    modifier = Modifier
                        .toggleable(value = simple, role = Role.Switch, onValueChange = onSimpleChange)
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Switch(checked = simple, onCheckedChange = null)
                    Text("Mode simple", style = MaterialTheme.typography.labelSmall)
                }
            }
            TextButton(onClick = { if (confirmText != null) confirming = true else onAction() }) {
                Text(actionText)
            }
        }
    }
}
