/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bildschirm "Passwort-Generator" aus dem Entwurf.
 */
package at.qeyvacy.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.core.PasswordTools
import at.qeyvacy.app.core.SecureClipboard
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassBackground
import at.qeyvacy.app.ui.GlassCard
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.GlassSwitch
import at.qeyvacy.app.ui.GlowBlob
import at.qeyvacy.app.ui.LinkButton
import at.qeyvacy.app.ui.Mono
import at.qeyvacy.app.ui.PrimaryButton
import at.qeyvacy.app.ui.RowDivider
import at.qeyvacy.app.ui.StrengthBars
import at.qeyvacy.app.ui.glassClick

@Composable
fun GeneratorScreen(onBack: () -> Unit, onUse: (String) -> Unit) {
    val context = LocalContext.current
    var length by rememberSaveable { mutableIntStateOf(20) }
    var upper by rememberSaveable { mutableStateOf(true) }
    var digits by rememberSaveable { mutableStateOf(true) }
    var symbols by rememberSaveable { mutableStateOf(true) }
    var password by rememberSaveable {
        mutableStateOf(PasswordTools.generate(20, upper = true, digits = true, symbols = true))
    }

    fun regen() {
        password = PasswordTools.generate(length, upper, digits, symbols)
    }

    val strength = PasswordTools.strength(password)

    GlassBackground(blobs = {
        GlowBlob(400.dp, (-5).dp, 40.dp, Glass.Blue, 0.38f, 0.68f)
    }) {
        ScreenColumn(gap = 14.dp) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                LinkButton("Zurück", withBackChevron = true, onClick = onBack)
            }
            GText("Passwort erstellen", size = 30.sp, weight = FontWeight.Bold)

            GlassCard(radius = 24.dp, fill = Glass.Fill09, stroke = Glass.Stroke16) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 58.dp), contentAlignment = Alignment.Center) {
                        GText(
                            password,
                            size = 21.sp,
                            weight = FontWeight.SemiBold,
                            family = Mono,
                            letterSpacing = 1.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                    StrengthBars(strength.score, strength.color)
                    GText(
                        "${strength.label} · ${password.length} Zeichen",
                        size = 13.sp,
                        weight = FontWeight.SemiBold,
                        color = strength.color
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SmallGlassButton("Neu", GlassIcons.Refresh) { regen() }
                        SmallGlassButton("Kopieren", GlassIcons.Copy) {
                            SecureClipboard.copy(context, password, "Passwort")
                        }
                    }
                }
            }

            GlassCard {
                Column(
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        GText("Länge", size = 16.sp)
                        GText(length.toString(), size = 16.sp, weight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = length.toFloat(),
                        onValueChange = {
                            val v = it.toInt()
                            if (v != length) {
                                length = v
                                regen()
                            }
                        },
                        valueRange = 8f..32f,
                        steps = 23,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Glass.Blue,
                            inactiveTrackColor = Glass.Fill12,
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent
                        )
                    )
                }
                RowDivider()
                ToggleRow("Großbuchstaben", upper) { upper = !upper; regen() }
                RowDivider()
                ToggleRow("Zahlen", digits) { digits = !digits; regen() }
                RowDivider()
                ToggleRow("Sonderzeichen", symbols) { symbols = !symbols; regen() }
            }

            PrimaryButton("Passwort übernehmen") { onUse(password) }
        }
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .glassClick(onClick = onToggle)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        GText(label, size = 16.sp)
        GlassSwitch(checked)
    }
}

@Composable
private fun RowScope.SmallGlassButton(text: String, icon: ImageVector, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .weight(1f)
            .height(46.dp)
            .clip(shape)
            .background(Glass.Fill08, shape)
            .border(1.dp, Glass.Stroke16, shape)
            .glassClick(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        GIcon(icon, Glass.Text, 16.dp)
        GText(text, size = 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
    }
}
