package cat.bitsxlamarato.emday.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import cat.bitsxlamarato.emday.ui.theme.EmAccentCard
import cat.bitsxlamarato.emday.ui.theme.LocalSimpleMode
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.key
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
import cat.bitsxlamarato.emday.ui.theme.EmColors
import cat.bitsxlamarato.emday.ui.theme.EmShapes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import retrofit2.HttpException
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

// Color taronja (cinta de l'EM): només com a accent suau.
private val Orange = EmColors.Orange

// Paleta suau i harmònica per categoria (tints de verd blavós, taronja i gris):
// menys tons saturats a la vegada = menys estímul visual.
private val categoryColors = mapOf(
    "fisioterapia" to Color(0xFF4F9A92),
    "desplacaments" to Color(0xFFE3A57C),
    "adaptacions" to Color(0xFF9CCAC4),
    "material" to Color(0xFFBFB2A5),
    "cures_informals" to Color(0xFFC98A63),
    "altres" to Color(0xFFAAB4BA),
)

private fun colorFor(key: String): Color = categoryColors[key] ?: Color(0xFF9E9E9E)

// Colors de l'etiqueta "qui l'ha afegit": pacient (gris) i equip clínic (verd blavós).
private val AddedByPatient = EmColors.TextMuted
private val AddedByClinician = EmColors.Teal

// Missatge quan el metge demana dades d'algú que no les comparteix (HTTP 403).
private const val NO_CONSENT_MSG =
    "Aquesta persona no ha donat consentiment per compartir les dades amb l'equip clínic."

private val CardShape = EmShapes.Card

// Xifra principal: taronja fosc (llegible i tranquil sobre el fons tenyit).
private val AmountColor = Color(0xFF8A3A00)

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
fun CostScreen(
    modifier: Modifier = Modifier,
    patientId: String = ApiClient.patientId,
    viewer: String = "patient",
) {
    val isClinician = viewer == "clinician"
    // Estat de la pantalla (és de cada pacient: si canvia el pacient o el visor, es reinicia)
    var summary by remember(patientId, viewer) { mutableStateOf<HiddenCost?>(null) }
    // Totes les despeses (es mostren dins de cada categoria desplegable; les afegides, marcades)
    var expenses by remember(patientId, viewer) { mutableStateOf<List<Expense>>(emptyList()) }
    var loading by remember(patientId, viewer) { mutableStateOf(true) }
    var error by remember(patientId, viewer) { mutableStateOf<String?>(null) }
    // Cada cop que incrementem aquest número es torna a carregar el resum.
    var reloadKey by remember { mutableIntStateOf(0) }

    // Carrega el resum del servidor (en obrir la pantalla, en canviar de pacient i en cada reloadKey nou).
    LaunchedEffect(patientId, viewer, reloadKey) {
        loading = true
        error = null
        try {
            summary = ApiClient.api.hiddenCost(patientId, viewer)
            // Si la llista falla, el resum es mostra igualment (sense el detall de cada categoria)
            expenses = try {
                ApiClient.api.expenses(patientId)
                    .sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.id })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e   // la pantalla s'ha tancat o es torna a carregar: no és un error
        } catch (e: HttpException) {
            summary = null
            error = if (e.code() == 403) NO_CONSENT_MSG else "No s'han pogut carregar les dades (error ${e.code()})."
        } catch (e: Exception) {
            error = "No s'ha pogut connectar amb el servidor. " +
                "Comprova que el backend està engegat a 10.0.2.2:8000.\n(${e.message})"
        }
        loading = false
    }

    val simple = LocalSimpleMode.current
    if (simple) {
        SimpleCostContent(
            modifier = modifier,
            patientId = patientId,
            viewer = viewer,
            summary = summary,
            loading = loading,
            error = error,
            onRetry = { reloadKey++ },
            onAdded = { reloadKey++ },
        )
        return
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
                    // Si una recàrrega falla, seguim mostrant les dades d'abans, però avisem.
                    error?.let { ReloadErrorLine(it, onRetry = { reloadKey++ }) }
                    HeadlineCard(data, isClinician)
                    WaitInfoCard(data)
                    DistributionCard(data)
                    BreakdownCard(data, expenses, isClinician)
                }
            }
        }

        // El formulari sempre es mostra; en afegir una despesa es recarrega el resum.
        AddExpenseCard(patientId = patientId, viewer = viewer, onAdded = { reloadKey++ })
    }
}

// Línia petita d'error quan una recàrrega falla però encara tenim les dades d'abans.
@Composable
private fun ReloadErrorLine(text: String, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onRetry) { Text("Tornar-ho a provar") }
    }
}

// Targeta tranquil·la (tint taronja suau, text fosc) amb la xifra principal.
// El pacient la llegeix en segona persona; l'equip clínic, en tercera.
@Composable
private fun HeadlineCard(data: HiddenCost, isClinician: Boolean) {
    EmAccentCard(accent = Orange) {
        Column(Modifier.fillMaxWidth()) {
            val aid = data.aid
            if (aid != null) {
                Text(if (isClinician) "Ha pagat" else "Has pagat", style = MaterialTheme.typography.titleMedium)
                Text(
                    formatEur(aid.outOfPocketDuringWaitEur),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = AmountColor,
                )
                val resolved = aid.status == "resolt"
                Text(
                    when {
                        isClinician && resolved -> "de la seva butxaca mentre esperava l'ajut"
                        isClinician -> "de la seva butxaca mentre espera l'ajut (i continua pujant)"
                        resolved -> "de la teva butxaca mentre esperaves l'ajut"
                        else -> "de la teva butxaca mentre esperes l'ajut (i continua pujant)"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            } else {
                // Encara no sabem quan es va demanar l'ajut: mostrem el total.
                Text(
                    if (isClinician) "Ha pagat en total" else "Has pagat en total",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    formatEur(data.totalEur),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = AmountColor,
                )
                Text(
                    if (isClinician) {
                        "Quan es registri la data de sol·licitud de l'ajut es veurà quant ha pagat mentre esperava."
                    } else {
                        "Registra la data de sol·licitud de l'ajut per veure quant has pagat mentre esperaves."
                    },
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
    val resolved = aid.status == "resolt"

    Card(Modifier.fillMaxWidth(), shape = CardShape) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val limits = "(termini legal: ${aid.legalMaxDays} · objectiu Pla Cura: ${aid.plaCuraTargetDays})"
            Text(
                if (resolved) {
                    "Es va resoldre en ${aid.waitingDays} dies $limits"
                } else {
                    "${aid.waitingDays} dies esperant $limits"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            val statusText = if (resolved) "Resolt" else "En espera"
            Text("Estat: $statusText")

            // Fracció del termini legal consumida (màxim 1 = barra plena).
            val fraction = if (aid.legalMaxDays > 0) {
                (aid.waitingDays.toFloat() / aid.legalMaxDays).coerceIn(0f, 1f)
            } else {
                0f
            }
            // Barra fina i de color suau (vermell apagat només si s'ha superat el termini).
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                color = if (aid.daysBeyondLegal > 0) Color(0xFFB85C5C) else Color(0xFFD99A6C),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )

            if (aid.daysBeyondLegal > 0) {
                Text(
                    if (resolved) {
                        "${aid.daysBeyondLegal} dies més enllà del termini legal."
                    } else {
                        "Fa ${aid.daysBeyondLegal} dies que s'ha superat el termini legal."
                    },
                    color = Color(0xFF8E3B3B),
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
        progress.animateTo(1f, animationSpec = tween(durationMillis = 400, easing = LinearOutSlowInEasing))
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
                    val strokeWidth = 26.dp.toPx()
                    val diameter = size.minDimension - strokeWidth
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    // Petit espai blanc entre trossos (si n'hi ha més d'un)
                    val gap = if (slices.size > 1) 2f else 0f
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
private fun BreakdownCard(data: HiddenCost, expenses: List<Expense>, isClinician: Boolean) {
    Card(Modifier.fillMaxWidth(), shape = CardShape) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (isClinician) "Despeses" else "Les teves despeses",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (data.byCategory.isEmpty()) {
                Text(if (isClinician) "Encara no s'ha registrat cap despesa." else "Encara no has registrat cap despesa.")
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
                .forEach { (categoryKey, amount) ->
                    // key(): l'estat desplegat segueix la categoria encara que canviï l'ordre
                    key(categoryKey) {
                        CategoryRow(categoryKey, amount, byCategory[categoryKey].orEmpty(), isClinician)
                    }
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
// Les afegides des de l'app porten una etiqueta amb qui les ha afegit (pacient o metge).
@Composable
private fun CategoryRow(key: String, amount: Double, items: List<Expense>, isClinician: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    val color = colorFor(key)
    val label = categoryLabels[key] ?: key

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    // TalkBack: "Toca dues vegades per mostrar les despeses de …"
                    onClickLabel = if (expanded) "Amaga les despeses de $label" else "Mostra les despeses de $label",
                ) { expanded = !expanded }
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
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (items.size == 1) "1 despesa" else "${items.size} despeses",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(formatEur(amount), fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            // Fletxa decorativa: TalkBack ja llegeix l'acció (onClickLabel), no el símbol
            Text(
                if (expanded) "▾" else "▸",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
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
                        if (isClinician) "Encara no s'hi ha afegit cap despesa." else "Encara no hi has afegit cap despesa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val visible = if (showAll) items else items.take(PREVIEW_COUNT)
                visible.forEach { e -> ExpenseItem(e, isClinician) }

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
private fun ExpenseItem(e: Expense, isClinician: Boolean) {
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
                // Qui l'ha afegida: "pacient" (o "app", format antic) o "metge". Les sintètiques no porten etiqueta.
                // El pacient, quan mira les seves pròpies despeses, hi veu "Afegida per tu".
                val addedBy: Pair<String, Color>? = when (e.source) {
                    "pacient", "app" -> (if (isClinician) "Afegida pel pacient" else "Afegida per tu") to AddedByPatient
                    "metge" -> "Afegida pel metge" to AddedByClinician
                    else -> null
                }
                if (addedBy != null) {
                    Spacer(Modifier.width(6.dp))
                    Surface(shape = RoundedCornerShape(50), color = addedBy.second.copy(alpha = 0.12f)) {
                        Text(
                            addedBy.first,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = addedBy.second,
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
private fun AddExpenseCard(patientId: String, viewer: String, onAdded: () -> Unit) {
    val isClinician = viewer == "clinician"
    // El formulari és de cada pacient: si canvia, es buida
    var category by remember(patientId) { mutableStateOf("fisioterapia") }
    var amountText by remember(patientId) { mutableStateOf("") }
    var description by remember(patientId) { mutableStateOf("") }
    var sending by remember(patientId) { mutableStateOf(false) }
    var message by remember(patientId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Per a cures informals s'introdueixen hores en lloc d'euros.
    val isHours = category == "cures_informals"

    Card(Modifier.fillMaxWidth(), shape = CardShape) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (isClinician) "Afegir despesa (com a equip clínic)" else "Afegir despesa",
                style = MaterialTheme.typography.titleMedium,
            )

            // Xips de categoria, 2 per fila perquè els textos llargs hi càpiguen.
            categoryLabels.entries.chunked(2).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { (key, label) ->
                        // Xips neutres: només el seleccionat porta el verd blavós.
                        FilterChip(
                            selected = category == key,
                            onClick = { category = key; message = null },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.Transparent,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedContainerColor = EmColors.TealContainer,
                                selectedLabelColor = EmColors.Teal,
                            ),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = amountText,
                // En tornar a escriure, el missatge anterior ("Despesa afegida…") ja no toca
                onValueChange = { amountText = it; message = null },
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
                onValueChange = { description = it; message = null },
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
                        addedBy = if (isClinician) "clinician" else "patient",
                    )
                    sending = true
                    message = null
                    scope.launch {
                        try {
                            val created = ApiClient.api.addExpense(patientId, expense)
                            message = "Despesa afegida (${formatEur(created.amountEur)})."
                            amountText = ""
                            description = ""
                            onAdded()   // recarrega el resum
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: HttpException) {
                            message = if (e.code() == 403) {
                                NO_CONSENT_MSG
                            } else {
                                "No s'ha pogut desar la despesa (error ${e.code()})."
                            }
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

// ---------------------------------------------------------------------------
// Mode simple: només l'essencial, una columna, frases curtes, sense gràfics ni animacions
// i botons grans (mínim 56 dp).
// ---------------------------------------------------------------------------

@Composable
private fun SimpleCostContent(
    modifier: Modifier,
    patientId: String,
    viewer: String,
    summary: HiddenCost?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onAdded: () -> Unit,
) {
    val isClinician = viewer == "clinician"
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            if (isClinician) "Despeses del pacient" else "Les meves despeses",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        when {
            loading && summary == null -> {
                Text("Carregant...", style = MaterialTheme.typography.titleMedium)
            }
            error != null && summary == null -> {
                Text(error, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                Button(
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("Tornar-ho a provar", style = MaterialTheme.typography.titleMedium) }
            }
            summary != null -> {
                // Recàrrega fallida: mantenim les dades d'abans i ho diem amb una línia curta.
                if (error != null) {
                    Text(
                        "No s'ha pogut actualitzar.",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) { Text("Tornar-ho a provar", style = MaterialTheme.typography.titleMedium) }
                }
                SimpleSummaryCard(summary, isClinician)
            }
        }

        SimpleAddExpenseCard(patientId = patientId, viewer = viewer, onAdded = onAdded)
    }
}

// Una sola targeta tranquil·la: quant has pagat i quants dies fa que esperes.
@Composable
private fun SimpleSummaryCard(data: HiddenCost, isClinician: Boolean) {
    val aid = data.aid
    EmAccentCard(accent = Orange) {
        if (aid != null) {
            Text(
                if (isClinician) "Ha pagat" else "Has pagat",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                formatEur(aid.outOfPocketDuringWaitEur),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = AmountColor,
            )
            val resolved = aid.status == "resolt"
            // Pacient en segona persona ("esperes"); equip clínic en tercera ("espera").
            Text(
                when {
                    isClinician && resolved -> "mentre esperava l'ajut."
                    isClinician -> "mentre espera l'ajut."
                    resolved -> "mentre esperaves l'ajut."
                    else -> "mentre esperes l'ajut."
                },
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(4.dp))
            val legal = "(el termini legal és de ${aid.legalMaxDays})"
            Text(
                when {
                    isClinician && resolved -> "Va esperar ${aid.waitingDays} dies $legal."
                    isClinician -> "Fa ${aid.waitingDays} dies que espera $legal."
                    resolved -> "Vas esperar ${aid.waitingDays} dies $legal."
                    else -> "Fa ${aid.waitingDays} dies que esperes $legal."
                },
                style = MaterialTheme.typography.titleMedium,
            )
        } else {
            Text(
                if (isClinician) "Ha pagat en total" else "Has pagat en total",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                formatEur(data.totalEur),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = AmountColor,
            )
        }
    }
}

// Formulari simple: categories en una llista vertical de files grans, import gran i botó gran.
@Composable
private fun SimpleAddExpenseCard(patientId: String, viewer: String, onAdded: () -> Unit) {
    val isClinician = viewer == "clinician"
    var category by remember(patientId) { mutableStateOf("fisioterapia") }
    var amountText by remember(patientId) { mutableStateOf("") }
    var sending by remember(patientId) { mutableStateOf(false) }
    var message by remember(patientId) { mutableStateOf<String?>(null) }
    var ok by remember(patientId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isHours = category == "cures_informals"

    Card(
        Modifier.fillMaxWidth(),
        shape = CardShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Afegir una despesa",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text("1. Tria el tipus:", style = MaterialTheme.typography.titleMedium)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categoryLabels.forEach { (key, label) ->
                    val selected = category == key
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(EmShapes.Inner)
                            .background(if (selected) EmColors.TealContainer else Color.Transparent)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) EmColors.Teal else MaterialTheme.colorScheme.outline,
                                shape = EmShapes.Inner,
                            )
                            .selectable(
                                selected = selected,
                                onClick = { category = key; message = null },
                                role = Role.RadioButton,
                            )
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = EmColors.Teal),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }

            Text(
                if (isHours) "2. Escriu quantes hores:" else "2. Escriu quant has pagat (€):",
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it; message = null },
                placeholder = { Text(if (isHours) "Hores" else "Euros", style = MaterialTheme.typography.headlineSmall) },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )

            Button(
                enabled = !sending,
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                onClick = {
                    val number = parseNumber(amountText)
                    if (number == null || number <= 0) {
                        ok = false
                        message = "Escriu un número més gran que 0."
                        return@Button
                    }
                    sending = true
                    message = null
                    scope.launch {
                        val result = submitExpense(
                            patientId = patientId,
                            category = category,
                            number = number,
                            description = "",
                            isClinician = isClinician,
                        )
                        ok = result.first
                        message = if (result.first) "Fet! S'ha afegit ${result.second}." else result.second
                        if (result.first) {
                            amountText = ""
                            onAdded()
                        }
                        sending = false
                    }
                },
            ) {
                Text(if (sending) "Desant..." else "Afegir", style = MaterialTheme.typography.titleLarge)
            }

            message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (ok) EmColors.Teal else MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/**
 * Desa una despesa al servidor. Retorna (true, import formatat) si ha anat bé,
 * o (false, missatge d'error) si no (403 = sense consentiment).
 */
private suspend fun submitExpense(
    patientId: String,
    category: String,
    number: Double,
    description: String,
    isClinician: Boolean,
): Pair<Boolean, String> {
    val isHours = category == "cures_informals"
    val expense = ExpenseIn(
        category = category,
        amountEur = if (isHours) null else number,
        hours = if (isHours) number else null,
        description = description.trim(),
        addedBy = if (isClinician) "clinician" else "patient",
    )
    return try {
        val created = ApiClient.api.addExpense(patientId, expense)
        true to formatEur(created.amountEur)
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        false to if (e.code() == 403) NO_CONSENT_MSG else "No s'ha pogut desar la despesa (error ${e.code()})."
    } catch (e: Exception) {
        false to "No s'ha pogut desar la despesa: ${e.message}"
    }
}
