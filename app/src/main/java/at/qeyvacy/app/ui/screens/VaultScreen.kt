/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bildschirm "Tresor – Übersicht" aus dem Entwurf.
 */
package at.qeyvacy.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.qeyvacy.app.core.AuthResult
import at.qeyvacy.app.core.BiometricAuth
import at.qeyvacy.app.core.BiometricKey
import at.qeyvacy.app.core.EntryItem
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.Badge
import at.qeyvacy.app.ui.Chevron
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassBackground
import at.qeyvacy.app.ui.GlassCard
import at.qeyvacy.app.ui.GlassCircleButton
import at.qeyvacy.app.ui.GlassField
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.GlowBlob
import at.qeyvacy.app.ui.LetterTile
import at.qeyvacy.app.ui.RowDivider
import at.qeyvacy.app.ui.SectionLabel
import at.qeyvacy.app.ui.glassClick
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

enum class VaultFilter(val title: String) { ALL("Alle"), PASSKEYS("Passkeys"), CODES("Codes"), SECURITY("Sicherheit") }

fun entryColor(item: EntryItem): Color =
    item.color?.let { Color(it) } ?: Glass.TileColors[Math.floorMod(item.title.lowercase().hashCode(), Glass.TileColors.size)]

@Composable
fun VaultScreen(
    onOpenEntry: (UUID) -> Unit,
    onNew: () -> Unit,
    onSettings: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val entries by Vault.entries.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = filterName?.let { VaultFilter.valueOf(it) }
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    var askBio by remember { mutableStateOf(PendingBio.password != null) }

    LaunchedEffect(Unit) {
        while (true) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(5_000)
        }
    }

    val minutesLeft = run {
        val limit = Prefs.autoLockMinutes(context) * 60_000L
        val left = limit - (now - Vault.lastActivity)
        ((left + 59_999) / 60_000).coerceAtLeast(1)
    }

    val passkeyCount = entries.count { it.hasPasskey }
    val codeCount = entries.count { it.hasOtp }
    val securityCount = entries.count { it.hasPassword && (it.strengthScore <= 2 || it.reused) }

    val shown: List<EntryItem> = remember(entries, query, filter) {
        val q = query.trim().lowercase()
        val base = when (filter) {
            VaultFilter.ALL, null -> entries
            VaultFilter.PASSKEYS -> entries.filter { it.hasPasskey }
            VaultFilter.CODES -> entries.filter { it.hasOtp }
            VaultFilter.SECURITY -> entries.filter { it.hasPassword && (it.strengthScore <= 2 || it.reused) }
        }
        if (q.isNotEmpty()) {
            base.filter {
                it.title.lowercase().contains(q) ||
                        it.username.lowercase().contains(q) ||
                        (it.host?.contains(q) == true)
            }
        } else if (filter == null) {
            val recent = Prefs.recentIds(context).mapNotNull { id -> entries.find { it.id.toString() == id } }
            if (recent.isNotEmpty()) recent.take(8) else entries
        } else base
    }
    val showingRecent = query.isBlank() && filter == null && Prefs.recentIds(context).any { id -> entries.any { it.id.toString() == id } }

    GlassBackground(blobs = {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            GlowBlob(360.dp, (-120).dp, (-80).dp, Glass.Blue, 0.45f)
            GlowBlob(320.dp, maxWidth - 180.dp, 300.dp, Glass.Indigo, 0.35f)
        }
    }) {
        ScreenColumn(gap = 14.dp, bottomPadding = 110.dp) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val shape = RoundedCornerShape(999.dp)
                Row(
                    Modifier
                        .background(Glass.Fill08, shape)
                        .border(1.dp, Glass.Stroke14, shape)
                        .clip(shape)
                        .glassClick("Jetzt sperren") { Vault.lock() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GIcon(GlassIcons.LockOpen, Glass.Green, 14.dp)
                    GText("Offen · sperrt in $minutesLeft Min", size = 13.sp, color = Glass.Secondary)
                }
                GlassCircleButton(GlassIcons.Gear, "Einstellungen", onClick = onSettings)
            }

            GText("Passwörter", size = 34.sp, weight = FontWeight.Bold, letterSpacing = (-0.5).sp)

            val searchShape = RoundedCornerShape(14.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(Glass.Fill08, searchShape)
                    .border(1.dp, Glass.Stroke12, searchShape)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GIcon(GlassIcons.Search, Glass.Tertiary, 17.dp)
                GlassField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Suchen",
                    modifier = Modifier.weight(1f)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("Alle", entries.size, "★", Glass.Blue, filter == VaultFilter.ALL, Modifier.weight(1f)) {
                        filterName = if (filter == VaultFilter.ALL) null else VaultFilter.ALL.name
                    }
                    Tile("Passkeys", passkeyCount, "P", Glass.Indigo, filter == VaultFilter.PASSKEYS, Modifier.weight(1f)) {
                        filterName = if (filter == VaultFilter.PASSKEYS) null else VaultFilter.PASSKEYS.name
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("Codes", codeCount, "#", Glass.Teal, filter == VaultFilter.CODES, Modifier.weight(1f)) {
                        filterName = if (filter == VaultFilter.CODES) null else VaultFilter.CODES.name
                    }
                    Tile("Sicherheit", securityCount, "!", Glass.Orange, filter == VaultFilter.SECURITY, Modifier.weight(1f)) {
                        filterName = if (filter == VaultFilter.SECURITY) null else VaultFilter.SECURITY.name
                    }
                }
            }

            SectionLabel(
                when {
                    query.isNotBlank() -> "Suchergebnisse"
                    filter == VaultFilter.SECURITY -> "Schwach oder mehrfach verwendet"
                    filter != null -> filter.title
                    showingRecent -> "Zuletzt verwendet"
                    else -> "Alle Einträge"
                },
                Modifier.padding(top = 4.dp)
            )

            GlassCard {
                if (shown.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        GText(
                            when {
                                entries.isEmpty() -> "Noch keine Einträge – tippe auf +"
                                query.isNotBlank() -> "Nichts gefunden"
                                else -> "Keine Einträge"
                            },
                            size = 15.sp,
                            color = Glass.Tertiary
                        )
                    }
                }
                shown.forEachIndexed { index, item ->
                    if (index > 0) RowDivider()
                    EntryRow(item) { onOpenEntry(item.id) }
                }
            }
        }

        // Plus-Knopf unten rechts
        Box(
            Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = 34.dp),
            contentAlignment = Alignment.BottomEnd
        ) {
            Box(
                Modifier
                    .size(60.dp)
                    .shadow(18.dp, CircleShape, ambientColor = Glass.Blue, spotColor = Glass.Blue)
                    .clip(CircleShape)
                    .background(Glass.Blue.copy(alpha = 0.85f), CircleShape)
                    .border(1.dp, Glass.Stroke30, CircleShape)
                    .glassClick("Neuer Eintrag", onClick = onNew),
                contentAlignment = Alignment.Center
            ) {
                GIcon(GlassIcons.Plus, Color.White, 26.dp)
            }
        }
    }

    if (askBio && activity != null) {
        GlassDialog(
            title = "Mit Fingerabdruck entsperren?",
            text = "Dein Master-Passwort wird mit einem Schlüssel im Sicherheitschip (StrongBox) verschlüsselt. " +
                    "Er lässt sich nur mit deinem Fingerabdruck freigeben.",
            confirm = "Aktivieren",
            dismiss = "Nicht jetzt",
            onConfirm = {
                askBio = false
                Prefs.setBioAsked(context)
                scope.launch { enableBiometric(activity) }
            },
            onDismiss = {
                askBio = false
                Prefs.setBioAsked(context)
                PendingBio.clear()
            }
        )
    }
}

/** Richtet das Entsperren mit Fingerabdruck ein (Passwort aus [PendingBio]). */
suspend fun enableBiometric(activity: FragmentActivity, password: CharArray? = null): Boolean {
    val pw = password ?: PendingBio.password ?: return false
    try {
        val (cipher, strongBox) = BiometricKey.newEncryptCipher()
        val r = BiometricAuth.authenticate(activity, "Fingerabdruck einrichten", "Zum Bestätigen Finger auflegen", cipher)
        if (r is AuthResult.Success && r.cipher != null) {
            BiometricKey.storePassword(activity, r.cipher, pw, strongBox)
            android.widget.Toast.makeText(
                activity,
                if (strongBox) "Fingerabdruck aktiv – Schlüssel im StrongBox-Chip" else "Fingerabdruck aktiv",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return true
        }
        return false
    } catch (e: Exception) {
        android.widget.Toast.makeText(activity, "Einrichten fehlgeschlagen: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
        return false
    } finally {
        if (password == null) PendingBio.clear()
    }
}

@Composable
private fun Tile(
    label: String,
    count: Int,
    sym: String,
    color: Color,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .height(72.dp)
            .clip(shape)
            .background(if (selected) color.copy(alpha = 0.22f) else Glass.Fill08, shape)
            .border(1.dp, if (selected) color.copy(alpha = 0.6f) else Glass.Stroke14, shape)
            .glassClick(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .background(color, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                GText(sym, size = 13.sp, weight = FontWeight.Bold, color = Color.White)
            }
            GText(count.toString(), size = 20.sp, weight = FontWeight.Bold)
        }
        GText(label, size = 14.sp, weight = FontWeight.SemiBold, color = Color(0xD9EBEBF5))
    }
}

@Composable
private fun EntryRow(item: EntryItem, onClick: () -> Unit) {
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
            val sub = item.username.ifBlank { item.host ?: "" }
            if (sub.isNotBlank()) GText(sub, size = 13.sp, color = Glass.Tertiary, maxLines = 1)
        }
        if (item.hasPasskey) Badge("Passkey")
        Chevron()
    }
}
