/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.qeyvacy.app.BuildConfig
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassBackground
import at.qeyvacy.app.ui.GlassCard
import at.qeyvacy.app.ui.GlowBlob
import at.qeyvacy.app.ui.LinkButton
import at.qeyvacy.app.ui.RowDivider

@Composable
fun LicenseScreen(onBack: () -> Unit) {
    GlassBackground(blobs = { GlowBlob(340.dp, (-130).dp, (-90).dp, Glass.Blue, 0.40f) }) {
        ScreenColumn(gap = 12.dp) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                LinkButton("Einstellungen", withBackChevron = true, onClick = onBack)
            }
            GText("Lizenz & Quellen", size = 32.sp, weight = FontWeight.Bold)
            GText("Qeyvacy ${BuildConfig.VERSION_NAME}", size = 15.sp, color = Glass.Tertiary)

            InfoCard(
                "GNU General Public License v3",
                "Qeyvacy ist freie Software: Du darfst sie unter den Bedingungen der GNU GPL, " +
                        "Version 3 oder neuer, weitergeben und verändern. Sie wird ohne jede Gewährleistung " +
                        "bereitgestellt. Der vollständige Lizenztext liegt dem Quellcode bei (Datei LICENSE)."
            )
            InfoCard(
                "Basiert auf KeePassDX",
                "Die Module „database“ (KeePass-Dateiformat .kdbx) und „crypto“ (Argon2, AES, ChaCha20) " +
                        "stammen aus KeePassDX von Jeremy Jamet / Kunzisoft (GPL v3). " +
                        "Autofill-Erkennung und Passkey-Logik sind nach dem Vorbild von KeePassDX umgesetzt, " +
                        "teils mit übernommenem Code. Quelle: github.com/Kunzisoft/KeePassDX"
            )
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GText("Weitere Bausteine", size = 16.sp, weight = FontWeight.SemiBold)
                }
                listOf(
                    "Bouncy Castle" to "MIT-Lizenz",
                    "Joda-Time, Apache Commons IO" to "Apache 2.0",
                    "AndroidX, Jetpack Compose, CameraX" to "Apache 2.0",
                    "ZXing (QR-Erkennung)" to "Apache 2.0",
                    "Tastatur-Wörterbücher (AOSP, über OpenBoard)" to "Apache 2.0",
                    "Worthäufigkeiten (FrequencyWords, Hermit Dave)" to "CC BY-SA 4.0",
                    "Google Sans (Schrift der Tastatur-Vorschläge)" to "SIL OFL 1.1",
                    "TinyASR (kleine Spracherkennung, Telegram)" to "Apache 2.0",
                    "emojibase-data (Emoji-Liste)" to "MIT",
                    "Schrift Inter" to "SIL Open Font License 1.1"
                ).forEach { (name, lic) ->
                    RowDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        GText(name, size = 15.sp, modifier = Modifier.weight(1f))
                        GText(lic, size = 14.sp, color = Glass.Tertiary)
                    }
                }
            }
            InfoCard(
                "Datenschutz",
                "Qeyvacy nutzt das Internet nur, wenn du auf „Nach Update suchen“ tippst – und nur zu GitHub. " +
                        "Dein Tresor bleibt verschlüsselt in der App und wird von Android nicht gesichert. " +
                        "Die Tastatur sendet nichts und lernt nie aus Passwortfeldern."
            )
        }
    }
}

@Composable
private fun InfoCard(title: String, text: String) {
    GlassCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GText(title, size = 16.sp, weight = FontWeight.SemiBold)
            GText(text, size = 14.sp, color = Glass.Secondary, lineHeight = 20.sp)
        }
    }
}
