package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.Expense
import cat.bitsxlamarato.emday.data.ExpenseIn
import cat.bitsxlamarato.emday.data.HiddenCost
import kotlinx.coroutines.launch
import java.util.Locale

// ---------------------------------------------------------------------------
// Pantalla "Cost ocult": quant paga la família de la seva butxaca mentre
// espera que es resolgui l'ajut públic (dependència / discapacitat).
// ---------------------------------------------------------------------------

// Categories de despesa: clau que espera el backend -> text en català.
private val categoryLabels = linkedMapOf(
    "fisioterapia" to "Fisioteràpia",
    "desplacaments" to "Desplaçaments",
    "adaptacions" to "Adaptacions i material de la llar",
    "material" to "Material",
    "cures_informals" to "Cures informals",
    "altres" to "Altres",
)

// Color taronja del titular.
private val Orange = Color(0xFFE65100)

// Formata un import en euros amb separador de milers, p. ex. "1.234,50 €".
private fun formatEur(value: Double): String =
    String.format(Locale.forLanguageTag("ca-ES"), "%,.2f €", value)

// Converteix el text que escriu l'usuari a número (accepta "12,5" i "12.5").
private fun parseNumber(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()

@Composable
fun CostScreen(modifier: Modifier = Modifier) {
    // Estat de la pantalla
    var summary by remember { mutableStateOf<HiddenCost?>(null) }
    // Despeses afegides per la persona des de l'app (per a la fila desplegable "Afegits")
    var added by remember { mutableStateOf<List<Expense>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    // Cada cop que incrementem aquest número es torna a carregar el resum.
    var reloadKey by remember { mutableIntStateOf(0) }

    // Carrega el resum del servidor (s'executa en obrir la pantalla i en cada reloadKey nou).
    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        try {
            summary = ApiClient.api.hiddenCost(ApiClient.patientId)
            // Si la llista falla, el resum es mostra igualment (sense la fila "Afegits")
            added = try {
                ApiClient.api.expenses(ApiClient.patientId).filter { it.source == "app" }
            } catch (e: Exception) {
                emptyList()
            }
        } catch (e: Exception) {
            error = "No s'ha pogut connectar amb el servidor. " +
                "Comprova que el backend està engegat a 10.0.2.2:8000.\n(${e.message})"
        }
        loading = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("El cost ocult de l'espera", style = MaterialTheme.typography.headlineSmall)

        when {
            loading && summary == null -> {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            error != null && summary == null -> {
                Text(error ?: "", color = MaterialTheme.colorScheme.error)
                Button(onClick = { reloadKey++ }) { Text("Tornar-ho a provar") }
            }
            else -> {
                val data = summary
                if (data != null) {
                    HeadlineCard(data)
                    WaitInfoCard(data)
                    BreakdownCard(data, added)
                }
            }
        }

        // El formulari sempre es mostra; en afegir una despesa es recarrega el resum.
        AddExpenseCard(onAdded = { reloadKey++ })
    }
}

// Targeta taronja amb la xifra principal.
@Composable
private fun HeadlineCard(data: HiddenCost) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Orange, contentColor = Color.White),
    ) {
        Column(Modifier.padding(20.dp)) {
            val aid = data.aid
            if (aid != null) {
                Text("Has pagat", style = MaterialTheme.typography.titleMedium)
                Text(
                    formatEur(aid.outOfPocketDuringWaitEur),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "de la teva butxaca mentre esperaves l'ajut",
                    style = MaterialTheme.typography.titleMedium,
                )
            } else {
                // Encara no sabem quan es va demanar l'ajut: mostrem el total.
                Text("Has pagat en total", style = MaterialTheme.typography.titleMedium)
                Text(
                    formatEur(data.totalEur),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Registra la data de sol·licitud de l'ajut per veure quant has pagat mentre esperaves.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

// Targeta amb els dies d'espera i la barra de progrés respecte al termini legal.
@Composable
private fun WaitInfoCard(data: HiddenCost) {
    val aid = data.aid ?: return   // sense dades de l'ajut no hi ha res a mostrar

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${aid.waitingDays} dies esperant " +
                    "(termini legal: ${aid.legalMaxDays} · objectiu Pla Cura: ${aid.plaCuraTargetDays})",
                style = MaterialTheme.typography.titleMedium,
            )
            val statusText = if (aid.status == "resolt") "Resolt" else "En espera"
            Text("Estat: $statusText")

            // Fracció del termini legal consumida (màxim 1 = barra plena).
            val fraction = if (aid.legalMaxDays > 0) {
                (aid.waitingDays.toFloat() / aid.legalMaxDays).coerceIn(0f, 1f)
            } else {
                0f
            }
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = if (aid.daysBeyondLegal > 0) Color(0xFFC62828) else Orange,
            )

            if (aid.daysBeyondLegal > 0) {
                Text(
                    "Fa ${aid.daysBeyondLegal} dies que s'ha superat el termini legal.",
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    "Cost del retard més enllà del termini legal: ${formatEur(aid.costOfDelayBeyondLegalEur)}",
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

// Targeta amb el desglossament per categories.
@Composable
private fun BreakdownCard(data: HiddenCost, added: List<Expense>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Desglossament", style = MaterialTheme.typography.titleMedium)
            if (data.byCategory.isEmpty()) {
                Text("Encara no has registrat cap despesa.")
            }
            data.byCategory.forEach { (key, amount) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(categoryLabels[key] ?: key, modifier = Modifier.weight(1f))
                    Text(formatEur(amount), fontWeight = FontWeight.Bold)
                }
            }
            if (added.isNotEmpty()) AddedExpensesRow(added)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("Total", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text(formatEur(data.totalEur), fontWeight = FontWeight.Bold)
            }
            Text(
                "Hores de cures informals: ${String.format(Locale.forLanguageTag("ca-ES"), "%,.1f", data.informalCareHours)} h",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

// Fila desplegable "Afegits": les despeses que la persona ha afegit des de l'app.
// Ja estan sumades a les categories de dalt; aquí es poden veure una a una.
@Composable
private fun AddedExpensesRow(added: List<Expense>) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${if (expanded) "▾" else "▸"} Afegits (${added.size})",
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(formatEur(added.sumOf { it.amountEur }), fontWeight = FontWeight.Bold)
        }
        if (expanded) {
            Text(
                "Ja inclosos a les categories de dalt.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            added.forEach { e ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp)) {
                    Column(Modifier.weight(1f)) {
                        val hours = e.hours?.let { " · ${String.format(Locale.forLanguageTag("ca-ES"), "%,.1f", it)} h" } ?: ""
                        Text("${categoryLabels[e.category] ?: e.category}$hours", style = MaterialTheme.typography.bodyMedium)
                        val detail = listOfNotNull(e.date, e.description?.takeIf { it.isNotBlank() }).joinToString(" · ")
                        Text(detail, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(formatEur(e.amountEur), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

// Formulari per afegir una despesa nova.
@Composable
private fun AddExpenseCard(onAdded: () -> Unit) {
    var category by remember { mutableStateOf("fisioterapia") }
    var amountText by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Per a cures informals s'introdueixen hores en lloc d'euros.
    val isHours = category == "cures_informals"

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Afegir despesa", style = MaterialTheme.typography.titleMedium)

            // Xips de categoria, 2 per fila perquè els textos llargs hi càpiguen.
            categoryLabels.entries.chunked(2).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { (key, label) ->
                        FilterChip(
                            selected = category == key,
                            onClick = { category = key },
                            label = { Text(label) },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text(if (isHours) "Hores" else "Import (€)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            if (isHours) {
                Text(
                    "Les hores de cures informals es valoren a 10 €/h.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Descripció (opcional)") },
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                enabled = !sending,
                onClick = {
                    val number = parseNumber(amountText)
                    if (number == null || number <= 0) {
                        message = "Escriu un número vàlid més gran que 0."
                        return@Button
                    }
                    // Enviem hores o euros segons la categoria.
                    val expense = ExpenseIn(
                        category = category,
                        amountEur = if (isHours) null else number,
                        hours = if (isHours) number else null,
                        description = description.trim(),
                    )
                    sending = true
                    message = null
                    scope.launch {
                        try {
                            val created = ApiClient.api.addExpense(ApiClient.patientId, expense)
                            message = "Despesa afegida (${formatEur(created.amountEur)})."
                            amountText = ""
                            description = ""
                            onAdded()   // recarrega el resum
                        } catch (e: Exception) {
                            message = "No s'ha pogut desar la despesa: ${e.message}"
                        }
                        sending = false
                    }
                },
            ) {
                Text(if (sending) "Desant..." else "Afegir")
            }

            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
