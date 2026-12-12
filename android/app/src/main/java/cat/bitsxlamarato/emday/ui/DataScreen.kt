package cat.bitsxlamarato.emday.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cat.bitsxlamarato.emday.data.ApiClient
import cat.bitsxlamarato.emday.data.ClinicalSummary
import cat.bitsxlamarato.emday.data.ClinicianPatient
import cat.bitsxlamarato.emday.data.TimelineDay
import cat.bitsxlamarato.emday.data.TimelineResponse
import retrofit2.HttpException
import java.util.Locale
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Pantalla "Dades": el pacient i el metge revisen les dades dia a dia.
// Separa sempre el que REGISTRA EL PACIENT (blau) del que ve de L'ENTORN (taronja).
// ---------------------------------------------------------------------------

// Colors per ORIGEN de la dada (els mateixos a gràfics, llegendes i targetes)
private val PatientBlue = Color(0xFF257DE0)
private val EnvOrange = Color(0xFFF47230)
private val GridGray = Color(0xFFE3E3E3)
private val AxisText = Color(0xFF666666)
private val SelectedBg = Color(0x14000000)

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
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (isClinician) "Dades del pacient" else "Les meves dades",
            style = MaterialTheme.typography.headlineSmall,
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
        Text("Els meus pacients", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Tria un pacient per veure exactament el mateix que veu ell a la seva app: " +
                "la predicció de demà, les seves dades, el cost ocult i la privacitat.",
            style = MaterialTheme.typography.bodyMedium,
        )
        ClinicianPatientList(onOpen = onOpen)
    }
}

@Composable
private fun TransparencyNote(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Text("🤝 $text", modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------------------------------------------------------------------------
// Vista de dades d'un pacient (la mateixa per al pacient i per al metge)
// ---------------------------------------------------------------------------

@Composable
private fun PatientDataView(patientId: String, viewer: String) {
    var days by rememberSaveable { mutableIntStateOf(30) }
    // Claus amb patientId: en canviar de pacient (app del metge) l'estat es reinicia
    var data by remember(patientId) { mutableStateOf<TimelineResponse?>(null) }
    var error by remember(patientId) { mutableStateOf<String?>(null) }
    var loading by remember(patientId) { mutableStateOf(true) }
    var reloadKey by remember(patientId) { mutableIntStateOf(0) }
    var selected by remember(patientId) { mutableStateOf<Int?>(null) }

    LaunchedEffect(patientId, viewer, days, reloadKey) {
        loading = true
        error = null
        try {
            val t = ApiClient.api.timeline(patientId, days, viewer)
            data = t
            // Per defecte, l'últim dia amb registre
            selected = t.days.indexOfLast { it.pacient != null }.takeIf { it >= 0 }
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

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(14, 30, 60).forEach { n ->
            FilterChip(selected = days == n, onClick = { days = n }, label = { Text("$n dies") })
        }
    }

    val t = data
    when {
        loading && t == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        error != null -> {
            Text(error ?: "", color = MaterialTheme.colorScheme.error)
            Button(onClick = { reloadKey++ }) { Text("Tornar-ho a provar") }
        }
        t != null -> {
            SummaryCard(t)
            OriginLegend()

            ChartTitle("Fatiga", "registrada pel pacient", PatientBlue)
            FatigueChart(t.days, t.highFatigueThreshold, selected) { selected = it }

            ChartTitle("Temperatura màxima", "entorn · no ve del pacient", EnvOrange)
            if (t.environmentShared) {
                TemperatureChart(t.days, selected) { selected = it }
            } else {
                Text(
                    "La persona no ha donat consentiment d'ubicació: no es mostren dades de l'entorn.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            DateAxis(t.from, t.to)

            Text(
                "Toca un dia per veure'n el detall.",
                style = MaterialTheme.typography.bodySmall,
                color = AxisText,
            )
            selected?.let { i -> t.days.getOrNull(i)?.let { DayDetailCard(it, t.highFatigueThreshold) } }
        }
    }
}

@Composable
private fun SummaryCard(t: TimelineResponse) {
    val s = t.summary
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Resum dels últims ${s.nDays} dies", style = MaterialTheme.typography.titleMedium)
            SummaryRow("Dies registrats", "${s.nLogs} de ${s.nDays} (${s.adherencePct.roundToInt()} %)")
            s.meanFatigue?.let { SummaryRow("Fatiga mitjana", "${fmt1(it)} / 10") }
            s.highFatigueDays?.let { SummaryRow("Dies amb fatiga alta (≥ ${t.highFatigueThreshold})", "$it") }
            s.meanSleepHours?.let { SummaryRow("Son mitjà", "${fmt1(it)} h") }
            s.meanStress?.let { SummaryRow("Estrès mitjà", "${fmt1(it)} / 10") }
            if (t.environmentShared) s.hotDays?.let { SummaryRow("Dies de calor (≥ 28 °C)", "$it") }
            if ((s.possibleBrotDays ?: 0) > 0) {
                Text(
                    "⚠️ ${s.possibleBrotDays} dies amb un símptoma nou de més de 24 h (possible brot).",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.Bold)
    }
}

/** Explica d'on ve cada dada (requisit: separar pacient i entorn). */
@Composable
private fun OriginLegend() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LegendItem(PatientBlue, "Pacient: ho registra la persona a l'app (fatiga, son, estrès, activitat, símptomes)")
        LegendItem(EnvOrange, "Entorn: meteo d'Open-Meteo on viu la persona (no ve del pacient)")
    }
}

@Composable
private fun LegendItem(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ChartTitle(title: String, origin: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text("  · $origin", style = MaterialTheme.typography.bodySmall, color = AxisText)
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

@Composable
private fun FatigueChart(days: List<TimelineDay>, threshold: Int, selected: Int?, onSelect: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = AxisText, fontSize = 10.sp)
    val n = days.size
    if (n == 0) return

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .pointerInput(n) {
                detectTapGestures { o -> onSelect(indexAt(o.x, size.width.toFloat(), Gutter.toPx(), n)) }
            },
    ) {
        val gutter = Gutter.toPx()
        val top = 8.dp.toPx()
        val bottom = size.height - 2.dp.toPx()
        val plotH = bottom - top
        val slot = (size.width - gutter) / n
        val barW = (slot * 0.7f).coerceAtMost(14.dp.toPx())
        fun y(v: Float) = bottom - v / 10f * plotH

        // Graella recessiva + etiquetes de l'eix
        listOf(0, 5, 10).forEach { v ->
            drawLine(GridGray, Offset(gutter, y(v.toFloat())), Offset(size.width, y(v.toFloat())), 1f)
            val layout = measurer.measure("$v", labelStyle)
            drawText(layout, topLeft = Offset(gutter - layout.size.width - 6.dp.toPx(), y(v.toFloat()) - layout.size.height / 2))
        }

        // Dia seleccionat
        selected?.let { i ->
            drawRect(SelectedBg, topLeft = Offset(gutter + i * slot, 0f), size = Size(slot, size.height))
        }

        // Barres (els dies sense registre queden buits: no s'inventa cap dada)
        val r = 4.dp.toPx()
        days.forEachIndexed { i, d ->
            val f = d.pacient?.fatigue ?: return@forEachIndexed
            val x = gutter + i * slot + (slot - barW) / 2
            val h = (f / 10f * plotH).coerceAtLeast(2.dp.toPx())
            drawRoundRect(PatientBlue, Offset(x, bottom - h), Size(barW, h), CornerRadius(r, r))
            if (h > r) drawRect(PatientBlue, Offset(x, bottom - r), Size(barW, r)) // base recta
        }

        // Llindar de fatiga alta
        val yt = y(threshold.toFloat())
        drawLine(
            AxisText, Offset(gutter, yt), Offset(size.width, yt), 1.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
        )
        val label = measurer.measure("fatiga alta ≥ $threshold", labelStyle)
        drawText(label, topLeft = Offset(size.width - label.size.width, yt - label.size.height - 2.dp.toPx()))
    }
}

@Composable
private fun TemperatureChart(days: List<TimelineDay>, selected: Int?, onSelect: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = AxisText, fontSize = 10.sp)
    val n = days.size
    val temps = days.mapNotNull { it.entorn?.tmax }
    if (n == 0 || temps.isEmpty()) {
        Text("Sense dades de meteo per a aquest període.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val lo = (temps.min() - 2).roundToInt().toFloat()
    val hi = (temps.max() + 2).roundToInt().toFloat()

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(110.dp)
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
            drawLine(GridGray, Offset(gutter, y(v)), Offset(size.width, y(v)), 1f)
            val layout = measurer.measure("${v.roundToInt()}°", labelStyle)
            drawText(layout, topLeft = Offset(gutter - layout.size.width - 6.dp.toPx(), y(v) - layout.size.height / 2))
        }
        selected?.let { i ->
            drawRect(SelectedBg, topLeft = Offset(gutter + i * slot, 0f), size = Size(slot, size.height))
        }

        // Línia de 2 px; es talla on falten dades
        val path = Path()
        var penDown = false
        days.forEachIndexed { i, d ->
            val t = d.entorn?.tmax
            if (t == null) {
                penDown = false
            } else {
                val p = Offset(x(i), y(t.toFloat()))
                if (penDown) path.lineTo(p.x, p.y) else path.moveTo(p.x, p.y)
                penDown = true
            }
        }
        drawPath(path, EnvOrange, style = Stroke(width = 2.dp.toPx()))

        // Marcador del dia seleccionat (8 dp amb anella de superfície)
        selected?.let { i ->
            days.getOrNull(i)?.entorn?.tmax?.let { t ->
                val c = Offset(x(i), y(t.toFloat()))
                drawCircle(Color.White, 6.dp.toPx(), c)
                drawCircle(EnvOrange, 4.dp.toPx(), c)
            }
        }
    }
}

@Composable
private fun DateAxis(from: String, to: String) {
    Row(Modifier.fillMaxWidth().padding(start = Gutter)) {
        Text(shortDate(from), style = MaterialTheme.typography.bodySmall, color = AxisText)
        Spacer(Modifier.weight(1f))
        Text(shortDate(to), style = MaterialTheme.typography.bodySmall, color = AxisText)
    }
}

// ---------------------------------------------------------------------------
// Detall d'un dia: pacient i entorn per separat
// ---------------------------------------------------------------------------

@Composable
private fun DayDetailCard(d: TimelineDay, threshold: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(longDate(d.date), style = MaterialTheme.typography.titleMedium)

            ChartTitle("Registrat pel pacient", "", PatientBlue)
            val p = d.pacient
            if (p == null) {
                Text("Aquest dia no hi ha registre.")
            } else {
                SummaryRow("Fatiga", "${p.fatigue} / 10" + if (p.fatigue >= threshold) "  (alta)" else "")
                SummaryRow("Son", "${fmt1(p.sleepHours)} h")
                SummaryRow("Estrès", "${p.stress} / 10")
                SummaryRow("Activitat", "${p.activity} / 10")
                SummaryRow("Símptomes", if (p.symptoms.isEmpty()) "cap" else p.symptoms.joinToString { symptomLabel(it) })
                if (p.newSymptomOver24h) {
                    Text(
                        "⚠️ Símptoma nou de més de 24 h: possible brot. Cal valoració de l'equip clínic.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            HorizontalDivider()
            ChartTitle("Entorn", "no ve del pacient", EnvOrange)
            val e = d.entorn
            if (e == null) {
                Text("Sense dades de l'entorn.")
            } else {
                SummaryRow("Temperatura", "${fmt1(e.tmin)} – ${fmt1(e.tmax)} °C")
                SummaryRow("Humitat", "${e.humidity.roundToInt()} %")
                SummaryRow("Pressió", "${e.pressure.roundToInt()} hPa")
                SummaryRow("Hores de llum", "${fmt1(e.daylightH)} h")
                Text(
                    if (e.source == "open-meteo") "Font: Open-Meteo (dades reals)" else "Font: clima sintètic (sense internet)",
                    style = MaterialTheme.typography.bodySmall,
                    color = AxisText,
                )
            }

            if (d.externalPredictions.isNotEmpty()) {
                HorizontalDivider()
                Text("Predicció rebuda per a aquest dia", style = MaterialTheme.typography.titleSmall)
                d.externalPredictions.forEach {
                    SummaryRow(it.model, "${(it.probability * 100).roundToInt()} % de risc de fatiga alta")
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
        } catch (e: Exception) {
            error = "No s'ha pogut carregar la llista de pacients.\n(${e.message})"
        }
    }

    Text(
        "Només hi surten les persones que han donat consentiment per compartir dades amb l'equip clínic. " +
            "Primer, les que tenen un possible brot recent.",
        style = MaterialTheme.typography.bodySmall,
        color = AxisText,
    )

    val list = patients
    when {
        error != null -> {
            Text(error ?: "", color = MaterialTheme.colorScheme.error)
            Button(onClick = { reloadKey++ }) { Text("Tornar-ho a provar") }
        }
        list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        list.isEmpty() -> Text("Cap pacient ha compartit dades amb l'equip clínic.")
        else -> list.forEach { p -> ClinicianPatientRow(p, onClick = { onOpen(p.patientId) }) }
    }
}

@Composable
private fun ClinicianPatientRow(p: ClinicianPatient, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.patientId, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val info = listOfNotNull(p.sex, p.age?.let { "$it anys" }, p.edss?.let { "EDSS ${fmt1(it)}" })
                Text(info.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = AxisText)
            }
            if (p.possibleBrot30d) {
                Text("⚠️ Possible brot en els últims 30 dies", color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold)
            }
            Text(
                "30 dies: ${p.logsLast30d} registres · fatiga mitjana ${p.meanFatigue30d?.let { fmt1(it) } ?: "–"}" +
                    " · ${p.highFatigueDays30d} dies de fatiga alta",
                style = MaterialTheme.typography.bodyMedium,
            )
            p.lastLog?.let { Text("Últim registre: ${longDate(it)}", style = MaterialTheme.typography.bodySmall, color = AxisText) }
        }
    }
}

// ---------------------------------------------------------------------------
// Resum per a la consulta: el MATEIX per al pacient i per al metge (transparència)
// ---------------------------------------------------------------------------

private const val SUMMARY_DAYS = 90

@Composable
private fun ClinicalSummarySection(patientId: String, viewer: String) {
    var summary by remember(patientId) { mutableStateOf<ClinicalSummary?>(null) }
    var error by remember(patientId) { mutableStateOf<String?>(null) }
    var reloadKey by remember(patientId) { mutableIntStateOf(0) }

    LaunchedEffect(patientId, viewer, reloadKey) {
        error = null
        try {
            summary = ApiClient.api.clinicalSummary(patientId, SUMMARY_DAYS, viewer)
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

    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text("Resum per a la consulta · últims $SUMMARY_DAYS dies", style = MaterialTheme.typography.titleLarge)

    val s = summary
    when {
        error != null -> {
            Text(error ?: "", color = MaterialTheme.colorScheme.error)
            Button(onClick = { reloadKey++ }) { Text("Tornar-ho a provar") }
        }
        s == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        else -> {
            SummaryOverviewCard(s)
            WeeklyCard(s)
            SymptomsCard(s)
            TriggersCard(s)
            PerceivedCard(s)
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SummaryOverviewCard(s: ClinicalSummary) {
    SectionCard("Visió general") {
        SummaryRow("Dies registrats", "${s.nLogs} de ${s.periodDays} (${s.adherencePct.roundToInt()} %)")
        SummaryRow("Dies amb fatiga alta", "${s.highFatigueDays}")
        val a = s.accuracy
        if (a != null && (a.nDays ?: 0) > 0) {
            SummaryRow("Encert de l'app (últims 30 dies)", "${a.hits ?: 0} de ${a.nDays} dies")
            if ((a.badDays ?: 0) > 0) {
                SummaryRow("Dies dolents avisats amb antelació", "${a.badDaysAnticipated ?: 0} de ${a.badDays}")
            }
        }
    }
}

/** Evolució setmanal (mitjanes), les últimes 8 setmanes. */
@Composable
private fun WeeklyCard(s: ClinicalSummary) {
    if (s.weekly.isEmpty()) return
    SectionCard("Evolució setmanal (mitjanes)") {
        Row(Modifier.fillMaxWidth()) {
            listOf("Setmana", "Fatiga", "Son", "Estrès", "Activ.").forEachIndexed { i, h ->
                Text(
                    h,
                    modifier = Modifier.weight(if (i == 0) 1.6f else 1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = AxisText,
                )
            }
        }
        s.weekly.takeLast(8).forEach { w ->
            Row(Modifier.fillMaxWidth()) {
                Text(shortDate(w.week.take(10)), modifier = Modifier.weight(1.6f), style = MaterialTheme.typography.bodySmall)
                listOf(w.fatigue, w.sleepHours, w.stress, w.activity).forEach { v ->
                    Text(v?.let { fmt1(it) } ?: "–", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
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
            Text("Cap símptoma registrat en aquest període.", style = MaterialTheme.typography.bodyMedium)
        }
        s.symptomCounts.entries.sortedByDescending { it.value }.forEach { (k, n) ->
            SummaryRow(symptomLabel(k).replaceFirstChar { it.uppercase() }, if (n == 1) "1 dia" else "$n dies")
        }
    }
}

@Composable
private fun TriggersCard(s: ClinicalSummary) {
    val relevant = s.triggers.filter { t -> t.riskChangePts?.let { it > 1.0 } ?: (t.oddsMultiplier > 1.05) }
    SectionCard("Desencadenants (segons les dades)") {
        if (relevant.isEmpty()) {
            Text("Encara no hi ha cap desencadenant clar.", style = MaterialTheme.typography.bodyMedium)
        }
        relevant.forEach { t -> Text("• ${t.text ?: t.label}", style = MaterialTheme.typography.bodyMedium) }
    }
}

/** El que la persona creu que l'afecta, comparat amb el que diuen les dades. */
@Composable
private fun PerceivedCard(s: ClinicalSummary) {
    val p = s.perceivedVsModel ?: return
    if (p.items.isEmpty() && p.insights.isEmpty()) return
    SectionCard("El que nota el pacient vs el que diuen les dades") {
        p.insights.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
        if (p.items.isNotEmpty()) Spacer(Modifier.height(4.dp))
        p.items.forEach { i ->
            val pct = i.perceivedPct?.let { "marcat el ${it.roundToInt()} % dels dies dolents" } ?: "sense marques"
            SummaryRow(i.label, "$pct · ${agreementLabel(i.agreement)}")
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
