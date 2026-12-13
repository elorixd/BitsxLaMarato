package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.ClinicalSummary
import cat.bitsxlamarato.emday.data.ClinicianPatient
import cat.bitsxlamarato.emday.data.TimelineDay
import cat.bitsxlamarato.emday.data.TimelineResponse
import cat.bitsxlamarato.emday.data.TrendAlert
import cat.bitsxlamarato.emday.ui.theme.EmAccentCard
import cat.bitsxlamarato.emday.ui.theme.EmCard
import cat.bitsxlamarato.emday.ui.theme.EmColors
import cat.bitsxlamarato.emday.ui.theme.EmPill
import cat.bitsxlamarato.emday.ui.theme.EmScreenHeader
import cat.bitsxlamarato.emday.ui.theme.EmShapes
import retrofit2.HttpException
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Pantalla "Dades": el pacient i el metge revisen les dades dia a dia.
// Separa sempre el que REGISTRA EL PACIENT (blau) del que ve de L'ENTORN (taronja).
// ---------------------------------------------------------------------------

// Colors per ORIGEN de la dada (els mateixos a gràfics, llegendes i targetes)
private val PatientBlue = EmColors.Patient
private val EnvOrange = EmColors.Environment
private val GridGray = Color(0xFFE8ECEF)
private val AxisText = EmColors.TextMuted
private val SelectedBg = Color(0x0F257DE0)
private val NeutralTile = EmColors.Background          // fons neutre de tessel·les i blocs interns
private val HairLine = Color(0xFFE1E6EA)               // vores fines

private const val ROLE_CLINICIAN = "clinician"

/**
 * Pestanya "Dades": les dades dia a dia d'un pacient i el resum per a la consulta.
 * La fan servir les dues apps: el pacient (viewer = "patient") i l'equip clínic (viewer = "clinician").
 * Transparència: tots dos veuen exactament el mateix.
 */
@Composable
fun DataScreen(
    modifier: Modifier = Modifier,
    patientId: String = ApiClient.patientId,
    viewer: String = "patient",
) {
    val isClinician = viewer == ROLE_CLINICIAN
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        EmScreenHeader(
            if (isClinician) "Dades del pacient" else "Les meves dades",
            if (isClinician) "Pacient $patientId · el que registra i el seu entorn"
            else "El que registres cada dia i el teu entorn",
        )
        TransparencyNote(
            if (isClinician) {
                "El pacient veu exactament aquestes mateixes dades a la seva app."
            } else {
                "Aquí veus exactament el mateix que el teu equip clínic: ni més ni menys. " +
                    "Només ho veuen si ho has autoritzat a Privacitat."
            },
        )
        PatientDataView(patientId = patientId, viewer = viewer)
        ClinicalSummarySection(patientId = patientId, viewer = viewer)
    }
}

/**
 * App de l'EQUIP CLÍNIC (variant "metge"): llista de pacients que han autoritzat compartir dades.
 * En triar-ne un, l'app mostra les mateixes pestanyes que el pacient (excepte Registre).
 */
@Composable
fun ClinicianPatientPicker(modifier: Modifier = Modifier, onOpen: (String) -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EmScreenHeader(
            "Els meus pacients",
            "Tria un pacient per veure exactament el mateix que veu la persona a la seva app: " +
                "la predicció de demà, les seves dades, el cost ocult i la privacitat.",
        )
        ClinicianPatientList(onOpen = onOpen)
    }
}

/** Nota discreta (blanca, vora fina) amb una icona petita. */
@Composable
private fun TransparencyNote(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = EmShapes.Card,
        color = EmColors.Surface,
        border = BorderStroke(1.dp, HairLine),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(
                Icons.Filled.Info,
                contentDescription = null,
                tint = EmColors.TextMuted,
                modifier = Modifier.padding(top = 2.dp).size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = AxisText)
        }
    }
}

/** Missatge d'error dins una targeta, amb botó per tornar-ho a provar. */
@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    EmCard {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = EmColors.RiskHigh, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(message, color = EmColors.RiskHigh, style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = onRetry, shape = EmShapes.Pill) { Text("Tornar-ho a provar") }
    }
}

@Composable
private fun LoadingBox(padding: Int = 32) {
    Box(Modifier.fillMaxWidth().padding(padding.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** Avís destacat en vermell suau (possible brot). */
@Composable
private fun AlertBanner(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = EmShapes.Inner,
        color = EmColors.RiskHigh.copy(alpha = 0.05f),
        border = BorderStroke(1.dp, EmColors.RiskHigh.copy(alpha = 0.25f)),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = EmColors.RiskHigh, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                text,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Vista de dades d'un pacient (la mateixa per al pacient i per al metge)
// ---------------------------------------------------------------------------

@Composable
private fun PatientDataView(patientId: String, viewer: String) {
    var days by rememberSaveable { mutableIntStateOf(30) }
    // Claus amb patientId i viewer: en canviar de pacient (app del metge) l'estat es reinicia
    var data by remember(patientId, viewer) { mutableStateOf<TimelineResponse?>(null) }
    var error by remember(patientId, viewer) { mutableStateOf<String?>(null) }
    var loading by remember(patientId, viewer) { mutableStateOf(true) }
    var reloadKey by remember(patientId, viewer) { mutableIntStateOf(0) }
    var selected by remember(patientId, viewer) { mutableStateOf<Int?>(null) }

    LaunchedEffect(patientId, viewer, days, reloadKey) {
        loading = true
        error = null
        try {
            val t = ApiClient.api.timeline(patientId, days, viewer)
            data = t
            // Per defecte, l'últim dia amb registre
            selected = t.days.indexOfLast { it.pacient != null }.takeIf { it >= 0 }
        } catch (e: CancellationException) {
            throw e   // canvi de període/pacient o pantalla tancada: no és un error
        } catch (e: HttpException) {
            error = if (e.code() == 403) {
                "Aquesta persona no ha donat consentiment per compartir les dades amb l'equip clínic."
            } else {
                "Error del servidor (${e.code()})."
            }
        } catch (e: Exception) {
            error = "No s'ha pogut connectar amb el servidor. " +
                "Comprova que el backend està engegat a 10.0.2.2:8000.\n(${e.message})"
        }
        loading = false
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(14, 30, 60).forEach { n ->
            FilterChip(
                selected = days == n,
                onClick = { days = n },
                label = { Text("$n dies") },
                shape = EmShapes.Pill,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = EmColors.Teal,
                    selectedLabelColor = Color.White,
                ),
            )
        }
        if (loading && data != null) {
            Spacer(Modifier.width(4.dp))
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }

    val t = data
    when {
        loading && t == null -> LoadingBox()
        error != null -> ErrorCard(error ?: "") { reloadKey++ }
        t != null -> {
            SummaryCard(t)

            EmCard {
                OriginLegend()
                HorizontalDivider(color = GridGray)

                ChartTitle("Fatiga", "registrada pel pacient", PatientBlue)
                FatigueChart(t.days, t.highFatigueThreshold, selected) { selected = it }

                Spacer(Modifier.height(4.dp))
                ChartTitle("Temperatura màxima", "entorn · no ve del pacient", EnvOrange)
                if (t.environmentShared) {
                    TemperatureChart(t.days, selected) { selected = it }
                } else {
                    Surface(shape = EmShapes.Inner, color = NeutralTile, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "La persona no ha donat consentiment d'ubicació: no es mostren dades de l'entorn.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
                DateAxis(t.from, t.to)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = AxisText, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Toca un dia per veure'n el detall.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AxisText,
                    )
                }
            }
            selected?.let { i -> t.days.getOrNull(i)?.let { DayDetailCard(it, t.highFatigueThreshold) } }
        }
    }
}

/**
 * Una xifra amb la seva etiqueta (tessel·la KPI). Fons neutre i xifra fosca;
 * [color] només es fa servir per a un punt petit que indica l'origen (pacient / entorn).
 */
@Composable
private fun KpiTile(value: String, label: String, color: Color, modifier: Modifier = Modifier, unit: String? = null) {
    Surface(modifier = modifier.fillMaxHeight(), shape = EmShapes.Inner, color = NeutralTile) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (unit != null) {
                    Text(
                        " $unit",
                        style = MaterialTheme.typography.labelSmall,
                        color = AxisText,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (color == PatientBlue || color == EnvOrange) {
                    Box(Modifier.size(6.dp).background(color, CircleShape))
                    Spacer(Modifier.width(5.dp))
                }
                Text(label, style = MaterialTheme.typography.labelSmall, color = AxisText)
            }
        }
    }
}

private data class Kpi(val value: String, val label: String, val color: Color, val unit: String? = null)

/** Graella de KPI en files de [perRow]. */
@Composable
private fun KpiGrid(items: List<Kpi>, perRow: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(perRow).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { k -> KpiTile(k.value, k.label, k.color, Modifier.weight(1f), k.unit) }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SummaryCard(t: TimelineResponse) {
    val s = t.summary
    EmCard(title = "Resum dels últims ${s.nDays} dies") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Dies registrats: ${s.nLogs} de ${s.nDays}",
                style = MaterialTheme.typography.bodyMedium,
                color = AxisText,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${s.adherencePct.roundToInt()} % d'adherència",
                style = MaterialTheme.typography.labelMedium,
                color = AxisText,
            )
        }
        val kpis = buildList {
            add(Kpi("${s.nLogs}", "dies registrats", EmColors.Teal, "/ ${s.nDays}"))
            s.meanFatigue?.let { add(Kpi(fmt1(it), "fatiga mitjana", PatientBlue, "/ 10")) }
            s.highFatigueDays?.let { add(Kpi("$it", "dies de fatiga alta (≥ ${t.highFatigueThreshold})", PatientBlue)) }
            s.meanSleepHours?.let { add(Kpi(fmt1(it), "son mitjà", PatientBlue, "h")) }
            s.meanStress?.let { add(Kpi(fmt1(it), "estrès mitjà", PatientBlue, "/ 10")) }
            if (t.environmentShared) s.hotDays?.let { add(Kpi("$it", "dies de calor (≥ 28 °C)", EnvOrange)) }
        }
        KpiGrid(kpis)
        val brotDays = s.possibleBrotDays ?: 0
        if (brotDays > 0) {
            AlertBanner("${nDays(brotDays)} amb un símptoma nou de més de 24 h (possible brot).")
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, color = valueColor)
    }
}

/** Explica d'on ve cada dada (requisit: separar pacient i entorn). */
@Composable
private fun OriginLegend() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("D'on ve cada dada", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        LegendItem(PatientBlue, "Pacient", "ho registra la persona a l'app (fatiga, son, estrès, activitat, símptomes)")
        LegendItem(EnvOrange, "Entorn", "meteo d'Open-Meteo on viu la persona (no ve del pacient)")
    }
}

@Composable
private fun LegendItem(color: Color, title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 5.dp).size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = AxisText)
    }
}

@Composable
private fun ChartTitle(title: String, origin: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (origin.isNotEmpty()) {
            Text("  · $origin", style = MaterialTheme.typography.bodySmall, color = AxisText)
        }
    }
}

// ---------------------------------------------------------------------------
// Gràfics (Canvas). Dos gràfics apilats amb el mateix eix X en lloc d'un sol
// gràfic amb dos eixos Y. Tocar un dia el selecciona als dos gràfics.
// ---------------------------------------------------------------------------

private val Gutter = 30.dp   // espai a l'esquerra per a les etiquetes de l'eix Y

/** Índex del dia tocat, a partir de la coordenada X. */
private fun indexAt(x: Float, width: Float, gutterPx: Float, n: Int): Int {
    val slot = (width - gutterPx) / n
    return ((x - gutterPx) / slot).toInt().coerceIn(0, n - 1)
}

private val GridDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))

@Composable
private fun FatigueChart(days: List<TimelineDay>, threshold: Int, selected: Int?, onSelect: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = AxisText, fontSize = 10.sp)
    val thresholdStyle = TextStyle(color = EmColors.RiskHigh.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = FontWeight.Medium)
    val n = days.size
    if (n == 0) return

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(160.dp)
            .pointerInput(n) {
                detectTapGestures { o -> onSelect(indexAt(o.x, size.width.toFloat(), Gutter.toPx(), n)) }
            },
    ) {
        val gutter = Gutter.toPx()
        val top = 14.dp.toPx()
        val bottom = size.height - 2.dp.toPx()
        val plotH = bottom - top
        val slot = (size.width - gutter) / n
        val barW = (slot * 0.55f).coerceAtMost(9.dp.toPx())
        fun y(v: Float) = bottom - v / 10f * plotH

        // Graella recessiva + etiquetes de l'eix
        listOf(0, 5, 10).forEach { v ->
            drawLine(
                GridGray, Offset(gutter, y(v.toFloat())), Offset(size.width, y(v.toFloat())), 1.dp.toPx(),
                pathEffect = if (v == 0) null else GridDash,
            )
            val layout = measurer.measure("$v", labelStyle)
            drawText(layout, topLeft = Offset(gutter - layout.size.width - 6.dp.toPx(), y(v.toFloat()) - layout.size.height / 2))
        }

        // Dia seleccionat
        selected?.let { i ->
            drawRoundRect(
                SelectedBg, topLeft = Offset(gutter + i * slot, 0f), size = Size(slot, size.height),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
        }

        // Barres (els dies sense registre queden buits: no s'inventa cap dada).
        // Fatiga alta en blau intens; la resta, més suau.
        val r = (barW / 2).coerceAtMost(3.dp.toPx())
        days.forEachIndexed { i, d ->
            val f = d.pacient?.fatigue ?: return@forEachIndexed
            val x = gutter + i * slot + (slot - barW) / 2
            val h = (f / 10f * plotH).coerceAtLeast(2.dp.toPx())
            val strong = f >= threshold || i == selected
            val c = if (strong) PatientBlue.copy(alpha = 0.85f) else PatientBlue.copy(alpha = 0.35f)
            drawRoundRect(c, Offset(x, bottom - h), Size(barW, h), CornerRadius(r, r))
            if (h > r) drawRect(c, Offset(x, bottom - r), Size(barW, r)) // base recta
        }

        // Llindar de fatiga alta (discontinu)
        val yt = y(threshold.toFloat())
        drawLine(
            EmColors.RiskHigh.copy(alpha = 0.55f), Offset(gutter, yt), Offset(size.width, yt), 1.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f)),
        )
        val label = measurer.measure("fatiga alta ≥ $threshold", thresholdStyle)
        val pad = 4.dp.toPx()
        val lx = size.width - label.size.width - pad * 2
        val ly = yt - label.size.height - pad * 2 - 2.dp.toPx()
        drawRoundRect(
            Color.White, Offset(lx, ly), Size(label.size.width + pad * 2, label.size.height + pad),
            CornerRadius(8.dp.toPx(), 8.dp.toPx()),
        )
        drawText(label, topLeft = Offset(lx + pad, ly + pad / 2))
    }
}

@Composable
private fun TemperatureChart(days: List<TimelineDay>, selected: Int?, onSelect: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = AxisText, fontSize = 10.sp)
    val n = days.size
    val temps = days.mapNotNull { it.entorn?.tmax }
    if (n == 0 || temps.isEmpty()) {
        Text("Sense dades de meteo per a aquest període.", style = MaterialTheme.typography.bodySmall, color = AxisText)
        return
    }
    val lo = (temps.min() - 2).roundToInt().toFloat()
    val hi = (temps.max() + 2).roundToInt().toFloat()

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(120.dp)
            .pointerInput(n) {
                detectTapGestures { o -> onSelect(indexAt(o.x, size.width.toFloat(), Gutter.toPx(), n)) }
            },
    ) {
        val gutter = Gutter.toPx()
        val top = 8.dp.toPx()
        val bottom = size.height - 4.dp.toPx()
        val slot = (size.width - gutter) / n
        fun y(v: Float) = bottom - (v - lo) / (hi - lo).coerceAtLeast(1f) * (bottom - top)
        fun x(i: Int) = gutter + i * slot + slot / 2

        listOf(lo, hi).forEach { v ->
            drawLine(GridGray, Offset(gutter, y(v)), Offset(size.width, y(v)), 1.dp.toPx(), pathEffect = GridDash)
            val layout = measurer.measure("${v.roundToInt()}°", labelStyle)
            drawText(layout, topLeft = Offset(gutter - layout.size.width - 6.dp.toPx(), y(v) - layout.size.height / 2))
        }
        selected?.let { i ->
            drawRoundRect(
                SelectedBg, topLeft = Offset(gutter + i * slot, 0f), size = Size(slot, size.height),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
        }

        // Línia contínua amb àrea suau a sota; es talla on falten dades
        val path = Path()
        val area = Path()
        var penDown = false
        var segStartX = 0f
        var lastX = 0f
        fun closeArea() {
            if (penDown) {
                area.lineTo(lastX, bottom)
                area.lineTo(segStartX, bottom)
                area.close()
            }
        }
        days.forEachIndexed { i, d ->
            val t = d.entorn?.tmax
            if (t == null) {
                closeArea()
                penDown = false
            } else {
                val p = Offset(x(i), y(t.toFloat()))
                if (penDown) {
                    path.lineTo(p.x, p.y)
                    area.lineTo(p.x, p.y)
                } else {
                    path.moveTo(p.x, p.y)
                    area.moveTo(p.x, p.y)
                    segStartX = p.x
                }
                lastX = p.x
                penDown = true
            }
        }
        closeArea()
        drawPath(
            area,
            Brush.verticalGradient(listOf(EnvOrange.copy(alpha = 0.10f), EnvOrange.copy(alpha = 0.0f)), startY = top, endY = bottom),
        )
        drawPath(
            path, EnvOrange,
            style = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Marcador del dia seleccionat (amb anella blanca)
        selected?.let { i ->
            days.getOrNull(i)?.entorn?.tmax?.let { t ->
                val c = Offset(x(i), y(t.toFloat()))
                drawCircle(Color.White, 5.5.dp.toPx(), c)
                drawCircle(EnvOrange, 3.5.dp.toPx(), c)
            }
        }
    }
}

@Composable
private fun DateAxis(from: String, to: String) {
    Row(Modifier.fillMaxWidth().padding(start = Gutter)) {
        Text(shortDate(from), style = MaterialTheme.typography.labelSmall, color = AxisText)
        Spacer(Modifier.weight(1f))
        Text(shortDate(to), style = MaterialTheme.typography.labelSmall, color = AxisText)
    }
}

// ---------------------------------------------------------------------------
// Detall d'un dia: pacient i entorn per separat
// ---------------------------------------------------------------------------

/** Parella etiqueta (petita) + valor (destacat), per a les columnes del detall. */
@Composable
private fun DetailItem(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = AxisText)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = valueColor)
    }
}

@Composable
private fun DetailColumn(
    title: String,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = modifier.fillMaxHeight(), shape = EmShapes.Inner, color = NeutralTile) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(color, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = AxisText)
            content()
        }
    }
}

@Composable
private fun DayDetailCard(d: TimelineDay, threshold: Int) {
    EmCard {
        val p = d.pacient
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                longDate(d.date),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (p != null && p.fatigue >= threshold) EmPill("Fatiga alta", EmColors.RiskHigh)
        }

        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DetailColumn("Pacient", "registrat pel pacient", PatientBlue, Modifier.weight(1f)) {
                if (p == null) {
                    Text("Aquest dia no hi ha registre.", style = MaterialTheme.typography.bodySmall)
                } else {
                    DetailItem(
                        "Fatiga",
                        "${p.fatigue} / 10" + if (p.fatigue >= threshold) "  (alta)" else "",
                        if (p.fatigue >= threshold) EmColors.RiskHigh else Color.Unspecified,
                    )
                    DetailItem("Son", "${fmt1(p.sleepHours)} h")
                    DetailItem("Estrès", "${p.stress} / 10")
                    DetailItem("Activitat", "${p.activity} / 10")
                    DetailItem("Símptomes", if (p.symptoms.isEmpty()) "cap" else p.symptoms.joinToString { symptomLabel(it) })
                }
            }
            DetailColumn("Entorn", "no ve del pacient", EnvOrange, Modifier.weight(1f)) {
                val e = d.entorn
                if (e == null) {
                    Text("Sense dades de l'entorn.", style = MaterialTheme.typography.bodySmall)
                } else {
                    DetailItem("Temperatura", "${fmt1(e.tmin)} – ${fmt1(e.tmax)} °C")
                    DetailItem("Humitat", "${e.humidity.roundToInt()} %")
                    DetailItem("Pressió", "${e.pressure.roundToInt()} hPa")
                    DetailItem("Hores de llum", "${fmt1(e.daylightH)} h")
                    Text(
                        if (e.source == "open-meteo") "Font: Open-Meteo (dades reals)" else "Font: clima sintètic (sense internet)",
                        style = MaterialTheme.typography.labelSmall,
                        color = AxisText,
                    )
                }
            }
        }

        if (p != null && p.newSymptomOver24h) {
            AlertBanner("Símptoma nou de més de 24 h: possible brot. Cal valoració de l'equip clínic.")
        }

        if (d.externalPredictions.isNotEmpty()) {
            HorizontalDivider(color = GridGray)
            Text("Predicció rebuda per a aquest dia", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            d.externalPredictions.forEach {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(it.model, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(
                        "${(it.probability * 100).roundToInt()} % de risc de fatiga alta",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Mode metge: llista de pacients que han consentit compartir les dades
// ---------------------------------------------------------------------------

@Composable
private fun ClinicianPatientList(onOpen: (String) -> Unit) {
    var patients by remember { mutableStateOf<List<ClinicianPatient>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey) {
        error = null
        try {
            patients = ApiClient.api.clinicianPatients()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "No s'ha pogut carregar la llista de pacients.\n(${e.message})"
        }
    }

    TransparencyNote(
        "Només hi surten les persones que han donat consentiment per compartir dades amb l'equip clínic. " +
            "Primer, les que tenen un possible brot recent i després les que tenen una evolució per comentar.",
    )

    // Mateix ordre que el backend (possible brot, evolució "consultar", "observar"); sortedWith és estable
    val list = patients?.sortedWith(compareBy({ !it.possibleBrot30d }, { trendRank(it.trendLevel) }))
    when {
        error != null -> ErrorCard(error ?: "") { reloadKey++ }
        list == null -> LoadingBox()
        list.isEmpty() -> EmCard { Text("Cap pacient ha compartit dades amb l'equip clínic.") }
        else -> list.forEach { p -> ClinicianPatientRow(p, onClick = { onOpen(p.patientId) }) }
    }
}

private fun trendRank(level: String?): Int = when (level) {
    "consultar" -> 0
    "observar" -> 1
    else -> 2
}

/** "P035" -> "35"; per a l'avatar circular. */
private fun avatarText(id: String): String {
    val digits = id.filter { it.isDigit() }.trimStart('0')
    return if (digits.isNotEmpty()) digits.take(3) else id.take(2).uppercase()
}

@Composable
private fun ClinicianPatientRow(p: ClinicianPatient, onClick: () -> Unit) {
    val accent = if (p.possibleBrot30d) EmColors.RiskHigh else EmColors.TextMuted
    Card(
        modifier = Modifier.fillMaxWidth().clip(EmShapes.Card).clickable(onClick = onClick),
        shape = EmShapes.Card,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, HairLine),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).background(if (p.possibleBrot30d) accent.copy(alpha = 0.10f) else NeutralTile, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(avatarText(p.patientId), fontWeight = FontWeight.Bold, color = accent, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.patientId, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    val info = listOfNotNull(p.sex, p.age?.let { "$it anys" }, p.edss?.let { "EDSS ${fmt1(it)}" })
                    Text(info.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = AxisText)
                }
                if (p.possibleBrot30d) {
                    EmPill("Possible brot en els últims 30 dies", EmColors.RiskHigh)
                }
                when (p.trendLevel) {
                    "consultar" -> EmPill("Evolució: consultar", TrendAccent)
                    "observar" -> EmPill("Evolució: observar", EmColors.TextMuted)
                }
                Text(
                    "30 dies: ${p.logsLast30d} " + (if (p.logsLast30d == 1) "registre" else "registres") +
                        " · fatiga mitjana ${p.meanFatigue30d?.let { fmt1(it) } ?: "–"}" +
                        " · ${nDays(p.highFatigueDays30d)} de fatiga alta" +
                        (p.lastLog?.let { " · últim registre: ${longDate(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = AxisText,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Obrir",
                tint = AxisText,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Resum per a la consulta: el MATEIX per al pacient i per al metge (transparència)
// ---------------------------------------------------------------------------

private const val SUMMARY_DAYS = 90

@Composable
private fun ClinicalSummarySection(patientId: String, viewer: String) {
    val isClinician = viewer == ROLE_CLINICIAN
    var summary by remember(patientId, viewer) { mutableStateOf<ClinicalSummary?>(null) }
    var error by remember(patientId, viewer) { mutableStateOf<String?>(null) }
    var reloadKey by remember(patientId, viewer) { mutableIntStateOf(0) }

    LaunchedEffect(patientId, viewer, reloadKey) {
        error = null
        try {
            summary = ApiClient.api.clinicalSummary(patientId, SUMMARY_DAYS, viewer)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            error = if (e.code() == 403) {
                "Sense consentiment per compartir les dades amb l'equip clínic."
            } else {
                "Error del servidor (${e.code()})."
            }
        } catch (e: Exception) {
            error = "No s'ha pogut carregar el resum.\n(${e.message})"
        }
    }

    Spacer(Modifier.height(4.dp))
    Column {
        Text("Resum per a la consulta", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            "Últims $SUMMARY_DAYS dies · el mateix per al pacient i per a l'equip clínic",
            style = MaterialTheme.typography.bodySmall,
            color = AxisText,
            modifier = Modifier.padding(top = 2.dp),
        )
    }

    val s = summary
    when {
        error != null -> ErrorCard(error ?: "") { reloadKey++ }
        s == null -> LoadingBox(24)
        else -> {
            SummaryOverviewCard(s)
            s.trend?.let { TrendCard(it, isClinician) }
            WeeklyCard(s)
            SymptomsCard(s)
            TriggersCard(s, isClinician)
            PerceivedCard(s, isClinician)
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    EmCard(title = title, content = content)
}

@Composable
private fun SummaryOverviewCard(s: ClinicalSummary) {
    SectionCard("Visió general") {
        KpiGrid(
            listOf(
                Kpi("${s.nLogs}", "dies registrats de ${s.periodDays}", EmColors.Teal),
                Kpi("${s.adherencePct.roundToInt()} %", "adherència", EmColors.Teal),
                Kpi("${s.highFatigueDays}", "dies amb fatiga alta", PatientBlue),
            ),
        )
        val a = s.accuracy
        if (a != null && (a.nDays ?: 0) > 0) {
            Surface(shape = EmShapes.Inner, color = NeutralTile, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Encert de l'app (últims 30 dies)", style = MaterialTheme.typography.labelMedium, color = AxisText)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${a.hits ?: 0} de ${a.nDays} dies",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        val rate = a.hitRate?.let { if (it <= 1.0) it * 100 else it }
                            ?: ((a.hits ?: 0) * 100.0 / (a.nDays ?: 1))
                        Text(
                            "${rate.roundToInt()} % d'encert",
                            style = MaterialTheme.typography.labelMedium,
                            color = AxisText,
                        )
                    }
                    if ((a.badDays ?: 0) > 0) {
                        val ant = a.badDaysAnticipated ?: 0
                        val bad = a.badDays ?: 1
                        SummaryRow("Dies dolents avisats amb antelació", "$ant de $bad")
                        ProgressBar(ant.toFloat() / bad, EmColors.Teal)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Canvi de tendència: "et trobes pitjor del que esperaríem?" (GET /trend, dins del resum)
// No és un diagnòstic: to tranquil, sense vermells forts. El mateix per al pacient i el metge.
// ---------------------------------------------------------------------------

/** Taronja apagat (terracota): visible però no alarmant. */
private val TrendAccent = Color(0xFFB0643C)

private fun trendWeeks(t: TrendAlert): Int = ((t.windowDays + 3) / 7).coerceAtLeast(1)

/** El missatge del servidor parla al pacient ("t'has trobat pitjor…"): a l'equip clínic, un de neutre. */
private fun trendMessage(t: TrendAlert, isClinician: Boolean): String {
    if (!isClinician) return t.message
    return when (t.level) {
        "consultar" -> "Les últimes ${trendWeeks(t)} setmanes el pacient s'ha trobat pitjor del que s'esperaria " +
            "pel temps, el son i l'activitat (${nDays(t.daysWorse, "dolent", "dolents")} quan se n'esperaven " +
            "${t.expectedBadDays.roundToInt()}). No vol dir res greu, però val la pena comentar-ho a la propera visita."
        "observar" -> "Aquests dies el pacient està una mica pitjor del que s'esperaria. Cal continuar observant."
        else -> if (t.series.isEmpty()) {
            "Encara no hi ha prou dies registrats per comparar l'evolució del pacient."
        } else {
            "L'evolució del pacient és l'esperada."
        }
    }
}

/** "1 dia dolent" / "9 dies dolents". */
private fun nDays(n: Int, singular: String = "", plural: String = ""): String =
    if (n == 1) "1 dia" + (if (singular.isNotEmpty()) " $singular" else "")
    else "$n dies" + (if (plural.isNotEmpty()) " $plural" else "")

@Composable
private fun TrendCard(t: TrendAlert, isClinician: Boolean) {
    val weeks = trendWeeks(t)
    val title = "Evolució de les últimes $weeks setmanes"
    val message = trendMessage(t, isClinician)
    when (t.level) {
        "consultar" -> EmAccentCard(accent = TrendAccent) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.DateRange, contentDescription = null, tint = TrendAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                EmPill("Per comentar", TrendAccent)
            }
            Text(message, style = MaterialTheme.typography.bodyMedium)
            TrendNumbers(t, TrendAccent)
            if (t.series.size >= 2) TrendSparkline(t, TrendAccent)
            Text(
                "Compara els dies dolents (fatiga ≥ 7) amb els que esperaria el model personal pel temps, " +
                    "el son, l'estrès i l'activitat. No és un diagnòstic.",
                style = MaterialTheme.typography.bodySmall,
                color = AxisText,
            )
        }
        "observar" -> EmCard(title = title) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = EmColors.TextMuted,
                    modifier = Modifier.padding(top = 2.dp).size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium, color = AxisText)
            }
            TrendNumbers(t, EmColors.TextMuted)
            if (t.series.size >= 2) TrendSparkline(t, EmColors.TextMuted)
        }
        else -> Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = EmShapes.Card,
            color = EmColors.Surface,
            border = BorderStroke(1.dp, HairLine),
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = EmColors.TextMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.labelMedium, color = AxisText)
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** "9 dies dolents · n'esperàvem 3" (+ des de quan, si n'hi ha). */
@Composable
private fun TrendNumbers(t: TrendAlert, color: Color) {
    val expected = t.expectedBadDays.roundToInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(
            "${nDays(t.daysWorse, "dolent", "dolents")} · n'esperàvem $expected" +
                (t.since?.let { " · des del ${shortDate(it)}" } ?: ""),
            style = MaterialTheme.typography.labelMedium,
            color = AxisText,
        )
    }
}

/** Mini gràfic tranquil: dies dolents acumulats observats (línia) vs esperats (discontínua). */
@Composable
private fun TrendSparkline(t: TrendAlert, color: Color) {
    val observed = t.series.runningFold(0.0) { acc, p -> acc + p.observedHigh }.drop(1)
    val expected = t.series.runningFold(0.0) { acc, p -> acc + p.expected }.drop(1)
    val maxY = maxOf(observed.maxOrNull() ?: 0.0, expected.maxOrNull() ?: 0.0, 1.0)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(48.dp)) {
            val n = t.series.size
            fun x(i: Int) = if (n <= 1) 0f else size.width * i / (n - 1)
            fun y(v: Double) = (size.height - 2f) - (size.height - 4f) * (v / maxY).toFloat()
            drawLine(GridGray, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 1.dp.toPx())
            fun line(values: List<Double>) = Path().apply {
                values.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) }
            }
            drawPath(
                line(expected),
                color = AxisText.copy(alpha = 0.7f),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                ),
            )
            drawPath(
                line(observed),
                color = color.copy(alpha = 0.85f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(12.dp).height(2.dp).background(color.copy(alpha = 0.85f)))
            Spacer(Modifier.width(6.dp))
            Text("dies dolents (acumulats)", style = MaterialTheme.typography.labelSmall, color = AxisText)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(12.dp).height(2.dp).background(AxisText.copy(alpha = 0.5f)))
            Spacer(Modifier.width(6.dp))
            Text("els que esperàvem", style = MaterialTheme.typography.labelSmall, color = AxisText)
        }
        Row(Modifier.fillMaxWidth()) {
            Text(shortDate(t.series.first().date), style = MaterialTheme.typography.labelSmall, color = AxisText, modifier = Modifier.weight(1f))
            Text(shortDate(t.series.last().date), style = MaterialTheme.typography.labelSmall, color = AxisText)
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(EmShapes.Pill)
            .background(HairLine),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(EmShapes.Pill)
                .background(color.copy(alpha = 0.75f)),
        )
    }
}

/** Evolució setmanal (mitjanes), les últimes 8 setmanes. */
@Composable
private fun WeeklyCard(s: ClinicalSummary) {
    if (s.weekly.isEmpty()) return
    SectionCard("Evolució setmanal (mitjanes)") {
        Column(Modifier.fillMaxWidth().clip(EmShapes.Inner)) {
            Row(
                Modifier.fillMaxWidth().background(NeutralTile).padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                listOf("Setmana", "Fatiga", "Son", "Estrès", "Activ.").forEachIndexed { i, h ->
                    Text(
                        h,
                        modifier = Modifier.weight(if (i == 0) 1.6f else 1f),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = AxisText,
                        textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                    )
                }
            }
            s.weekly.takeLast(8).forEachIndexed { idx, w ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (idx % 2 == 1) NeutralTile.copy(alpha = 0.5f) else Color.Transparent)
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                ) {
                    Text(shortDate(w.week.take(10)), modifier = Modifier.weight(1.6f), style = MaterialTheme.typography.bodySmall)
                    listOf(w.fatigue, w.sleepHours, w.stress, w.activity).forEachIndexed { j, v ->
                        Text(
                            v?.let { fmt1(it) } ?: "–",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (j == 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (j == 0) PatientBlue else Color.Unspecified,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }
        Text("Fatiga, estrès i activitat de 0 a 10 · son en hores", style = MaterialTheme.typography.bodySmall, color = AxisText)
    }
}

@Composable
private fun SymptomsCard(s: ClinicalSummary) {
    SectionCard("Símptomes registrats") {
        if (s.symptomCounts.isEmpty()) {
            Text("Cap símptoma registrat en aquest període.", style = MaterialTheme.typography.bodyMedium, color = AxisText)
        }
        val max = (s.symptomCounts.values.maxOrNull() ?: 1).coerceAtLeast(1)
        s.symptomCounts.entries.sortedByDescending { it.value }.forEach { (k, n) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SummaryRow(symptomLabel(k).replaceFirstChar { it.uppercase() }, if (n == 1) "1 dia" else "$n dies")
                ProgressBar(n.toFloat() / max, PatientBlue)
            }
        }
    }
}

@Composable
private fun TriggersCard(s: ClinicalSummary, isClinician: Boolean) {
    val relevant = s.triggers.filter { t -> t.riskChangePts?.let { it > 1.0 } ?: (t.oddsMultiplier > 1.05) }
    SectionCard("Desencadenants (segons les dades)") {
        if (relevant.isEmpty()) {
            Text("Encara no hi ha cap desencadenant clar.", style = MaterialTheme.typography.bodyMedium, color = AxisText)
        }
        relevant.forEach { t ->
            // El text del servidor parla al pacient ("el teu risc passa…")
            val text = t.text?.let { if (isClinician) it.replaceFirst("el teu risc", "el seu risc", ignoreCase = true) else it }
            Surface(shape = EmShapes.Inner, color = NeutralTile, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(EmColors.TextMuted, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text(text ?: t.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** El que la persona creu que l'afecta, comparat amb el que diuen les dades. */
@Composable
private fun PerceivedCard(s: ClinicalSummary, isClinician: Boolean) {
    val p = s.perceivedVsModel ?: return
    if (p.items.isEmpty() && p.insights.isEmpty()) return
    SectionCard("El que nota el pacient vs el que diuen les dades") {
        if (isClinician && p.insights.isNotEmpty()) {
            // Les frases del servidor parlen al pacient ("Les teves dades diuen…")
            Text("Missatges que veu el pacient", style = MaterialTheme.typography.labelMedium, color = AxisText)
        }
        p.insights.forEach {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = EmColors.TextMuted, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (p.items.isNotEmpty() && p.insights.isNotEmpty()) HorizontalDivider(color = GridGray)
        p.items.forEach { i ->
            val pct = i.perceivedPct?.let { "marcat el ${it.roundToInt()} % dels dies dolents" } ?: "sense marques"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(i.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(pct, style = MaterialTheme.typography.bodySmall, color = AxisText)
                }
                Spacer(Modifier.width(8.dp))
                EmPill(agreementLabel(i.agreement), agreementColor(i.agreement))
            }
        }
    }
}

private fun agreementLabel(a: String?): String = when (a) {
    "coincideix" -> "coincideix"
    "infravalorat" -> "afecta més del que es nota"
    "sobrevalorat" -> "afecta menys del que es nota"
    "poc_rellevant" -> "poc rellevant"
    else -> "–"
}

private fun agreementColor(a: String?): Color = when (a) {
    "coincideix" -> EmColors.RiskLow
    "infravalorat" -> EmColors.RiskHigh
    "sobrevalorat" -> EmColors.Orange
    else -> EmColors.TextMuted
}

// ---------------------------------------------------------------------------
// Format
// ---------------------------------------------------------------------------

private val CA = Locale.forLanguageTag("ca-ES")
private val MONTHS = listOf("gen", "febr", "març", "abr", "maig", "juny", "jul", "ag", "set", "oct", "nov", "des")

private fun fmt1(x: Double): String = String.format(CA, "%.1f", x)

/** "2026-12-11" -> "11 des" */
private fun shortDate(iso: String): String {
    val parts = iso.split("-")
    if (parts.size != 3) return iso
    val m = parts[1].toIntOrNull()?.let { MONTHS.getOrNull(it - 1) } ?: parts[1]
    return "${parts[2].trimStart('0')} $m"
}

/** "2026-12-11" -> "11 des 2026" */
private fun longDate(iso: String): String = "${shortDate(iso)} ${iso.take(4)}"

private fun symptomLabel(key: String): String = when (key) {
    "visio_borrosa" -> "visió borrosa"
    "formigueig" -> "formigueig"
    "debilitat" -> "debilitat"
    "equilibri" -> "equilibri"
    "dolor" -> "dolor"
    "simptoma_nou" -> "símptoma nou"
    else -> key
}
