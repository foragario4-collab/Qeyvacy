/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.PrimaryButton
import at.qeyvacy.app.ui.glassClick

/**
 * Inhaltsspalte wie im Entwurf: 20 dp seitlich, Abstand unter der Statusleiste,
 * scrollbar und mit Platz für Tastatur und Navigationsleiste.
 */
@Composable
fun ScreenColumn(
    gap: Dp = 14.dp,
    scroll: Boolean = true,
    bottomPadding: Dp = 32.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content
    )
}

/** Fehlermeldung in Rot. */
@Composable
fun ErrorText(text: String?, modifier: Modifier = Modifier) {
    if (text.isNullOrBlank()) return
    GText(
        text,
        size = 14.sp,
        color = Glass.Red,
        modifier = modifier.fillMaxWidth(),
        textAlign = TextAlign.Center
    )
}

/** Glas-Dialog mit Titel, Text und zwei Knöpfen. */
@Composable
fun GlassDialog(
    title: String,
    text: String,
    confirm: String,
    dismiss: String,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    /** Daneben getippt oder Zurück – sonst wie der zweite Knopf */
    onCancel: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onCancel ?: onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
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
            GText(
                text,
                size = 15.sp,
                color = Glass.Secondary,
                textAlign = TextAlign.Center,
                lineHeight = 21.sp
            )
            if (destructive) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .background(Glass.Red, RoundedCornerShape(14.dp))
                        .glassClick(onClick = onConfirm)
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    GText(confirm, size = 16.sp, weight = FontWeight.SemiBold, color = Color.White)
                }
            } else {
                PrimaryButton(confirm, height = 50.dp, radius = 14.dp, fontSize = 16.sp, onClick = onConfirm)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .glassClick(onClick = onDismiss)
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                GText(dismiss, size = 16.sp, weight = FontWeight.Medium, color = Glass.Blue)
            }
        }
    }
}
