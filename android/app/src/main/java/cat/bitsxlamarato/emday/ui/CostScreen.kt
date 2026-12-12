package cat.bitsxlamarato.emday.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
private val OrangeLight = Color(0xFFFF8F00)

// Un color per categoria (gràfic circular, llegenda i llistes).
private val categoryColors = mapOf(
    "fisioterapia" to Color(0xFF1E88E5),
    "desplacaments" to Color(0xFFFB8C00),
    "adaptacions" to Color(0xFF00897B),
    "material" to Color(0xFF8E24AA),
    "cures_informals" to Color(0xFFD81B60),
    "altres" to Color(0xFF757575),
)

private fun colorFor(key: String): Color = categoryColors[key] ?: Color(0xFF9E9E9E)

private val CardShape = RoundedCornerShape(20.dp)

// Formata un import en euros amb separador de milers, p. ex. "1.234,50 €".
private fun formatEur(value: Double): String =
    String.format(Locale.forLanguageTag("ca-ES"), "%,.2f €", value)

// Import arrodonit, per a llocs amb poc espai (centre del gràfic): "1.235 €".
private fun formatEurShort(value: Double): String =
    String.format(Locale.forLanguageTag("ca-ES"), "%,.0f €", value)

// Converteix el text que escriu l'usuari a número (accepta "12,5" i "12.5").
private fun parseNumber(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()

@Composable
fun CostScreen(modifier: Modifier = Modifier) {
    // Estat de la pantalla
    var summary by remember { mutableStateOf<HiddenCost?>(null) }
    // Totes les despeses (es mostren dins de cada categoria desplegable; les de l'app, marcades)
    var expenses by remember { mutableStateOf<List<Expense>>(emptyList()) }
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
            // Si la llista falla, el resum es mostra igualment (sense el detall de cada categoria)
            expenses = try {
                ApiClient.api.expenses(ApiClient.patientId)
                    .sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.id })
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
        Column {
            Text(
                "El cost ocult de l'espera",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "El que paga la família mentre espera l'ajut públic",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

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
                    DistributionCard(data)
                    BreakdownCard(data, expenses)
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
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Orange, contentColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(OrangeLight, Orange)))
                .padding(24.dp),
        ) {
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

    Card(Modifier.fillMaxWidth(), shape = CardShape) {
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

// Gràfic circular (donut) amb el pes de cada categoria + llegenda amb percentatges.
@Composable
private fun DistributionCard(data: HiddenCost) {
    val slices = data.byCategory.entries
        .filter { it.value > 0 }
        .sortedByDescending { it.value }
    if (slices.isEmpty()) return
    val total = slices.sumOf { it.value }

    // Animació d'entrada: el donut es "dibuixa" en obrir la pantalla.
    val progress = remember { Animatable(0f) }
    LaunchedEffect(slices) {
        progress.snapTo(0f)
        progress.animateTo(1f, animationSpec = tween(durationMillis = 900))
    }

    Card(Modifier.fillMaxWidth(), shape = CardShape) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "On van els diners",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(200.dp)) {
                    val strokeWidth = 34.dp.toPx()
                    val diameter = size.minDimension - strokeWidth
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    // Petit espai blanc entre trossos (si n'hi ha més d'un)
                    val gap = if (slices.size > 1) 1.5f else 0f
                    var start = -90f
                    slices.forEach { (key, value) ->
                        val sweep = (value / total * 360.0).toFloat() * progress.value
                        drawArc(
                            color = colorFor(key),
                            startAngle = start,
                            sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(diameter, diameter),
                            style = Stroke(width = strokeWidth),
                        )
                        start += sweep
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Total",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatEurShort(total),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Llegenda
            slices.forEach { (key, value) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(colorFor(key)),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        categoryLabels[key] ?: key,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        String.format(Locale.forLanguageTag("ca-ES"), "%.0f %%", 100 * value / total),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        formatEurShort(value),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

// Targeta amb el desglossament per categories (desplegables amb la llista de despeses).
@Composable
private fun BreakdownCard(data: HiddenCost, expenses: List<Expense>) {
    Card(Modifier.fillMaxWidth(), shape = CardShape) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "Les teves despeses",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (data.byCategory.isEmpty()) {
                Text("Encara no has registrat cap despesa.")
            } else {
                Text(
                    "Toca una categoria per veure'n el detall.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))

            val byCategory = expenses.groupBy { it.category }
            data.byCategory.entries
                .sortedByDescending { it.value }
                .forEach { (key, amount) ->
                    CategoryRow(key, amount, byCategory[key].orEmpty())
                }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("Total", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text(formatEur(data.totalEur), fontWeight = FontWeight.Bold)
            }
            Text(
                "Hores de cures informals: ${String.format(Locale.forLanguageTag("ca-ES"), "%,.1f", data.informalCareHours)} h",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// Quantes despeses es mostren en desplegar una categoria abans de "Mostra-les totes".
private const val PREVIEW_COUNT = 5

// Fila d'una categoria, desplegable: a dins, totes les seves despeses (les més recents primer).
// Les afegides des de l'app porten l'etiqueta "Afegida per tu".
@Composable
private fun CategoryRow(key: String, amount: Double, items: List<Expense>) {
    var expanded by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    val color = colorFor(key)

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 10.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(categoryLabels[key] ?: key, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (items.size == 1) "1 despesa" else "${items.size} despeses",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(formatEur(amount), fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(
                if (expanded) "▾" else "▸",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(color.copy(alpha = 0.06f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (items.isEmpty()) {
                    Text(
                        "No hi ha cap despesa en aquesta categoria.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val visible = if (showAll) items else items.take(PREVIEW_COUNT)
                visible.forEach { e -> ExpenseItem(e, color) }

                if (items.size > PREVIEW_COUNT) {
                    TextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "Mostra'n menys" else "Mostra-les totes (${items.size})")
                    }
                }
            }
        }
    }
}

// Una despesa dins de la llista d'una categoria.
@Composable
private fun ExpenseItem(e: Expense, color: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val title = e.description?.takeIf { it.isNotBlank() } ?: (categoryLabels[e.category] ?: e.category)
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val hours = e.hours?.let {
                    " · ${String.format(Locale.forLanguageTag("ca-ES"), "%,.1f", it)} h"
                } ?: ""
                Text(
                    "${e.date}$hours",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (e.source == "app") {
                    Spacer(Modifier.width(6.dp))
                    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.15f)) {
                        Text(
                            "Afegida per tu",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = color,
                        )
                    }
                }
            }
        }
        Text(formatEur(e.amountEur), style = MaterialTheme.typography.bodyMedium)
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

    Card(Modifier.fillMaxWidth(), shape = CardShape) {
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
