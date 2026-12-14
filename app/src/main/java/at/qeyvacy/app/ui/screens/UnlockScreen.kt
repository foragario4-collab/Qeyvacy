/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bildschirm "Entsperren" aus dem Entwurf.
 */
package at.qeyvacy.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import at.qeyvacy.app.core.AuthResult
import at.qeyvacy.app.core.BiometricAuth
import at.qeyvacy.app.core.BiometricKey
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassBackground
import at.qeyvacy.app.ui.GlassChip
import at.qeyvacy.app.ui.GlassField
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.GlowBlob
import at.qeyvacy.app.ui.glassClick
import kotlinx.coroutines.launch

/** Hält das gerade eingegebene Passwort kurz, um danach den Fingerabdruck einzurichten. */
object PendingBio {
    var password: CharArray? = null
    fun clear() {
        password?.fill('\u0000')
        password = null
    }
}

/** Großes Glas-Symbol mit Schlüssel (oben auf Entsperren / Einrichten). */
@Composable
fun AppTile() {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier
            .size(96.dp)
            .shadow(28.dp, shape, ambientColor = Glass.Blue, spotColor = Glass.Blue.copy(alpha = 0.6f))
            .clip(shape)
            .background(Color(0xFF1A2A40), shape)
            .background(Color(0x1FFFFFFF), shape)
            .border(1.dp, Glass.Stroke30, shape),
        contentAlignment = Alignment.Center
    ) {
        GIcon(GlassIcons.Key, Color.White, 48.dp)
    }
}

/** Hintergrund von "Entsperren". */
@Composable
fun UnlockBackground(content: @Composable () -> Unit) {
    GlassBackground(blobs = {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            GlowBlob(420.dp, (-15).dp, 60.dp, Glass.Blue, 0.42f, 0.68f)
            GlowBlob(300.dp, maxWidth - 180.dp, maxHeight - 340.dp, Glass.Indigo, 0.30f, 0.70f)
        }
    }) { content() }
}

@Composable
fun UnlockScreen(activity: FragmentActivity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val bioReady = remember { Prefs.bioEnabled(context) && BiometricKey.isAvailable(context) }
    var bioAvailable by remember { mutableStateOf(bioReady) }

    var confirmImport by remember { mutableStateOf(false) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            error = null
            password = ""
            scope.launch {
                try {
                    Vault.importFile(uri)
                } catch (e: Exception) {
                    error = e.message ?: "Datei konnte nicht übernommen werden."
                }
            }
        }
    }

    fun unlockWithPassword() {
        if (busy) return
        busy = true
        error = null
        val chars = password.toCharArray()
        // Vor dem Öffnen merken: nach dem Entsperren verlässt dieser Bildschirm die Ansicht
        if (!Prefs.bioEnabled(context) && !Prefs.bioAsked(context) && BiometricKey.isAvailable(context)) {
            PendingBio.clear()
            PendingBio.password = chars.copyOf()
        }
        scope.launch {
            try {
                Vault.open(chars)
                password = ""
            } catch (e: Exception) {
                PendingBio.clear()
                error = e.message ?: "Entsperren fehlgeschlagen."
            } finally {
                chars.fill('\u0000')
                busy = false
            }
        }
    }

    fun unlockWithFingerprint() {
        if (busy) return
        val cipher = BiometricKey.decryptCipher(context)
        if (cipher == null) {
            bioAvailable = false
            error = "Fingerabdruck wurde geändert. Bitte mit dem Master-Passwort entsperren."
            return
        }
        scope.launch {
            when (val r = BiometricAuth.authenticate(activity, "Qeyvacy entsperren", Vault.fileName(), cipher)) {
                is AuthResult.Success -> {
                    busy = true
                    error = null
                    val c = r.cipher ?: return@launch
                    val pw = try {
                        BiometricKey.readPassword(context, c)
                    } catch (_: Exception) {
                        null
                    }
                    if (pw == null) {
                        busy = false
                        error = "Fingerabdruck-Daten ungültig. Bitte das Master-Passwort verwenden."
                        BiometricKey.disable(context)
                        bioAvailable = false
                        return@launch
                    }
                    try {
                        Vault.open(pw)
                    } catch (e: Exception) {
                        error = e.message
                        if (e.message?.contains("Falsches") == true) {
                            // Master-Passwort wurde woanders geändert
                            BiometricKey.disable(context)
                            bioAvailable = false
                        }
                    } finally {
                        pw.fill('\u0000')
                        busy = false
                    }
                }
                is AuthResult.Error -> error = r.message
                AuthResult.Cancelled -> Unit
            }
        }
    }

    // Beim Öffnen direkt nach dem Fingerabdruck fragen
    LaunchedEffect(Unit) {
        if (bioAvailable) unlockWithFingerprint()
    }

    UnlockBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .navigationBarsPadding()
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
            GlassChip(Vault.fileName(), GlassIcons.File)

            Spacer(Modifier.weight(1f))

            if (bioAvailable) {
                Box(
                    Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(Glass.Blue.copy(alpha = 0.22f), CircleShape)
                        .border(1.dp, Glass.Stroke22, CircleShape)
                        .glassClick("Mit Fingerabdruck entsperren", enabled = !busy) { unlockWithFingerprint() },
                    contentAlignment = Alignment.Center
                ) {
                    GIcon(GlassIcons.Fingerprint, Glass.BlueLight, 46.dp)
                }
                GText(
                    if (busy) "Tresor wird entsperrt …" else "Fingerabdruck auflegen",
                    size = 15.sp,
                    color = Glass.Secondary,
                    modifier = Modifier.padding(top = 14.dp)
                )
            } else if (busy) {
                GText("Tresor wird entsperrt …", size = 15.sp, color = Glass.Secondary)
            }

            Spacer(Modifier.weight(1f))

            ErrorText(error, Modifier.padding(bottom = 12.dp))

            val fieldShape = RoundedCornerShape(16.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .background(Glass.Fill08, fieldShape)
                    .border(1.dp, Glass.Stroke14, fieldShape)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GIcon(GlassIcons.Lock, Glass.Tertiary, 18.dp)
                GlassField(
                    value = password,
                    onValueChange = { password = it },
                    placeholder = "Master-Passwort",
                    password = true,
                    imeAction = ImeAction.Go,
                    onDone = { unlockWithPassword() },
                    modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Glass.Blue, RoundedCornerShape(12.dp))
                        .glassClick("Entsperren", enabled = !busy) { unlockWithPassword() },
                    contentAlignment = Alignment.Center
                ) {
                    GIcon(GlassIcons.ArrowRight, Color.White, 18.dp)
                }
            }
            Box(
                Modifier
                    .padding(top = 16.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .glassClick { if (Vault.isInternal()) confirmImport = true else openFile.launch(arrayOf("*/*")) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                GText("Andere Datei übernehmen", size = 15.sp, weight = FontWeight.Medium, color = Glass.Blue)
            }
        }
    }

    if (confirmImport) {
        GlassDialog(
            title = "Tresor ersetzen?",
            text = "Die gewählte Datei ersetzt den Tresor in der App. Exportiere vorher eine Sicherung, falls du den jetzigen noch brauchst.",
            confirm = "Datei wählen",
            dismiss = "Abbrechen",
            destructive = true,
            onConfirm = {
                confirmImport = false
                openFile.launch(arrayOf("*/*"))
            },
            onDismiss = { confirmImport = false }
        )
    }
}
