package cat.bitsxlamarato.emday.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------
// Estil comú de l'app: colors, formes i components bàsics.
// Totes les pantalles fan servir això perquè l'app sembli una sola cosa.
// ---------------------------------------------------------------------------

/** Paleta de l'app. El taronja és el color de la cinta de l'esclerosi múltiple. */
object EmColors {
    val Teal = Color(0xFF00695C)        // color principal (calma, salut)
    val TealLight = Color(0xFF26A69A)
    val TealContainer = Color(0xFFD7EFEC)
    val Orange = Color(0xFFE65100)      // accent (cinta de l'EM) i cost ocult
    val OrangeLight = Color(0xFFFF8F00)
    val OrangeContainer = Color(0xFFFFE6D5)
    val Background = Color(0xFFF4F6F8)  // fons gris molt clar perquè les targetes blanques destaquin
    val Surface = Color.White
    val TextMuted = Color(0xFF5F6B73)

    // Nivells de risc (baix / moderat / alt)
    val RiskLow = Color(0xFF2E7D32)
    val RiskMid = Color(0xFFF9A825)
    val RiskHigh = Color(0xFFC62828)

    // Origen de les dades (pacient vs entorn), com a la pestanya Dades
    val Patient = Color(0xFF257DE0)
    val Environment = Color(0xFFF47230)
}

/** Color d'un nivell de risc del backend ("baix" | "moderat" | "alt"). */
fun riskColor(level: String?): Color = when (level) {
    "alt" -> EmColors.RiskHigh
    "moderat" -> EmColors.RiskMid
    else -> EmColors.RiskLow
}

/** Text en català d'un nivell de risc. */
fun riskLabel(level: String?): String = when (level) {
    "alt" -> "Risc alt"
    "moderat" -> "Risc moderat"
    else -> "Risc baix"
}

object EmShapes {
    val Card = RoundedCornerShape(20.dp)
    val Hero = RoundedCornerShape(24.dp)
    val Pill = RoundedCornerShape(50)
    val Inner = RoundedCornerShape(12.dp)
}

private val EmColorScheme = lightColorScheme(
    primary = EmColors.Teal,
    onPrimary = Color.White,
    primaryContainer = EmColors.TealContainer,
    onPrimaryContainer = Color(0xFF00201C),
    secondary = EmColors.TealLight,
    onSecondary = Color.White,
    secondaryContainer = EmColors.TealContainer,
    onSecondaryContainer = Color(0xFF00201C),
    tertiary = EmColors.Orange,
    onTertiary = Color.White,
    tertiaryContainer = EmColors.OrangeContainer,
    onTertiaryContainer = Color(0xFF3A1300),
    background = EmColors.Background,
    surface = EmColors.Surface,
    surfaceVariant = Color(0xFFE7ECEF),
    onSurfaceVariant = EmColors.TextMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,   // color per defecte de les Card
    error = EmColors.RiskHigh,
)

/** Tema de l'app. S'aplica una sola vegada a MainActivity. */
@Composable
fun EmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EmColorScheme,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp),
        ),
        content = content,
    )
}

// ---------------------------------------------------------------------------
// Components comuns
// ---------------------------------------------------------------------------

/** Títol de pantalla amb subtítol opcional. */
@Composable
fun EmScreenHeader(title: String, subtitle: String? = null) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Targeta blanca arrodonida amb títol opcional. */
@Composable
fun EmCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = EmShapes.Card,
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

/** Targeta destacada amb degradat (la xifra o el missatge principal d'una pantalla). */
@Composable
fun EmHeroCard(
    colors: List<Color>,
    modifier: Modifier = Modifier,
    contentColor: Color = Color.White,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = EmShapes.Hero,
        colors = CardDefaults.cardColors(containerColor = colors.last(), contentColor = contentColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(colors))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    }
}

/** Etiqueta petita arrodonida (p. ex. "Risc alt", "Afegida per tu"). */
@Composable
fun EmPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = EmShapes.Pill, color = color.copy(alpha = 0.15f)) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}
