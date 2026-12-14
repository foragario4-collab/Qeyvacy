/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bildschirm "Neuer Eintrag" aus dem Entwurf (auch zum Bearbeiten).
 */
package at.qeyvacy.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.core.GroupRef
import at.qeyvacy.app.core.PasswordTools
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.Chevron
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassBackground
import at.qeyvacy.app.ui.GlassCard
import at.qeyvacy.app.ui.GlassField
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.GlowBlob
import at.qeyvacy.app.ui.IconSquare
import at.qeyvacy.app.ui.LabeledField
import at.qeyvacy.app.ui.LetterTile
import at.qeyvacy.app.ui.LinkButton
import at.qeyvacy.app.ui.PillButton
import at.qeyvacy.app.ui.RowDivider
import at.qeyvacy.app.ui.StrengthBars
import at.qeyvacy.app.ui.glassClick
import com.kunzisoft.keepass.model.EntryInfo
import com.kunzisoft.keepass.otp.OtpEntryFields
import com.kunzisoft.keepass.otp.OtpEntryFields.isOTP
import kotlinx.coroutines.launch
import java.util.UUID

/** Bearbeitungsstand eines Eintrags; bleibt erhalten, während Generator oder Kamera offen sind. */
class EditDraft private constructor(val id: UUID?, private val base: EntryInfo?) {
    val isNew: Boolean get() = id == null

    var title by mutableStateOf(base?.title ?: "")
    var url by mutableStateOf(displayUrl(base?.url ?: ""))
    var username by mutableStateOf(base?.username ?: "")
    var password by mutableStateOf(
        base?.password?.let { String(it) } ?: PasswordTools.generate(20, upper = true, digits = true, symbols = true)
    )
    var notes by mutableStateOf(base?.notes ?: "")
    var color by mutableStateOf(base?.backgroundColor)
    var otpUri by mutableStateOf<String?>(null)
    val hasOtp: Boolean get() = otpUri != null || base?.otpModel != null
    var group by mutableStateOf<GroupRef?>(id?.let { Vault.groupOf(it) } ?: Vault.groups().firstOrNull())

    /** Baut die zu speichernden Eintragsdaten. */
    fun build(): EntryInfo {
        val info = base ?: EntryInfo()
        info.title = title.trim()
        info.url = normalizeUrl(url)
        info.username = username.trim()
        info.password = password.toCharArray()
        info.notes = notes
        info.backgroundColor = color
        otpUri?.let { uri ->
            OtpEntryFields.parseOTPUri(uri)?.let { element ->
                info.customFields = info.customFields.filterNot { it.isOTP() }.toMutableList()
                info.otpModel = element.otpModel
            }
        }
        return info
    }

    companion object {
        fun newEntry() = EditDraft(null, null)

        fun fromEntry(id: UUID): EditDraft? {
            val info = Vault.entryInfo(id, raw = true) ?: return null
            return EditDraft(id, info)
        }

        fun displayUrl(url: String): String =
            url.removePrefix("https://").removePrefix("http://").trimEnd('/')

        fun normalizeUrl(value: String): String {
            val v = value.trim()
            if (v.isEmpty()) return ""
            if (v.contains("://")) return v
            return if (v.contains('.') && !v.contains(' ')) "https://$v" else v
        }
    }
}

@Composable
fun EditEntryScreen(
    draft: EditDraft,
    onCancel: () -> Unit,
    onSaved: (UUID) -> Unit,
    onDeleted: () -> Unit,
    onGenerator: () -> Unit,
    onAddOtp: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var groupMenu by remember { mutableStateOf(false) }
    val groups = remember { Vault.groups() }

    val tileColor = draft.color?.let { Color(it) }
        ?: Glass.TileColors[Math.floorMod(draft.title.lowercase().hashCode(), Glass.TileColors.size)]
    val letter = draft.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val strength = PasswordTools.strength(draft.password)

    fun save() {
        if (busy) return
        if (draft.title.isBlank() && draft.url.isBlank()) {
            error = "Bitte einen Titel oder eine Website eingeben."
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                val info = draft.build()
                val id = Vault.saveEntry(info, draft.isNew, draft.group?.id)
                onSaved(id)
            } catch (e: Exception) {
                error = e.message ?: "Speichern fehlgeschlagen."
            } finally {
                busy = false
            }
        }
    }

    GlassBackground(blobs = {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            GlowBlob(360.dp, maxWidth - 220.dp, (-120).dp, Glass.Blue, 0.40f)
        }
    }) {
        ScreenColumn(gap = 14.dp) {
            Box(Modifier.fillMaxWidth().height(44.dp)) {
                LinkButton("Abbrechen", Modifier.align(Alignment.CenterStart), onClick = onCancel)
                GText(
                    if (draft.isNew) "Neuer Eintrag" else "Bearbeiten",
                    size = 17.sp,
                    weight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center)
                )
                PillButton("Sichern", filled = true, enabled = !busy, modifier = Modifier.align(Alignment.CenterEnd)) { save() }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LetterTile(letter, tileColor, 64.dp, 18.dp, 28.sp)
                GText(
                    "Symbol ändern",
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = Glass.BlueLight,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .glassClick {
                            val idx = Glass.TileColors.indexOf(tileColor)
                            draft.color = Glass.TileColors[(idx + 1).mod(Glass.TileColors.size)].toArgb()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            ErrorText(error)

            GlassCard {
                LabeledField("Titel", draft.title, { draft.title = it }, placeholder = "z. B. Bolt Driver")
                RowDivider()
                LabeledField(
                    "Website oder App", draft.url, { draft.url = it },
                    placeholder = "z. B. bolt.eu", keyboardType = KeyboardType.Uri
                )
                RowDivider()
                LabeledField(
                    "Benutzername", draft.username, { draft.username = it },
                    placeholder = "E-Mail oder Telefonnummer", keyboardType = KeyboardType.Email
                )
            }

            GlassCard {
                Column(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            GText("Passwort", size = 12.sp, color = Glass.Tertiary)
                            GlassField(
                                value = draft.password,
                                onValueChange = { draft.password = it },
                                mono = true,
                                keyboardType = KeyboardType.Password,
                                letterSpacing = 1.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                            )
                        }
                        Row(
                            Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Glass.Blue.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                                .glassClick("Neues Passwort erzeugen", onClick = onGenerator)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            GIcon(GlassIcons.Refresh, Glass.Blue, 15.dp)
                            GText("Neu", size = 14.sp, weight = FontWeight.SemiBold, color = Glass.Blue)
                        }
                    }
                    StrengthBars(strength.score, strength.color)
                    GText(
                        "${strength.label} · ${draft.password.length} Zeichen",
                        size = 13.sp,
                        weight = FontWeight.Medium,
                        color = strength.color
                    )
                }
            }

            GlassCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .glassClick(onClick = onAddOtp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconSquare(GlassIcons.Timer, Glass.Teal.copy(alpha = 0.22f), Color(0xFF5AC8DA))
                    GText(
                        if (draft.hasOtp) "2FA-Code ersetzen" else "2FA-Code hinzufügen",
                        size = 16.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (draft.hasOtp) GText("Aktiv", size = 15.sp, color = Glass.Tertiary, maxLines = 1)
                    Chevron()
                }
                RowDivider()
                Box {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .glassClick(enabled = groups.size > 1) { groupMenu = true }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IconSquare(GlassIcons.Folder, Glass.Orange.copy(alpha = 0.2f), Color(0xFFFFB340))
                        GText("Gruppe", size = 16.sp, modifier = Modifier.weight(1f))
                        GText(draft.group?.name ?: Vault.groupName(), size = 15.sp, color = Glass.Tertiary, maxLines = 1)
                    }
                    MaterialTheme(colorScheme = darkColorScheme(surface = Color(0xFF1E2028), surfaceContainer = Color(0xFF1E2028))) {
                        DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                            groups.forEach { g ->
                                DropdownMenuItem(
                                    text = { GText(g.name, size = 15.sp) },
                                    onClick = {
                                        draft.group = g
                                        groupMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            GlassCard {
                Column(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    GText("Notizen", size = 12.sp, color = Glass.Tertiary)
                    GlassField(
                        value = draft.notes,
                        onValueChange = { draft.notes = it },
                        placeholder = "Optional",
                        singleLine = false,
                        minHeight = 44.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (!draft.isNew) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Glass.Fill07, RoundedCornerShape(16.dp))
                        .glassClick { confirmDelete = true }
                        .height(50.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GIcon(GlassIcons.Trash, Glass.Red, 17.dp)
                        GText("Eintrag löschen", size = 16.sp, weight = FontWeight.Medium, color = Glass.Red)
                    }
                }
            }
            Box(Modifier.width(1.dp).height(8.dp))
        }
    }

    if (confirmDelete && draft.id != null) {
        GlassDialog(
            title = "Eintrag löschen?",
            text = "\"${draft.title.ifBlank { "Ohne Titel" }}\" wird in den Papierkorb der Tresor-Datei verschoben.",
            confirm = "Löschen",
            dismiss = "Abbrechen",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    try {
                        Vault.deleteEntry(draft.id)
                        onDeleted()
                    } catch (e: Exception) {
                        error = e.message
                    }
                }
            },
            onDismiss = { confirmDelete = false }
        )
    }
}
