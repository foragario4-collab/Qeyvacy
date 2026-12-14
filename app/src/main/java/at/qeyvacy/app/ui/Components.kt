/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bausteine im Liquid-Glass-Look, Maße und Farben 1:1 aus dem Entwurf.
 */
package at.qeyvacy.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import at.qeyvacy.app.R
import at.qeyvacy.app.core.Glass

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold)
)

val Mono = FontFamily.Monospace

/** Text im Stil des Entwurfs (Inter). */
@Composable
fun GText(
    text: String,
    size: TextUnit = 16.sp,
    color: Color = Glass.Text,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    family: FontFamily = Inter,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: androidx.compose.ui.text.style.TextAlign? = null
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = weight,
            fontFamily = family,
            letterSpacing = letterSpacing,
            lineHeight = lineHeight,
            textAlign = textAlign ?: androidx.compose.ui.text.style.TextAlign.Unspecified
        ),
        maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis
    )
}

@Composable
fun GIcon(vector: ImageVector, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Image(
        imageVector = vector,
        contentDescription = null,
        colorFilter = ColorFilter.tint(color),
        modifier = modifier.size(size)
    )
}

/** Klick ohne Material-Welle, mit kurzem Abdunkeln über das Glas. */
fun Modifier.glassClick(label: String? = null, enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
        .clickable(
            enabled = enabled,
            role = Role.Button,
            interactionSource = null,
            indication = androidx.compose.material3.ripple(color = Color.White),
            onClick = onClick
        )

/** Leuchtender Farbkreis im Hintergrund (radial-gradient aus dem Entwurf). */
@Composable
fun BoxScope.GlowBlob(
    size: Dp,
    x: Dp,
    y: Dp,
    color: Color,
    alpha: Float,
    fadeAt: Float = 0.7f
) {
    Box(
        Modifier
            .offset(x, y)
            .size(size)
            .background(
                Brush.radialGradient(
                    0f to color.copy(alpha = alpha),
                    fadeAt to color.copy(alpha = 0f)
                ),
                CircleShape
            )
    )
}

/** Dunkler Hintergrund mit Leuchtflecken. */
@Composable
fun GlassBackground(
    modifier: Modifier = Modifier,
    background: Color = Glass.Background,
    blobs: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier
            .fillMaxSize()
            .background(background)
    ) {
        blobs()
        content()
    }
}

/** Glas-Karte: Radius 20, Füllung 7 %, Rand 12 %. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    fill: Color = Glass.Fill07,
    stroke: Color = Glass.Stroke12,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier
            .clip(shape)
            .background(fill, shape)
            .border(1.dp, stroke, shape),
        content = content
    )
}

/** Trennlinie zwischen Zeilen (1 px, 8 %). */
@Composable
fun RowDivider(startPadding: Dp = 0.dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = startPadding)
            .height(1.dp)
            .background(Glass.Stroke08)
    )
}

/** Abschnitts-Überschrift (13 sp, Großbuchstaben). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    GText(
        text.uppercase(),
        size = 13.sp,
        weight = FontWeight.SemiBold,
        color = Glass.Tertiary,
        letterSpacing = 0.4.sp,
        modifier = modifier.padding(start = 4.dp)
    )
}

/** Buchstaben-Kachel eines Eintrags. */
@Composable
fun LetterTile(letter: String, color: Color, size: Dp, radius: Dp, fontSize: TextUnit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .background(color, RoundedCornerShape(radius)),
        contentAlignment = Alignment.Center
    ) {
        GText(letter, size = fontSize, weight = FontWeight.Bold, color = Color.White)
    }
}

/** iOS-artiger Schalter 50 × 30. */
@Composable
fun GlassSwitch(checked: Boolean) {
    val knob by animateDpAsState(if (checked) 22.dp else 2.dp, label = "knob")
    val track by animateColorAsState(if (checked) Glass.Green else Glass.SwitchOff, label = "track")
    Box(
        Modifier
            .size(width = 50.dp, height = 30.dp)
            .background(track, RoundedCornerShape(15.dp))
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 2.dp)
                .size(26.dp)
                .background(Color.White, CircleShape)
        )
    }
}

/** Runder Glas-Knopf mit Symbol (z. B. Einstellungen 44 × 44). */
@Composable
fun GlassCircleButton(
    icon: ImageVector,
    label: String,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    fill: Color = Glass.Fill08,
    stroke: Color = Glass.Stroke14,
    tint: Color = Glass.Text,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(fill, CircleShape)
            .border(1.dp, stroke, CircleShape)
            .glassClick(label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GIcon(icon, tint, iconSize)
    }
}

/** Blauer Haupt-Knopf (Höhe 54, Radius 16). */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    height: Dp = 54.dp,
    radius: Dp = 16.dp,
    fontSize: TextUnit = 17.sp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(if (enabled) Glass.Blue else Glass.Blue.copy(alpha = 0.4f), shape)
            .glassClick(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GText(text, size = fontSize, weight = FontWeight.SemiBold, color = Color.White)
    }
}

/** Kleiner Pillen-Knopf (z. B. "Sichern", "Bearbeiten"). */
@Composable
fun PillButton(
    text: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .height(36.dp)
            .clip(shape)
            .background(
                if (filled) (if (enabled) Glass.Blue else Glass.Blue.copy(alpha = 0.4f)) else Glass.Fill08,
                shape
            )
            .then(if (filled) Modifier else Modifier.border(1.dp, Glass.Stroke14, shape))
            .glassClick(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        GText(text, size = 15.sp, weight = FontWeight.SemiBold, color = if (filled) Color.White else Glass.Text)
    }
}

/** Text-Link in Blau (z. B. "Abbrechen", "< Passwörter"). */
@Composable
fun LinkButton(
    text: String,
    modifier: Modifier = Modifier,
    withBackChevron: Boolean = false,
    color: Color = Glass.Blue,
    size: TextUnit = 17.sp,
    weight: FontWeight = FontWeight.Normal,
    onClick: () -> Unit
) {
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .glassClick(onClick = onClick)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (withBackChevron) GIcon(GlassIcons.ChevronLeft, color, 10.dp)
        GText(text, size = size, color = color, weight = weight)
    }
}

/** Einfaches Eingabefeld ohne Rahmen, für Glas-Karten. */
@Composable
fun GlassField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    mono: Boolean = false,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
    fontSize: TextUnit = 16.sp,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    minHeight: Dp = 0.dp
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = singleLine,
        textStyle = TextStyle(
            color = Glass.Text,
            fontSize = fontSize,
            fontFamily = if (mono) Mono else Inter,
            letterSpacing = letterSpacing
        ),
        cursorBrush = SolidColor(Glass.Blue),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else keyboardType,
            imeAction = imeAction,
            autoCorrectEnabled = !password && keyboardType == KeyboardType.Text && !mono
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }, onGo = { onDone?.invoke() }),
        decorationBox = { inner ->
            Box(Modifier.then(if (minHeight > 0.dp) Modifier.height(minHeight) else Modifier)) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    GText(placeholder, size = fontSize, color = Glass.Tertiary)
                }
                inner()
            }
        }
    )
}

/** Feld mit kleiner Beschriftung (Neuer Eintrag). */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    mono: Boolean = false,
    singleLine: Boolean = true,
    minHeight: Dp = 0.dp
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        GText(label, size = 12.sp, color = Glass.Tertiary)
        GlassField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            keyboardType = keyboardType,
            mono = mono,
            singleLine = singleLine,
            letterSpacing = if (mono) 1.sp else TextUnit.Unspecified,
            minHeight = minHeight,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
        )
    }
}

/** Vier Balken für die Passwortstärke. */
@Composable
fun StrengthBars(score: Int, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in 1..4) {
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(if (i <= score) color else Glass.Fill12, RoundedCornerShape(2.dp))
            )
        }
    }
}

/** Zeile mit farbigem Symbol-Quadrat (Einstellungen / Eintrag). */
@Composable
fun IconRow(
    label: String,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp,
    leading: @Composable () -> Unit,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .then(if (onClick != null) Modifier.glassClick(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        leading()
        GText(label, size = 16.sp, modifier = Modifier.weight(1f), maxLines = 1)
        trailing()
    }
}

@Composable
fun SymbolSquare(sym: String, bg: Color, size: Dp = 30.dp, radius: Dp = 9.dp) {
    Box(
        Modifier
            .size(size)
            .background(bg, RoundedCornerShape(radius)),
        contentAlignment = Alignment.Center
    ) {
        GText(sym, size = 13.sp, weight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
fun IconSquare(icon: ImageVector, bg: Color, tint: Color, size: Dp = 30.dp, radius: Dp = 9.dp, iconSize: Dp = 16.dp) {
    Box(
        Modifier
            .size(size)
            .background(bg, RoundedCornerShape(radius)),
        contentAlignment = Alignment.Center
    ) {
        GIcon(icon, tint, iconSize)
    }
}

@Composable
fun Chevron() {
    GIcon(GlassIcons.ChevronRight, Glass.Quaternary, 8.dp)
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))

@Composable
fun HSpace(w: Dp) = Spacer(Modifier.width(w))

/** Kleine Glas-Pille (Statusanzeige, Dateiname). */
@Composable
fun GlassChip(
    text: String,
    icon: ImageVector?,
    iconTint: Color = Glass.Secondary,
    fontSize: TextUnit = 14.sp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier
            .background(Glass.Fill08, shape)
            .border(1.dp, Glass.Stroke12, shape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) GIcon(icon, iconTint, 14.dp)
        GText(text, size = fontSize, color = Glass.Secondary, maxLines = 1)
    }
}

/** Kleiner blauer Hinweis-Badge ("Passkey"). */
@Composable
fun Badge(text: String) {
    Box(
        Modifier
            .background(Glass.Blue.copy(alpha = 0.2f), RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        GText(text, size = 11.sp, weight = FontWeight.SemiBold, color = Glass.BlueLight)
    }
}

/** Ersatz für remember { MutableInteractionSource() } an mehreren Stellen. */
@Composable
fun rememberInteraction() = remember { MutableInteractionSource() }
