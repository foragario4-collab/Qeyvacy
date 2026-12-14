/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bildschirm "Einstellungen" aus dem Entwurf.
 */
package at.qeyvacy.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import at.qeyvacy.app.core.BiometricKey
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.Chevron
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassBackground
import at.qeyvacy.app.ui.GlassCard
import at.qeyvacy.app.ui.GlassField
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.GlassSwitch
import at.qeyvacy.app.ui.GlowBlob
import at.qeyvacy.app.ui.IconRow
import at.qeyvacy.app.ui.LinkButton
import at.qeyvacy.app.ui.PrimaryButton
import at.qeyvacy.app.ui.RowDivider
import at.qeyvacy.app.ui.SectionLabel
import at.qeyvacy.app.ui.SymbolSquare
import at.qeyvacy.app.ui.glassClick
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(activity: FragmentActivity, onBack: () -> Unit, onLicense: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var bio by remember { mutableStateOf(Prefs.bioEnabled(context)) }
    var screenOff by remember { mutableStateOf(Prefs.lockOnScreenOff(context)) }
    var passkeys by remember { mutableStateOf(Prefs.passkeysEnabled(context)) }
    var copyOtp by remember { mutableStateOf(Prefs.copyOtpAfterFill(context)) }
    var minutes by remember { mutableIntStateOf(Prefs.autoLockMinutes(context)) }
    var autofillActive by remember { mutableStateOf(false) }
    var minutesMenu by remember { mutableStateOf(false) }
    var askPassword by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    val bioAvailable = remember { BiometricKey.isAvailable(context) }

    // Autofill-Status bei jeder Rückkehr neu prüfen
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            autofillActive = try {
                context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true
            } catch (_: Exception) {
                false
            }
            bio = Prefs.bioEnabled(context)
        }
    }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) Vault.rememberFile(uri)
    }

    GlassBackground(blobs = {
        GlowBlob(340.dp, (-130).dp, (-90).dp, Glass.Blue, 0.40f)
    }) {
        ScreenColumn(gap = 10.dp) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                LinkButton("Passwörter", withBackChevron = true, onClick = onBack)
            }
            GText("Einstellungen", size = 32.sp, weight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))

            Section("Sicherheit") {
                SwitchRow("Fingerabdruck", "F", Glass.Blue, bio, enabled = bioAvailable) {
                    if (bio) {
                        BiometricKey.disable(context)
                        bio = false
                    } else {
                        askPassword = true
                    }
                }
                RowDivider()
                Box {
                    ValueRow("Automatisch sperren", "T", Glass.Indigo, "$minutes Min") { minutesMenu = true }
                    MaterialTheme(colorScheme = darkColorScheme(surface = Color(0xFF1E2028), surfaceContainer = Color(0xFF1E2028))) {
                        DropdownMenu(expanded = minutesMenu, onDismissRequest = { minutesMenu = false }) {
                            listOf(1, 2, 5, 10, 15, 30).forEach { m ->
                                DropdownMenuItem(
                                    text = { GText("$m Min", size = 15.sp) },
                                    onClick = {
                                        minutes = m
                                        Prefs.setAutoLockMinutes(context, m)
                                        minutesMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
                RowDivider()
                SwitchRow("Sperren bei Display aus", "S", Glass.Graphite, screenOff) {
                    screenOff = !screenOff
                    Prefs.setLockOnScreenOff(context, screenOff)
                }
            }

            Section("Ausfüllen") {
                ValueRow("Autofill-Dienst", "A", Glass.Teal, if (autofillActive) "Aktiv" else "Aus") {
                    val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE)
                        .setData(Uri.parse("package:${context.packageName}"))
                    try {
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
                RowDivider()
                SwitchRow("Passkeys", "P", Glass.Indigo, passkeys) {
                    passkeys = !passkeys
                    Prefs.setPasskeysEnabled(context, passkeys)
                    if (passkeys) {
                        try {
                            context.startActivity(Intent("android.settings.CREDENTIAL_PROVIDER"))
                        } catch (_: Exception) {
                        }
                    }
                }
                RowDivider()
                SwitchRow("2FA-Code kopieren", "#", Glass.Orange, copyOtp) {
                    copyOtp = !copyOtp
                    Prefs.setCopyOtpAfterFill(context, copyOtp)
                }
            }

            Section("Tresor-Datei") {
                ValueRow("Speicherort", "D", Color(0xFF2BB673), Vault.fileName()) {
                    openFile.launch(arrayOf("*/*"))
                }
                RowDivider()
                IconRow(
                    "Jetzt sperren",
                    leading = { SymbolSquare("L", Glass.Graphite) },
                    onClick = { Vault.lock() }
                ) {}
            }

            Section("Darstellung") {
                ValueRow("Design", "G", Glass.Blue, "Glass", showChevron = false) {}
            }

            Section("Info") {
                ValueRow("Nach Update suchen", "U", Glass.Blue, "Version ${at.qeyvacy.app.BuildConfig.VERSION_NAME}") {
                    // Kein Internet in der App: die neueste Version wird im Browser geöffnet
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(at.qeyvacy.app.BuildConfig.RELEASES_URL))
                                .addCategory(Intent.CATEGORY_BROWSABLE)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {
                        android.widget.Toast.makeText(context, "Kein Browser gefunden", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                RowDivider()
                ValueRow("Lizenz & Quellen", "i", Glass.Graphite, "GPL v3", onClick = onLicense)
                RowDivider()
                IconRow(
                    "Datei vergessen",
                    leading = { SymbolSquare("×", Glass.Red) },
                    onClick = { confirmForget = true }
                ) {}
            }
        }
    }

    if (askPassword) {
        PasswordPromptDialog(
            title = "Fingerabdruck aktivieren",
            text = "Bitte das Master-Passwort eingeben. Es wird danach nur verschlüsselt im StrongBox-Chip gesichert.",
            onConfirm = { pw ->
                if (!Vault.verifyPassword(pw)) {
                    pw.fill('\u0000')
                    false
                } else {
                    askPassword = false
                    scope.launch {
                        bio = enableBiometric(activity, pw)
                        pw.fill('\u0000')
                    }
                    true
                }
            },
            onDismiss = { askPassword = false }
        )
    }

    if (confirmForget) {
        GlassDialog(
            title = "Tresor-Datei vergessen?",
            text = "Qeyvacy merkt sich die Datei nicht mehr. Die Datei selbst wird nicht gelöscht.",
            confirm = "Vergessen",
            dismiss = "Abbrechen",
            destructive = true,
            onConfirm = {
                confirmForget = false
                Vault.forgetFile()
            },
            onDismiss = { confirmForget = false }
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    SectionLabel(title, Modifier.padding(top = 6.dp))
    GlassCard(content = content)
}

@Composable
private fun SwitchRow(
    label: String,
    sym: String,
    bg: Color,
    checked: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit
) {
    IconRow(
        label,
        leading = { SymbolSquare(sym, if (enabled) bg else bg.copy(alpha = 0.4f)) },
        onClick = if (enabled) onToggle else null
    ) {
        GlassSwitch(checked && enabled)
    }
}

@Composable
private fun ValueRow(
    label: String,
    sym: String,
    bg: Color,
    value: String,
    showChevron: Boolean = true,
    onClick: () -> Unit
) {
    IconRow(label, leading = { SymbolSquare(sym, bg) }, onClick = onClick) {
        GText(value, size = 15.sp, color = Glass.Tertiary, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        if (showChevron) Chevron()
    }
}

/** Dialog mit Passwortfeld. [onConfirm] liefert false, wenn das Passwort falsch ist. */
@Composable
fun PasswordPromptDialog(
    title: String,
    text: String,
    onConfirm: (CharArray) -> Boolean,
    onDismiss: () -> Unit
) {
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)
    ) {
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier
                .padding(horizontal = 28.dp)
                .fillMaxWidth()
                .background(Color(0xF21E2028), shape)
                .border(1.dp, Glass.Stroke16, shape)
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GText(title, size = 19.sp, weight = FontWeight.Bold, textAlign = TextAlign.Center)
            GText(text, size = 15.sp, color = Glass.Secondary, textAlign = TextAlign.Center, lineHeight = 21.sp)
            val fieldShape = RoundedCornerShape(14.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .background(Glass.Fill08, fieldShape)
                    .border(1.dp, Glass.Stroke14, fieldShape)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GIcon(GlassIcons.Lock, Glass.Tertiary, 18.dp)
                GlassField(
                    value = value,
                    onValueChange = { value = it; error = null },
                    placeholder = "Master-Passwort",
                    password = true,
                    imeAction = ImeAction.Done,
                    modifier = Modifier.weight(1f)
                )
            }
            ErrorText(error)
            PrimaryButton("Weiter", height = 50.dp, radius = 14.dp, fontSize = 16.sp) {
                val ok = onConfirm(value.toCharArray())
                if (!ok) error = "Falsches Master-Passwort." else value = ""
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .glassClick(onClick = onDismiss)
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                GText("Abbrechen", size = 16.sp, weight = FontWeight.Medium, color = Glass.Blue)
            }
        }
    }
}
