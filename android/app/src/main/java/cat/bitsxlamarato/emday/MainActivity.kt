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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.data.ApiClient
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
            EmTheme {
                val context = LocalContext.current
                // Sessió desada al mòbil: si no n'hi ha, primer la pantalla d'entrada
                var session by remember { mutableStateOf(SessionStore.load(context)) }
                val logout = {
                    SessionStore.clear(context)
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
                        PatientApp(id, onLogout = logout)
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
                icon = { Icon(tab.icon, contentDescription = tab.label) },
                label = { Text(tab.label) },
            )
        }
    }
}

/** Interfície del pacient: 5 pestanyes. */
@Composable
private fun PatientApp(patientId: String, onLogout: () -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            SessionHeader(
                title = "Pacient $patientId",
                subtitle = "El meu dia amb EM",
                actionText = "Tancar sessió",
                onAction = onLogout,
            )
        },
        bottomBar = { TabBar(patientTabs, selected) { selected = it } },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (selected) {
            0 -> LogScreen(modifier, patientId = patientId, onSaved = { selected = 1 })
            1 -> TomorrowScreen(modifier, patientId = patientId)
            2 -> DataScreen(modifier, patientId = patientId)
            3 -> CostScreen(modifier, patientId = patientId)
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

/** Capçalera sempre visible: qui és (o quin pacient es mira) i una acció (tancar sessió / canviar de pacient). */
@Composable
private fun SessionHeader(title: String, subtitle: String, actionText: String, onAction: () -> Unit) {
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
            TextButton(onClick = onAction) { Text(actionText) }
        }
    }
}
