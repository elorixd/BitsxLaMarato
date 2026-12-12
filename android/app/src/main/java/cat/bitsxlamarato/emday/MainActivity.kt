package cat.bitsxlamarato.emday

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.ui.ClinicianPatientPicker
import cat.bitsxlamarato.emday.ui.ConsentScreen
import cat.bitsxlamarato.emday.ui.CostScreen
import cat.bitsxlamarato.emday.ui.DataScreen
import cat.bitsxlamarato.emday.ui.LogScreen
import cat.bitsxlamarato.emday.ui.TomorrowScreen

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
            MaterialTheme {
                if (BuildConfig.ROLE == "clinician") ClinicianApp() else PatientApp()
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

/** App del pacient: 5 pestanyes. */
@Composable
private fun PatientApp() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        bottomBar = { TabBar(patientTabs, selected) { selected = it } },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (selected) {
            0 -> LogScreen(modifier, onSaved = { selected = 1 })
            1 -> TomorrowScreen(modifier)
            2 -> DataScreen(modifier)
            3 -> CostScreen(modifier)
            else -> ConsentScreen(modifier)
        }
    }
}

/**
 * App de l'equip clínic (variant "metge"): primer la llista de pacients que han donat consentiment;
 * després, per al pacient triat, les mateixes pestanyes que veu ell (excepte Registre).
 * Transparència: el metge veu exactament el mateix que el pacient, ni més ni menys.
 */
@Composable
private fun ClinicianApp() {
    var patientId by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableIntStateOf(0) }

    // Amb un pacient obert, el botó enrere del sistema torna a la llista
    BackHandler(enabled = patientId != null) { patientId = null }

    val id = patientId
    if (id == null) {
        Scaffold { padding ->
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
            topBar = { PatientHeader(id, onChange = { patientId = null }) },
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

/** Capçalera sempre visible: pacient actual i botó per canviar-ne. */
@Composable
private fun PatientHeader(patientId: String, onChange: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Pacient $patientId", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Vista de l'equip clínic · només lectura del registre",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = onChange) { Text("Canviar de pacient") }
        }
    }
}
