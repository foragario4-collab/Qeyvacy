/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.core.VaultState
import at.qeyvacy.app.ui.screens.EditEntryScreen
import at.qeyvacy.app.ui.screens.EditDraft
import at.qeyvacy.app.ui.screens.EntryScreen
import at.qeyvacy.app.ui.screens.GeneratorScreen
import at.qeyvacy.app.ui.screens.LicenseScreen
import at.qeyvacy.app.ui.screens.OtpScanScreen
import at.qeyvacy.app.ui.screens.SettingsScreen
import at.qeyvacy.app.ui.screens.SetupScreen
import at.qeyvacy.app.ui.screens.UnlockScreen
import at.qeyvacy.app.ui.screens.VaultScreen
import java.util.UUID

sealed class Screen {
    data object Vault : Screen()
    data class Entry(val id: UUID) : Screen()
    data object Edit : Screen()
    data object Generator : Screen()
    data object OtpScan : Screen()
    data object Settings : Screen()
    data object License : Screen()
}

/** Einfacher Navigationsstapel. */
class Navigator {
    val stack = mutableStateListOf<Screen>(Screen.Vault)
    val current: Screen get() = stack.last()
    fun push(s: Screen) { stack.add(s) }
    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }
    fun replace(s: Screen) {
        stack.removeAt(stack.lastIndex)
        stack.add(s)
    }
    fun reset() {
        stack.clear()
        stack.add(Screen.Vault)
    }
}

@Composable
fun QeyvacyRoot(activity: FragmentActivity) {
    val state by Vault.state.collectAsStateWithLifecycle()
    when (state) {
        VaultState.NoFile -> SetupScreen(activity)
        VaultState.Locked -> UnlockScreen(activity)
        VaultState.Unlocked -> UnlockedApp(activity)
    }
}

@Composable
private fun UnlockedApp(activity: FragmentActivity) {
    val nav = remember { Navigator() }
    var draft by remember { mutableStateOf<EditDraft?>(null) }

    BackHandler(enabled = nav.stack.size > 1) {
        if (nav.current == Screen.Edit) draft = null
        nav.pop()
    }

    AnimatedContent(
        targetState = nav.current,
        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
        label = "screens"
    ) { screen ->
        when (screen) {
            Screen.Vault -> VaultScreen(
                onOpenEntry = { nav.push(Screen.Entry(it)) },
                onNew = {
                    draft = EditDraft.newEntry()
                    nav.push(Screen.Edit)
                },
                onSettings = { nav.push(Screen.Settings) }
            )

            is Screen.Entry -> EntryScreen(
                activity = activity,
                id = screen.id,
                onBack = { nav.pop() },
                onEdit = {
                    draft = EditDraft.fromEntry(screen.id)
                    if (draft != null) nav.push(Screen.Edit)
                }
            )

            Screen.Edit -> {
                val d = draft
                if (d == null) {
                    LaunchedEffect(Unit) { nav.pop() }
                } else {
                    EditEntryScreen(
                        draft = d,
                        onCancel = {
                            draft = null
                            nav.pop()
                        },
                        onSaved = { id ->
                            draft = null
                            nav.pop()
                            if (nav.current !is Screen.Entry) nav.push(Screen.Entry(id))
                        },
                        onDeleted = {
                            draft = null
                            nav.reset()
                        },
                        onGenerator = { nav.push(Screen.Generator) },
                        onAddOtp = { nav.push(Screen.OtpScan) }
                    )
                }
            }

            Screen.Generator -> GeneratorScreen(
                onBack = { nav.pop() },
                onUse = { pw ->
                    draft?.password = pw
                    nav.pop()
                }
            )

            Screen.OtpScan -> OtpScanScreen(
                onCancel = { nav.pop() },
                onResult = { otpUri ->
                    draft?.otpUri = otpUri
                    nav.pop()
                }
            )

            Screen.Settings -> SettingsScreen(
                activity = activity,
                onBack = { nav.pop() },
                onLicense = { nav.push(Screen.License) }
            )

            Screen.License -> LicenseScreen(onBack = { nav.pop() })
        }
    }
}
