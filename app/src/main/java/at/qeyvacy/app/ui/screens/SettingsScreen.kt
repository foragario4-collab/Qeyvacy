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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.collectAsState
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
import at.qeyvacy.app.core.Updater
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
    var kbSuggest by remember { mutableStateOf(Prefs.kbBool(context, "suggest")) }
    var kbAuto by remember { mutableStateOf(Prefs.kbBool(context, "autocorrect")) }
    var kbSwipe by remember { mutableStateOf(Prefs.kbBool(context, "swipe")) }
    var kbLearn by remember { mutableStateOf(Prefs.kbBool(context, "learn")) }
    var kbNumRow by remember { mutableStateOf(Prefs.kbBool(context, "numrow", false)) }
    var confirmClearWords by remember { mutableStateOf(false) }
    var kbMic by remember { mutableStateOf(Prefs.kbBool(context, "mic", true)) }
    var voiceReady by remember { mutableStateOf(at.qeyvacy.app.voice.VoiceModel.isInstalled(context)) }
    var voiceLang by remember { mutableStateOf(Prefs.voiceLang(context)) }
    var voiceLangMenu by remember { mutableStateOf(false) }
    var confirmDeleteVoice by remember { mutableStateOf(false) }
    // Nach der Einrichtung (eigenes Fenster) den Status neu lesen
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) voiceReady = at.qeyvacy.app.voice.VoiceModel.isInstalled(context)
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    var kbSize by remember { mutableStateOf(Prefs.kbSize(context)) }
    var kbGap by remember { mutableStateOf(Prefs.kbGap(context)) }
    var minutes by remember { mutableIntStateOf(Prefs.autoLockMinutes(context)) }
    var autofillActive by remember { mutableStateOf(false) }
    val vanadium = at.qeyvacy.app.core.BrowserAutofill.VANADIUM
    val hasVanadium = remember { at.qeyvacy.app.core.BrowserAutofill.isInstalled(context, vanadium) }
    var vanadiumOn by remember { mutableStateOf<Boolean?>(null) }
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
            if (hasVanadium) vanadiumOn = at.qeyvacy.app.core.BrowserAutofill.isOn(context, vanadium)
        }
    }

    var internal by remember { mutableStateOf(Vault.isInternal()) }
    var updateBusy by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf<Float?>(null) }
    var updateOffer by remember { mutableStateOf<Updater.Release?>(null) }
    var autoUpdate by remember { mutableStateOf(Prefs.autoUpdate(context)) }
    var lastBackup by remember { mutableStateOf(Prefs.lastBackup(context)) }
    var confirmImport by remember { mutableStateOf(false) }
    var confirmMove by remember { mutableStateOf(false) }
    fun toast(text: String) =
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                Vault.importFile(uri)
            } catch (e: Exception) {
                toast(e.message ?: "Datei konnte nicht übernommen werden.")
            }
        }
    }

    val mirrorState by at.qeyvacy.app.core.VaultMirror.state.collectAsState()
    var mirrorDialog by remember { mutableStateOf(false) }
    var mirrorChoose by remember { mutableStateOf(false) }
    /** Datei mit anderem Master-Passwort: danach fragen. Leere Adresse = schon verknüpfte Datei. */
    var mergeAsk by remember { mutableStateOf<Uri?>(null) }
    var mergeWrong by remember { mutableStateOf(false) }
    var mergeBusy by remember { mutableStateOf(false) }
    fun mergeMirror(uri: Uri?, password: CharArray? = null) {
        if (mergeBusy) return
        mergeBusy = true
        scope.launch {
            try {
                val added = Vault.mergeAndLink(uri, password)
                toast(
                    when (added) {
                        0 -> "Fertig – App und Datei sind gleich"
                        1 -> "Fertig – 1 Eintrag aus der Datei dazugekommen"
                        else -> "Fertig – $added Einträge aus der Datei dazugekommen"
                    }
                )
            } catch (_: Vault.OtherPasswordException) {
                mergeWrong = false
                mergeAsk = uri ?: Uri.EMPTY
            } catch (e: Exception) {
                if (password != null && e.message == "Falsches Master-Passwort.") {
                    mergeWrong = true
                    mergeAsk = uri ?: Uri.EMPTY
                } else toast(e.message ?: "Zusammenführen fehlgeschlagen.")
            } finally {
                password?.fill('\u0000')
                mergeBusy = false
            }
        }
    }
    fun linkMirror(uri: Uri?) {
        if (uri != null) mergeMirror(uri)
    }
    val mirrorExisting = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> linkMirror(uri) }
    val mirrorNew = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? -> linkMirror(uri) }

    val exportFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                Vault.exportTo(uri)
                lastBackup = Prefs.lastBackup(context)
                toast("Sicherung gespeichert")
            } catch (e: Exception) {
                toast(e.message ?: "Sicherung fehlgeschlagen.")
            }
        }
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
                if (hasVanadium) {
                    RowDivider()
                    ValueRow("Autofill in Vanadium", "V", Glass.Blue, when (vanadiumOn) {
                        true -> "Aktiv"
                        false -> "Aus"
                        null -> "Öffnen"
                    }) { at.qeyvacy.app.core.BrowserAutofill.openSettings(context, vanadium) }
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
                ValueRow(
                    "Speicherort", "D", Color(0xFF2BB673),
                    if (internal) "In der App" else Vault.fileName(),
                    showChevron = !internal
                ) {
                    if (!internal) confirmMove = true
                }
                if (internal) {
                    RowDivider()
                    ValueRow(
                        "Auch in Datei speichern", "K", Glass.Teal,
                        if (mergeBusy) "Moment …" else when (mirrorState) {
                            at.qeyvacy.app.core.VaultMirror.State.OFF -> "Aus"
                            at.qeyvacy.app.core.VaultMirror.State.OK -> "Aktuell"
                            at.qeyvacy.app.core.VaultMirror.State.CHANGED -> "Prüfen"
                            at.qeyvacy.app.core.VaultMirror.State.ERROR -> "Fehler"
                        }
                    ) {
                        if (mirrorState == at.qeyvacy.app.core.VaultMirror.State.OFF) mirrorChoose = true else mirrorDialog = true
                    }
                }
                RowDivider()
                ValueRow(
                    "Sicherung exportieren", "S", Glass.Blue,
                    if (lastBackup > 0L) java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.GERMANY)
                        .format(java.util.Date(lastBackup)) else "Noch nie"
                ) {
                    val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
                    exportFile.launch("Qeyvacy-Sicherung-$date.kdbx")
                }
                RowDivider()
                IconRow(
                    "Andere Datei übernehmen",
                    leading = { SymbolSquare("↓", Glass.Orange) },
                    onClick = { confirmImport = true }
                ) { Chevron() }
                RowDivider()
                IconRow(
                    "Jetzt sperren",
                    leading = { SymbolSquare("L", Glass.Graphite) },
                    onClick = { Vault.lock() }
                ) {}
            }

            GText(
                if (mirrorState == at.qeyvacy.app.core.VaultMirror.State.OFF)
                    "Der Tresor liegt geschützt in der App und wird beim Deinstallieren mit gelöscht. " +
                        "Schalte „Auch in Datei speichern“ ein, dann bleibt immer eine aktuelle Datei erhalten."
                else
                    "Jede Änderung wird in der App und verschlüsselt in „${Prefs.mirrorName(context) ?: "Tresor.kdbx"}“ gespeichert. " +
                        "Kopiere die Datei ab und zu auf ein anderes Gerät, falls das Handy verloren geht.",
                size = 13.sp,
                color = Glass.Tertiary,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            Section("Tastatur") {
                IconRow(
                    "Qeyvacy-Tastatur einschalten",
                    leading = { SymbolSquare("T", Glass.Blue) },
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {
                        }
                    }
                ) { Chevron() }
                RowDivider()
                // Live-Vorschau: zeigt sofort, wie die Tastatur mit den Einstellungen aussieht
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    at.qeyvacy.app.ime.KeyboardPreview(kbSize, kbGap, kbNumRow)
                }
                RowDivider()
                IconRow("Tastengröße", leading = { SymbolSquare("G", Glass.Graphite) }) {
                    StepButton("−", enabled = kbSize > 0) {
                        kbSize--
                        Prefs.setKbSize(context, kbSize)
                    }
                    GText(
                        at.qeyvacy.app.ime.KbSizing.SIZE_NAMES[kbSize],
                        size = 15.sp,
                        color = Glass.Tertiary,
                        maxLines = 1,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.width(84.dp)
                    )
                    StepButton("+", enabled = kbSize < 4) {
                        kbSize++
                        Prefs.setKbSize(context, kbSize)
                    }
                }
                RowDivider()
                IconRow("Tastenabstand", leading = { SymbolSquare("↔", Glass.Teal) }) {
                    StepButton("−", enabled = kbGap > 0) {
                        kbGap--
                        Prefs.setKbGap(context, kbGap)
                    }
                    GText(
                        at.qeyvacy.app.ime.KbSizing.GAP_NAMES[kbGap],
                        size = 15.sp,
                        color = Glass.Tertiary,
                        maxLines = 1,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.width(84.dp)
                    )
                    StepButton("+", enabled = kbGap < 4) {
                        kbGap++
                        Prefs.setKbGap(context, kbGap)
                    }
                }
                RowDivider()
                SwitchRow("Zahlenreihe oben", "1", Glass.Graphite, kbNumRow) {
                    kbNumRow = !kbNumRow
                    Prefs.setKbBool(context, "numrow", kbNumRow)
                }
                RowDivider()
                SwitchRow("Wortvorschläge", "W", Glass.Blue, kbSuggest) {
                    kbSuggest = !kbSuggest
                    Prefs.setKbBool(context, "suggest", kbSuggest)
                }
                RowDivider()
                SwitchRow("Autokorrektur", "A", Glass.Orange, kbAuto) {
                    kbAuto = !kbAuto
                    Prefs.setKbBool(context, "autocorrect", kbAuto)
                }
                RowDivider()
                SwitchRow("Wisch-Tippen", "~", Glass.Teal, kbSwipe) {
                    kbSwipe = !kbSwipe
                    Prefs.setKbBool(context, "swipe", kbSwipe)
                }
                RowDivider()
                SwitchRow("Neue Wörter lernen", "L", Color(0xFF2BB673), kbLearn) {
                    kbLearn = !kbLearn
                    Prefs.setKbBool(context, "learn", kbLearn)
                }
                RowDivider()
                IconRow(
                    "Gelernte Wörter löschen",
                    leading = { SymbolSquare("×", Glass.Red) },
                    onClick = { confirmClearWords = true }
                ) {}
            }

            Section("Spracheingabe") {
                SwitchRow("Mikrofon-Taste", "M", Glass.Red, kbMic) {
                    kbMic = !kbMic
                    Prefs.setKbBool(context, "mic", kbMic)
                }
                RowDivider()
                Box {
                    ValueRow("Sprache", "D", Glass.Blue, at.qeyvacy.app.voice.VoiceModel.LANGUAGES[voiceLang] ?: "") { voiceLangMenu = true }
                    MaterialTheme(colorScheme = darkColorScheme(surface = Color(0xFF1E2028), surfaceContainer = Color(0xFF1E2028))) {
                        DropdownMenu(expanded = voiceLangMenu, onDismissRequest = { voiceLangMenu = false }) {
                            at.qeyvacy.app.voice.VoiceModel.LANGUAGES.forEach { (code, name) ->
                                DropdownMenuItem(
                                    text = { GText(name, size = 15.sp) },
                                    onClick = {
                                        voiceLang = code
                                        Prefs.setVoiceLang(context, code)
                                        voiceReady = at.qeyvacy.app.voice.VoiceModel.isInstalled(context)
                                        voiceLangMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
                RowDivider()
                ValueRow(
                    "Sprachmodell",
                    "S",
                    Glass.Teal,
                    if (voiceReady) "Geladen" else "Laden (${at.qeyvacy.app.voice.VoiceModel.specFor(voiceLang).totalMb} MB)"
                ) {
                    if (voiceReady) confirmDeleteVoice = true
                    else try {
                        context.startActivity(Intent(context, at.qeyvacy.app.voice.VoiceSetupActivity::class.java))
                    } catch (_: Exception) {
                    }
                }
            }

            GText(
                "Mit fester Sprache schreibt die Spracheingabe immer in dieser Sprache. „Automatisch“ erkennt 25 Sprachen selbst. „TinyASR“ ist klein und zeigt den Text schon beim Sprechen, macht aber etwas mehr Fehler. Erkannt wird nur auf diesem Handy – Audio wird nie gespeichert oder gesendet. In Passwortfeldern gibt es kein Mikrofon.",
                size = 13.sp,
                color = Glass.Tertiary,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            GText(
                "Die Tastatur sendet nichts und lernt nie aus Passwortfeldern. Gelernte Wörter bleiben verschlüsselt auf diesem Handy.",
                size = 13.sp,
                color = Glass.Tertiary,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            Section("Darstellung") {
                ValueRow("Design", "G", Glass.Blue, "Glass", showChevron = false) {}
            }

            Section("Info") {
                ValueRow(
                    "Nach Update suchen", "U", Glass.Blue,
                    when {
                        updateBusy && (updateProgress ?: 0f) >= 1f -> "Installiert …"
                        updateBusy && updateProgress != null -> "Lädt ${(updateProgress!! * 100).toInt()} %"
                        updateBusy -> "Prüfe …"
                        else -> "Version ${at.qeyvacy.app.BuildConfig.VERSION_NAME}"
                    },
                    showChevron = !updateBusy
                ) {
                    if (updateBusy || Updater.running) return@ValueRow
                    updateBusy = true
                    updateProgress = null
                    scope.launch {
                        try {
                            // Gibt es eine neue Version, wird sie gleich geladen und installiert – ohne Zwischenfrage
                            Prefs.setLastUpdateCheck(context, System.currentTimeMillis())
                            val updated = Updater.updateNow(
                                context,
                                progress = { p ->
                                    if (updateProgress == null || (p * 100).toInt() != (updateProgress!! * 100).toInt()) updateProgress = p
                                }
                            )
                            if (!updated) toast("Qeyvacy ist aktuell")
                        } catch (e: Exception) {
                            toast(e.message ?: "Update fehlgeschlagen.")
                        } finally {
                            updateBusy = false
                            updateProgress = null
                        }
                    }
                }
                RowDivider()
                SwitchRow("Automatisch aktualisieren", "A", Glass.Blue, autoUpdate) {
                    autoUpdate = !autoUpdate
                    Prefs.setAutoUpdate(context, autoUpdate)
                }
                RowDivider()
                ValueRow("Lizenz & Quellen", "i", Glass.Graphite, "GPL v3", onClick = onLicense)
                if (!internal) {
                    RowDivider()
                    IconRow(
                        "Datei vergessen",
                        leading = { SymbolSquare("×", Glass.Red) },
                        onClick = { confirmForget = true }
                    ) {}
                }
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

    updateOffer?.let { release ->
        GlassDialog(
            title = "Update verfügbar",
            text = "Version ${release.versionName} ist da. Sie wird von GitHub geladen, die Signatur wird geprüft, danach fragt Android noch einmal nach.",
            confirm = "Installieren",
            dismiss = "Später",
            onConfirm = {
                updateOffer = null
                updateBusy = true
                updateProgress = 0f
                scope.launch {
                    try {
                        val apk = Updater.download(context, release) { p ->
                            if ((p * 100).toInt() != ((updateProgress ?: 0f) * 100).toInt()) updateProgress = p
                        }
                        Updater.install(context, apk)
                    } catch (e: Exception) {
                        toast(e.message ?: "Update fehlgeschlagen.")
                    } finally {
                        updateBusy = false
                        updateProgress = null
                    }
                }
            },
            onDismiss = { updateOffer = null }
        )
    }

    if (confirmClearWords) {
        GlassDialog(
            title = "Gelernte Wörter löschen?",
            text = "Alle Wörter, die die Qeyvacy-Tastatur gelernt hat, werden gelöscht.",
            confirm = "Löschen",
            dismiss = "Abbrechen",
            destructive = true,
            onConfirm = {
                confirmClearWords = false
                at.qeyvacy.app.ime.UserWords.clear(context)
                toast("Gelernte Wörter gelöscht")
            },
            onDismiss = { confirmClearWords = false }
        )
    }

    if (confirmDeleteVoice) {
        GlassDialog(
            title = "Sprachmodell löschen?",
            text = "Gibt den Speicher frei. Für die Spracheingabe muss es dann wieder geladen werden.",
            confirm = "Löschen",
            dismiss = "Abbrechen",
            destructive = true,
            onConfirm = {
                confirmDeleteVoice = false
                at.qeyvacy.app.voice.VoiceModel.current(context).delete(context)
                voiceReady = false
                toast("Sprachmodell gelöscht")
            },
            onDismiss = { confirmDeleteVoice = false }
        )
    }

    if (confirmImport) {
        GlassDialog(
            title = "Tresor ersetzen?",
            text = "Die gewählte .kdbx-Datei wird in die App übernommen und ersetzt den jetzigen Tresor. Änderungen werden danach auch in diese Datei gespeichert. Exportiere vorher eine Sicherung, falls du ihn noch brauchst.",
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

    if (mirrorChoose) {
        GlassDialog(
            title = "Auch in Datei speichern",
            text = "Eine vorhandene Datei wird mit der App zusammengeführt: Es geht nichts verloren, danach haben beide alle Einträge. Bei gleichen Einträgen gilt die neuere Version.",
            confirm = "Neue Datei",
            dismiss = "Vorhandene",
            onConfirm = {
                mirrorChoose = false
                mirrorNew.launch("Qeyvacy.kdbx")
            },
            onCancel = { mirrorChoose = false },
            onDismiss = {
                mirrorChoose = false
                mirrorExisting.launch(arrayOf("*/*"))
            }
        )
    }

    mergeAsk?.let { ask ->
        PasswordPromptDialog(
            title = if (mergeWrong) "Falsches Passwort" else "Passwort der Datei",
            text = "Diese Datei hat ein anderes Master-Passwort als die App. Danach gilt für beide das Passwort aus der App.",
            onConfirm = { pw ->
                mergeAsk = null
                mergeMirror(ask.takeIf { it != Uri.EMPTY }, pw)
                true
            },
            onDismiss = { mergeAsk = null }
        )
    }

    if (mirrorDialog) {
        val name = Prefs.mirrorName(context) ?: "Tresor.kdbx"
        val ok = mirrorState == at.qeyvacy.app.core.VaultMirror.State.OK
        GlassDialog(
            title = name,
            text = when (mirrorState) {
                at.qeyvacy.app.core.VaultMirror.State.CHANGED ->
                    "Die Datei wurde außerhalb von Qeyvacy geändert. Beim Zusammenführen bleibt beides erhalten, bei gleichen Einträgen gilt die neuere Version."
                at.qeyvacy.app.core.VaultMirror.State.ERROR ->
                    "Die Datei konnte nicht gespeichert werden. Vielleicht wurde sie verschoben oder gelöscht. In der App ist alles sicher gespeichert."
                else -> "Die Datei ist auf dem gleichen Stand wie die App."
            },
            confirm = if (ok) "Fertig" else if (mirrorState == at.qeyvacy.app.core.VaultMirror.State.CHANGED) "Zusammenführen" else "Nochmal",
            dismiss = "Ausschalten",
            onConfirm = {
                mirrorDialog = false
                if (mirrorState == at.qeyvacy.app.core.VaultMirror.State.CHANGED) mergeMirror(null)
                else if (!ok) scope.launch {
                    toast(
                        if (Vault.syncFile() == at.qeyvacy.app.core.VaultMirror.State.OK) "Datei ist aktuell"
                        else "Die Datei konnte nicht gespeichert werden."
                    )
                }
            },
            onCancel = { mirrorDialog = false },
            onDismiss = {
                mirrorDialog = false
                Vault.unlinkFile()
            }
        )
    }

    if (confirmMove) {
        GlassDialog(
            title = "In die App übernehmen?",
            text = "Der Tresor wird in den privaten Speicher der App kopiert. Die bisherige Datei bleibt als Sicherung liegen.",
            confirm = "Übernehmen",
            dismiss = "Abbrechen",
            onConfirm = {
                confirmMove = false
                scope.launch {
                    try {
                        Vault.moveIntoApp()
                        internal = Vault.isInternal()
                        toast("Tresor ist jetzt in der App")
                    } catch (e: Exception) {
                        toast(e.message ?: "Übernehmen fehlgeschlagen.")
                    }
                }
            },
            onDismiss = { confirmMove = false }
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

/** Runder Plus/Minus-Knopf für Stufen. */
@Composable
private fun StepButton(sym: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = androidx.compose.foundation.shape.CircleShape
    Box(
        Modifier
            .size(32.dp)
            .clip(shape)
            .background(Glass.Fill08, shape)
            .then(if (enabled) Modifier.glassClick(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        GText(sym, size = 18.sp, weight = FontWeight.SemiBold, color = if (enabled) Glass.Blue else Glass.Quaternary)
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
