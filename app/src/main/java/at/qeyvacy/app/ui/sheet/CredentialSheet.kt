/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Glas-Blatt "Ausfüllen mit Fingerabdruck" aus dem Entwurf.
 * Wird für Autofill und für Passkeys verwendet.
 */
package at.qeyvacy.app.ui.sheet

import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import at.qeyvacy.app.core.EntryItem
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.QuickUnlock
import at.qeyvacy.app.core.Requester
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassField
import at.qeyvacy.app.ui.PrimaryButton
import at.qeyvacy.app.core.PasswordTools
import at.qeyvacy.app.core.Matching
import at.qeyvacy.app.autofill.PageMemory
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.LetterTile
import at.qeyvacy.app.ui.RowDivider
import at.qeyvacy.app.ui.glassClick
import at.qeyvacy.app.ui.screens.ErrorText
import at.qeyvacy.app.ui.screens.entryColor
import kotlinx.coroutines.launch

object SheetHost {
    /** Hintergrund hinter dem Blatt weichzeichnen (wenn das System es erlaubt). */
    fun applyWindowBlur(activity: FragmentActivity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (activity.windowManager.isCrossWindowBlurEnabled) {
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    activity.window.attributes = activity.window.attributes.apply { blurBehindRadius = 40 }
                }
            } catch (_: Exception) {
            }
        }
    }
}

private enum class Phase { MAIN, PICK, NEW, BUSY }

/**
 * @param candidates passende Einträge (wird erst nach dem Entsperren abgefragt)
 * @param allowOtherAccounts ob ein beliebiger anderer Eintrag gewählt werden darf
 * @param onChosen wird nach erfolgreicher Bestätigung aufgerufen (zweiter Wert: von Hand gewählt)
 */
@Composable
fun CredentialSheet(
    activity: FragmentActivity,
    targetName: String,
    @Suppress("UNUSED_PARAMETER") requester: Requester?,
    subtitleFor: (EntryItem) -> String,
    candidates: () -> List<EntryItem>,
    onChosen: suspend (EntryItem, Boolean) -> Unit,
    onClose: () -> Unit,
    title: String = "Bei $targetName anmelden?",
    untrustedHint: String? = null,
    /** Knopf unter dem Hinweis, z. B. „In Vanadium einschalten“ */
    hintAction: String? = null,
    onHintAction: () -> Unit = {},
    allowOtherAccounts: Boolean = true,
    otherFilter: (EntryItem) -> Boolean = { it.hasPassword },
    /** Nach dem Entsperren passt nichts und andere Konten sind nicht erlaubt */
    onNone: (() -> Unit)? = null,
    /** Schnell wie am iPhone: nur der Fingerabdruck-Dialog des Systems, Blatt nur wenn gewählt werden muss. */
    express: Boolean = false,
    /** Neues Konto anlegen (Titel, Benutzername, Passwort) – null blendet „Neues Konto“ aus. */
    onCreate: (suspend (Matching.NewAccount) -> EntryItem?)? = null,
    /** Website ist unbekannt (Browser über die Tastatur) → im neuen Konto danach fragen */
    askWebsite: Boolean = false,
    /** Vorschläge für ein neues Konto: Name, Website und was auf der Seite schon getippt wurde */
    newAccountTitle: String? = null,
    suggestedWebsite: String = "",
    suggestion: () -> PageMemory.Suggestion = { PageMemory.Suggestion("", "") },
    /** Bekannte Website, wird in der Auswahl angezeigt */
    site: String? = null,
    /** Auch bei genau einem Treffer erst wählen lassen */
    alwaysPick: Boolean = false,
    /** Ohne passendes Konto gleich das Formular „Neues Konto“ zeigen */
    startWithNew: () -> Boolean = { false }
) {
    val scope = rememberCoroutineScope()
    var unlocked by remember { mutableStateOf(Vault.isUnlocked) }
    var authorized by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(Phase.MAIN) }
    var list by remember { mutableStateOf(if (Vault.isUnlocked) sortByRecent(activity, candidates()) else emptyList()) }
    // Mehrere passende Konten im Schnellmodus: erst wählen lassen, nicht einfach das erste nehmen
    var selected by remember { mutableStateOf(if (alwaysPick || (express && list.size > 1)) null else list.firstOrNull()) }
    var manual by remember { mutableStateOf(false) }
    var needPassword by remember {
        mutableStateOf(
            !QuickUnlock.biometricReady(activity) || (!Vault.isUnlocked && !Prefs.bioEnabled(activity))
        )
    }
    var wantPick by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    // Neues Konto
    var newTitle by remember { mutableStateOf(targetName) }
    var newUser by remember { mutableStateOf("") }
    var newEmail by remember { mutableStateOf("") }
    var showEmail by remember { mutableStateOf(false) }
    var newWebsite by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf(PasswordTools.generate(20, true, true, true)) }

    BackHandler {
        when (phase) {
            Phase.NEW -> phase = Phase.PICK
            Phase.PICK -> if (express) onClose() else phase = Phase.MAIN
            else -> onClose()
        }
    }

    fun openNew() {
        val s = suggestion()
        newTitle = newAccountTitle ?: targetName
        newWebsite = suggestedWebsite
        newUser = s.username.ifBlank { Matching.commonUsername() }
        newEmail = s.email
        showEmail = s.email.isNotBlank()
        newPassword = PasswordTools.generate(20, true, true, true)
        error = null
        phase = Phase.NEW
    }

    fun openPick() {
        if (onNone != null && !allowOtherAccounts && list.isEmpty()) onNone()
        else if (onCreate != null && list.isEmpty() && startWithNew()) openNew() else phase = Phase.PICK
    }

    suspend fun afterAuthorized() {
        authorized = true
        if (!unlocked) {
            unlocked = true
            list = sortByRecent(activity, candidates())
            val sel = selected
            when {
                wantPick -> {
                    wantPick = false
                    phase = Phase.PICK
                }
                sel != null -> {
                    phase = Phase.BUSY
                    onChosen(sel, manual)
                }
                list.size == 1 && !alwaysPick -> {
                    phase = Phase.BUSY
                    onChosen(list.first(), false)
                }
                else -> {
                    selected = if (alwaysPick) null else list.firstOrNull()
                    openPick()
                }
            }
        } else {
            val sel = selected
            if (sel != null) {
                phase = Phase.BUSY
                onChosen(sel, manual)
            } else {
                openPick()
            }
        }
    }

    fun authorize() {
        if (phase == Phase.BUSY) return
        error = null
        scope.launch {
            val previous = phase
            phase = Phase.BUSY
            when (val r = QuickUnlock.authorize(activity, title, targetName)) {
                QuickUnlock.Result.Ok -> afterAuthorized()
                QuickUnlock.Result.Cancelled -> if (express && previous != Phase.PICK) onClose() else phase = previous
                is QuickUnlock.Result.NeedPassword -> {
                    needPassword = true
                    error = r.message
                    phase = previous
                }
                is QuickUnlock.Result.Error -> {
                    error = r.message
                    phase = previous
                }
            }
        }
    }

    fun submitPassword() {
        if (phase == Phase.BUSY) return
        val chars = password.toCharArray()
        password = ""
        scope.launch {
            val previous = phase
            phase = Phase.BUSY
            when (val r = QuickUnlock.withPassword(chars)) {
                QuickUnlock.Result.Ok -> afterAuthorized()
                is QuickUnlock.Result.Error -> {
                    error = r.message
                    phase = previous
                }
                else -> phase = previous
            }
        }
    }

    // Wenn offen und genau ein Treffer: sofort nach dem Fingerabdruck fragen
    LaunchedEffect(Unit) {
        if (unlocked && list.isNotEmpty() && QuickUnlock.biometricReady(activity)) authorize()
        else if (!unlocked && Prefs.bioEnabled(activity) && QuickUnlock.biometricReady(activity)) authorize()
        else if (express && unlocked) openPick()
    }

    // Im Schnellmodus bleibt das Fenster unsichtbar, solange nur der Fingerabdruck läuft
    val sheetVisible = !express || phase == Phase.PICK || phase == Phase.NEW || needPassword || error != null
    if (!sheetVisible) return

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x47000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClose() }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .padding(8.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val shape = RoundedCornerShape(38.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Color(0xE61E2028), shape)
                    .border(1.dp, Glass.Stroke16, shape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 5.dp)
                        .background(Color(0x4DFFFFFF), RoundedCornerShape(3.dp))
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .background(
                                    Brush.verticalGradient(listOf(Color(0xFF3B9BFF), Color(0xFF0A6FE0))),
                                    RoundedCornerShape(7.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            GIcon(GlassIcons.KeySmall, Color.White, 14.dp)
                        }
                        GText("Qeyvacy", size = 14.sp, weight = FontWeight.SemiBold, color = Glass.Secondary)
                    }
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Glass.Fill12, CircleShape)
                            .glassClick("Schließen", onClick = onClose),
                        contentAlignment = Alignment.Center
                    ) {
                        GIcon(GlassIcons.Close, Color(0xCCEBEBF5), 12.dp)
                    }
                }

                if (phase == Phase.NEW) {
                    NewAccount(
                        title = newTitle,
                        onTitle = { newTitle = it },
                        user = newUser,
                        onUser = { newUser = it },
                        email = if (showEmail) newEmail else null,
                        onEmail = { newEmail = it },
                        onOther = {
                            error = null
                            phase = Phase.PICK
                        },
                        website = if (askWebsite) newWebsite else null,
                        onWebsite = { newWebsite = it },
                        password = newPassword,
                        onRegenerate = { newPassword = PasswordTools.generate(20, true, true, true) },
                        error = error
                    ) {
                        val create = onCreate ?: return@NewAccount
                        if (newTitle.isBlank()) {
                            error = "Bitte einen Namen eingeben."
                            return@NewAccount
                        }
                        if (askWebsite && newWebsite.isNotBlank() && Matching.websiteHost(newWebsite) == null) {
                            error = "Bitte die Website so eingeben: bolt.eu"
                            return@NewAccount
                        }
                        error = null
                        phase = Phase.BUSY
                        scope.launch {
                            val item = try {
                                create(
                                    Matching.NewAccount(
                                        newTitle, newUser, if (showEmail) newEmail else "", newPassword,
                                        if (askWebsite) newWebsite else null
                                    )
                                )
                            } catch (e: Exception) {
                                error = e.message ?: "Speichern fehlgeschlagen."
                                null
                            }
                            if (item == null) {
                                if (error == null) error = "Speichern fehlgeschlagen."
                                phase = Phase.NEW
                            } else {
                                // Schon verknüpft → als „passend“ ausfüllen
                                onChosen(item, false)
                            }
                        }
                    }
                } else if (phase == Phase.PICK) {
                    PickList(
                        unlockedList = list,
                        allowOther = allowOtherAccounts,
                        otherFilter = otherFilter,
                        query = query,
                        onQuery = { query = it },
                        subtitleFor = subtitleFor,
                        hint = untrustedHint,
                        hintAction = hintAction,
                        onHintAction = onHintAction,
                        nameHint = targetName,
                        site = site,
                        onNew = if (onCreate != null) ({ openNew() }) else null
                    ) { item, isManual ->
                        selected = item
                        manual = isManual
                        if (authorized) {
                            phase = Phase.BUSY
                            scope.launch { onChosen(item, isManual) }
                        } else {
                            phase = Phase.MAIN
                            authorize()
                        }
                    }
                } else {
                    GText(
                        if (unlocked && list.isEmpty() && selected == null) "Kein passendes Konto für $targetName" else title,
                        size = 20.sp,
                        weight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    untrustedHint?.let {
                        GText(it, size = 13.sp, color = Glass.Orange, textAlign = TextAlign.Center)
                    }

                    // Konto-Zeile
                    val sel = selected
                    val rowShape = RoundedCornerShape(18.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(Glass.Fill08, rowShape)
                            .border(1.dp, Glass.Stroke14, rowShape)
                            .glassClick(enabled = phase != Phase.BUSY) {
                                if (sel == null && unlocked) phase = Phase.PICK else authorize()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (sel != null) {
                            LetterTile(sel.letter, entryColor(sel), 38.dp, 11.dp, 17.sp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                GText(sel.username.ifBlank { sel.title }, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
                                GText(subtitleFor(sel), size = 13.sp, color = Glass.Tertiary, maxLines = 1)
                            }
                        } else {
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .background(Glass.Fill12, RoundedCornerShape(11.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                GIcon(GlassIcons.Lock, Glass.Secondary, 18.dp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                GText(
                                    if (unlocked) "Konto auswählen" else "Tresor gesperrt",
                                    size = 16.sp,
                                    weight = FontWeight.SemiBold
                                )
                                GText(
                                    if (unlocked) "Kein Eintrag passt genau" else "Mit Fingerabdruck entsperren",
                                    size = 13.sp,
                                    color = Glass.Tertiary
                                )
                            }
                        }
                    }

                    ErrorText(error)

                    if (needPassword) {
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
                                onDone = { submitPassword() },
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Glass.Blue, RoundedCornerShape(12.dp))
                                    .glassClick("Bestätigen") { submitPassword() },
                                contentAlignment = Alignment.Center
                            ) {
                                GIcon(GlassIcons.ArrowRight, Color.White, 18.dp)
                            }
                        }
                    } else {
                        // Der Fingerabdruck-Dialog kommt vom System – hier nur ein schlichter Knopf zum Ausfüllen
                        Box(
                            Modifier
                                .padding(top = 4.dp)
                                .fillMaxWidth()
                                .height(50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Glass.Blue, RoundedCornerShape(14.dp))
                                .glassClick("Ausfüllen", enabled = phase != Phase.BUSY) { authorize() },
                            contentAlignment = Alignment.Center
                        ) {
                            GText(
                                if (phase == Phase.BUSY) "Einen Moment …" else if (unlocked) "Ausfüllen" else "Entsperren",
                                size = 17.sp,
                                weight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }

                    if (allowOtherAccounts || list.size > 1) {
                        Box(
                            Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .glassClick(enabled = phase != Phase.BUSY) {
                                    if (unlocked) phase = Phase.PICK else {
                                        selected = null
                                        wantPick = true
                                        if (needPassword) error = "Bitte zuerst das Master-Passwort eingeben." else authorize()
                                    }
                                }
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            GText("Anderes Konto wählen", size = 15.sp, weight = FontWeight.Medium, color = Glass.Blue)
                        }
                    }
                }
            }
        }
    }
}

private fun sortByRecent(activity: FragmentActivity, items: List<EntryItem>): List<EntryItem> {
    val recent = Prefs.recentIds(activity)
    return items.sortedBy { item ->
        val i = recent.indexOf(item.id.toString())
        if (i < 0) Int.MAX_VALUE else i
    }
}

@Composable
private fun PickList(
    unlockedList: List<EntryItem>,
    allowOther: Boolean,
    otherFilter: (EntryItem) -> Boolean,
    query: String,
    onQuery: (String) -> Unit,
    subtitleFor: (EntryItem) -> String,
    hint: String?,
    hintAction: String?,
    onHintAction: () -> Unit,
    nameHint: String = "",
    site: String? = null,
    onNew: (() -> Unit)? = null,
    onPick: (EntryItem, Boolean) -> Unit
) {
    val matches = unlockedList
    val pickerContext = androidx.compose.ui.platform.LocalContext.current
    val recent = remember { Prefs.recentIds(pickerContext) }
    val others = if (allowOther) {
        val q = query.trim().lowercase()
        val target = nameHint.trim().lowercase()
        Vault.entries.value
            .filter { e -> otherFilter(e) && matches.none { it.id == e.id } }
            .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.username.lowercase().contains(q) || it.host?.contains(q) == true }
            // Einträge, deren Name zur App passt (z. B. „N26“), stehen ganz oben,
            // danach die zuletzt benutzten (hilft im Browser, wo die Website unbekannt ist – Audit N3)
            .sortedWith(
                compareByDescending<EntryItem> { e ->
                    val t = e.title.lowercase()
                    target.isNotEmpty() && (t.contains(target) || target.contains(t))
                }.thenBy { e -> recent.indexOf(e.id.toString()).let { if (it < 0) Int.MAX_VALUE else it } }
            )
    } else emptyList()

    GText("Konto wählen", size = 20.sp, weight = FontWeight.Bold)
    site?.let { GText(it, size = 13.sp, color = Glass.Tertiary, textAlign = TextAlign.Center, maxLines = 1) }
    hint?.let { GText(it, size = 13.sp, color = Glass.Orange, textAlign = TextAlign.Center) }
    hintAction?.let { PrimaryButton(it, onClick = onHintAction) }
    if (allowOther) {
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(Glass.Fill08, shape)
                .border(1.dp, Glass.Stroke12, shape)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GIcon(GlassIcons.Search, Glass.Tertiary, 17.dp)
            GlassField(value = query, onValueChange = onQuery, placeholder = "Suchen", modifier = Modifier.weight(1f))
        }
    }
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 340.dp)
            .clip(shape)
            .background(Glass.Fill07, shape)
            .border(1.dp, Glass.Stroke12, shape)
            .verticalScroll(rememberScrollState())
    ) {
        var first = true
        if (onNew != null) {
            NewRow(onNew)
            first = false
        }
        matches.forEach { item ->
            if (!first) RowDivider()
            first = false
            PickRow(item, subtitleFor(item), passend = true) { onPick(item, false) }
        }
        others.forEach { item ->
            if (!first) RowDivider()
            first = false
            PickRow(item, item.host ?: subtitleFor(item), passend = false) { onPick(item, true) }
        }
        if (first) {
            Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                GText("Keine Einträge", size = 15.sp, color = Glass.Tertiary)
            }
        }
    }
    if (allowOther && others.isNotEmpty()) {
        GText(
            "Ein anderes Konto wird danach mit dieser App bzw. Website verknüpft.",
            size = 12.sp,
            color = Glass.Tertiary,
            textAlign = TextAlign.Center
        )
    }
    Box(Modifier.width(1.dp).height(2.dp))
}

/** Erste Zeile der Kontoauswahl: neues Konto mit sicherem Passwort anlegen */
@Composable
private fun NewRow(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .glassClick("Neues Konto", onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Glass.Blue.copy(alpha = 0.22f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) { GIcon(GlassIcons.Plus, Glass.Blue, 17.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            GText("Neues Konto", size = 16.sp, weight = FontWeight.SemiBold, color = Glass.Blue, maxLines = 1)
            GText("Mit sicherem Passwort anlegen", size = 13.sp, color = Glass.Tertiary, maxLines = 1)
        }
    }
}

/** Neues Konto: Name und Benutzername eintragen, Passwort ist schon erzeugt. */
@Composable
private fun NewAccount(
    title: String,
    onTitle: (String) -> Unit,
    user: String,
    onUser: (String) -> Unit,
    email: String?,
    onEmail: (String) -> Unit,
    onOther: () -> Unit,
    website: String?,
    onWebsite: (String) -> Unit,
    password: String,
    onRegenerate: () -> Unit,
    error: String?,
    onSave: () -> Unit
) {
    GText("Neues Konto", size = 20.sp, weight = FontWeight.Bold)
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Glass.Fill07, shape)
            .border(1.dp, Glass.Stroke12, shape)
    ) {
        NewField("Name") { GlassField(value = title, onValueChange = onTitle, placeholder = "z. B. Bolt", modifier = Modifier.fillMaxWidth()) }
        RowDivider()
        if (website != null) {
            NewField("Website") {
                GlassField(value = website, onValueChange = onWebsite, placeholder = "z. B. bolt.eu", modifier = Modifier.fillMaxWidth())
            }
            RowDivider()
        }
        NewField("Benutzername") {
            GlassField(value = user, onValueChange = onUser, placeholder = "E-Mail oder Telefonnummer", modifier = Modifier.fillMaxWidth())
        }
        RowDivider()
        if (email != null) {
            NewField("E-Mail") {
                GlassField(value = email, onValueChange = onEmail, placeholder = "E-Mail", modifier = Modifier.fillMaxWidth())
            }
            RowDivider()
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                GText("Passwort", size = 12.sp, color = Glass.Tertiary)
                GText(password, size = 15.sp, family = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1)
            }
            Box(
                Modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).glassClick("Neues Passwort erzeugen", onClick = onRegenerate)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) { GText("Neu", size = 14.sp, weight = FontWeight.SemiBold, color = Glass.Blue) }
        }
    }
    error?.let { GText(it, size = 13.sp, color = Glass.Red, textAlign = TextAlign.Center) }
    PrimaryButton("Sichern und ausfüllen", onClick = onSave)
    Box(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).glassClick("Vorhandenes Konto wählen", onClick = onOther),
        contentAlignment = Alignment.Center
    ) { GText("Vorhandenes Konto wählen", size = 15.sp, weight = FontWeight.Medium, color = Glass.Blue, maxLines = 1) }
}

@Composable
private fun NewField(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        GText(label, size = 12.sp, color = Glass.Tertiary)
        content()
    }
}

@Composable
private fun PickRow(item: EntryItem, subtitle: String, passend: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .glassClick(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LetterTile(item.letter, entryColor(item), 34.dp, 10.dp, 16.sp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            GText(item.title, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
            GText(item.username.ifBlank { subtitle }, size = 13.sp, color = Glass.Tertiary, maxLines = 1)
        }
    }
}
