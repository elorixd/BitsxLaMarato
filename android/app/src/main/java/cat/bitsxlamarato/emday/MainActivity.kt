package cat.bitsxlamarato.emday

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import cat.bitsxlamarato.emday.ui.ClinicianScreen
import cat.bitsxlamarato.emday.ui.ConsentScreen
import cat.bitsxlamarato.emday.ui.CostScreen
import cat.bitsxlamarato.emday.ui.DataScreen
import cat.bitsxlamarato.emday.ui.LogScreen
import cat.bitsxlamarato.emday.ui.TomorrowScreen

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Registre", Icons.Filled.Edit),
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
                if (BuildConfig.ROLE == "clinician") {
                    // App de l'equip clínic (variant "metge"): només consulta, sense registres ni enquestes.
                    Scaffold { padding -> ClinicianScreen(Modifier.padding(padding)) }
                } else {
                    PatientApp()
                }
            }
        }
    }
}

/** App del pacient: 5 pestanyes. */
@Composable
private fun PatientApp() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = selected == i,
                        onClick = { selected = i },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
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
