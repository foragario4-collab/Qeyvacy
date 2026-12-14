/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Erster Start: neuen Tresor anlegen oder vorhandene .kdbx-Datei öffnen.
 * Gleiche Gestaltung wie "Entsperren".
 */
package at.qeyvacy.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import at.qeyvacy.app.core.BiometricKey
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.core.PasswordTools
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassField
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.PrimaryButton
import at.qeyvacy.app.ui.StrengthBars
import at.qeyvacy.app.ui.glassClick
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(@Suppress("UNUSED_PARAMETER") activity: FragmentActivity) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var creating by rememberSaveable { mutableStateOf(false) }
    var pw1 by rememberSaveable { mutableStateOf("") }
    var pw2 by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        error = null
        scope.launch {
            try {
                Vault.importFile(uri)
            } catch (e: Exception) {
                error = e.message ?: "Datei konnte nicht übernommen werden."
            } finally {
                busy = false
            }
        }
    }

    fun createVault() {
        busy = true
        error = null
        val chars = pw1.toCharArray()
        if (BiometricKey.isAvailable(context) && !Prefs.bioEnabled(context)) {
            PendingBio.clear()
            PendingBio.password = chars.copyOf()
        }
        scope.launch {
            try {
                Vault.create(chars)
                pw1 = ""
                pw2 = ""
            } catch (e: Exception) {
                PendingBio.clear()
                error = e.message ?: "Tresor konnte nicht angelegt werden."
            } finally {
                chars.fill('\u0000')
                busy = false
            }
        }
    }

    UnlockBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 28.dp, end = 28.dp, top = 106.dp, bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AppTile()
            GText(
                "Qeyvacy",
                size = 30.sp,
                weight = FontWeight.Bold,
                modifier = Modifier.padding(top = 22.dp, bottom = 6.dp)
            )
            GText(
                "Deine Passwörter bleiben offline in der App –\nverschlüsselt im KeePass-Format, nur für dich.",
                size = 15.sp,
                color = Glass.Secondary,
                textAlign = TextAlign.Center,
                lineHeight = 21.sp
            )

            Spacer(Modifier.height(48.dp))

            if (!creating) {
                ErrorText(error, Modifier.padding(bottom = 12.dp))
                PrimaryButton("Neuen Tresor anlegen", enabled = !busy) { creating = true; error = null }
                Spacer(Modifier.height(12.dp))
                GlassButton("Vorhandene Datei übernehmen") { if (!busy) openFile.launch(arrayOf("*/*")) }
            } else {
                val strength = PasswordTools.strength(pw1)
                PasswordBox(pw1, { pw1 = it; error = null }, "Master-Passwort", ImeAction.Next)
                Spacer(Modifier.height(10.dp))
                PasswordBox(pw2, { pw2 = it; error = null }, "Master-Passwort wiederholen", ImeAction.Done)
                Spacer(Modifier.height(10.dp))
                StrengthBars(strength.score, strength.color)
                GText(
                    if (pw1.isEmpty()) "Mindestens 10 Zeichen – am besten ein langer Satz."
                    else "${strength.label} · ${pw1.length} Zeichen",
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = if (pw1.isEmpty()) Glass.Tertiary else strength.color,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
                Spacer(Modifier.height(20.dp))
                ErrorText(error, Modifier.padding(bottom = 12.dp))
                PrimaryButton(
                    if (busy) "Tresor wird angelegt …" else "Tresor anlegen",
                    enabled = !busy
                ) {
                    when {
                        pw1.length < 10 -> error = "Das Master-Passwort braucht mindestens 10 Zeichen."
                        pw1 != pw2 -> error = "Die beiden Passwörter stimmen nicht überein."
                        else -> createVault()
                    }
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .glassClick(enabled = !busy) {
                            creating = false
                            pw1 = ""
                            pw2 = ""
                            error = null
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    GText("Zurück", size = 15.sp, weight = FontWeight.Medium, color = Glass.Blue)
                }
            }
        }
    }
}

@Composable
private fun PasswordBox(value: String, onChange: (String) -> Unit, placeholder: String, ime: ImeAction) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(Glass.Fill08, shape)
            .border(1.dp, Glass.Stroke14, shape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GIcon(GlassIcons.Lock, Glass.Tertiary, 18.dp)
        GlassField(
            value = value,
            onValueChange = onChange,
            placeholder = placeholder,
            password = true,
            imeAction = ime,
            modifier = Modifier.weight(1f)
        )
    }
}

/** Glas-Knopf (sekundär), Höhe 54. */
@Composable
fun GlassButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .background(Glass.Fill08, shape)
            .border(1.dp, Glass.Stroke16, shape)
            .glassClick(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GText(text, size = 17.sp, weight = FontWeight.SemiBold)
    }
}
