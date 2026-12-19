/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Einrichtung der Spracheingabe als Glas-Blatt: Sprachmodell einmal laden und Mikrofon erlauben.
 */
package at.qeyvacy.app.voice

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import at.qeyvacy.app.core.Updater
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.PrimaryButton
import at.qeyvacy.app.ui.glassClick
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class VoiceSetupActivity : ComponentActivity() {

    private enum class Step { MODEL, LOADING, MIC, ERROR }

    private var step by mutableStateOf(Step.MODEL)
    private var progress by mutableFloatStateOf(0f)
    private var loadedMb by mutableStateOf(0L)
    private var error by mutableStateOf("")
    private var job: Job? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) done() else {
            error = "Ohne Mikrofon-Erlaubnis geht die Spracheingabe nicht. Du kannst sie in den Android-Einstellungen bei Qeyvacy erlauben."
            step = Step.ERROR
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val haveModel = VoiceModel.isInstalled(this)
        if (haveModel && hasMic()) {
            finish()
            return
        }
        step = if (haveModel) Step.MIC else Step.MODEL
        setContent { Sheet() }
    }

    private fun hasMic() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun startDownload() {
        step = Step.LOADING
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        job = lifecycleScope.launch {
            try {
                VoiceModel.current(this@VoiceSetupActivity).download(this@VoiceSetupActivity) { got, total ->
                    progress = if (total > 0) got.toFloat() / total else 0f
                    loadedMb = got / (1024 * 1024)
                }
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (hasMic()) done() else step = Step.MIC
            } catch (e: Updater.UpdateException) {
                fail(e.message ?: "Laden fehlgeschlagen.")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                fail("Keine Verbindung – bitte später nochmal versuchen. Bereits Geladenes bleibt erhalten.")
            }
        }
    }

    private fun fail(msg: String) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        error = msg
        step = Step.ERROR
    }

    private fun done() {
        Toast.makeText(this, "Spracheingabe ist bereit – tippe auf das Mikrofon.", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun close() {
        job?.cancel()
        finish()
    }

    @androidx.compose.runtime.Composable
    private fun Sheet() {
        BackHandler { close() }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x47000000))
                .clickable(remember { MutableInteractionSource() }, null) { if (step != Step.LOADING) close() }
        ) {
            Box(
                Modifier.fillMaxSize().navigationBarsPadding().padding(8.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                val shape = RoundedCornerShape(38.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(Color(0xE61E2028), shape)
                        .border(1.dp, Glass.Stroke16, shape)
                        .clickable(remember { MutableInteractionSource() }, null) {}
                        .padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(Modifier.size(width = 40.dp, height = 5.dp).background(Color(0x4DFFFFFF), RoundedCornerShape(3.dp)))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Glass.Fill12, CircleShape)
                                .glassClick("Schließen") { close() },
                            contentAlignment = Alignment.Center
                        ) { GIcon(GlassIcons.Close, Color(0xCCEBEBF5), 12.dp) }
                    }
                    GText("Spracheingabe", size = 22.sp, weight = FontWeight.Bold, textAlign = TextAlign.Center)
                    val spec = VoiceModel.current(this@VoiceSetupActivity)
                    val totalMb = spec.totalMb
                    val langName = VoiceModel.LANGUAGES[VoiceModel.language(this@VoiceSetupActivity)] ?: ""
                    when (step) {
                        Step.MODEL -> {
                            Info("Sprache: $langName. Deine Sprache wird nur auf diesem Handy erkannt – nichts wird gesendet. Dafür wird das Sprachmodell einmalig geladen (ca. $totalMb MB, WLAN empfohlen).")
                            PrimaryButton("Sprachmodell laden") { startDownload() }
                        }
                        Step.LOADING -> {
                            Info("Wird geladen … $loadedMb von $totalMb MB\nBitte dieses Fenster offen lassen.")
                            ProgressBar(progress)
                        }
                        Step.MIC -> {
                            Info("Qeyvacy braucht das Mikrofon, um zuzuhören. Die Aufnahme bleibt nur kurz im Arbeitsspeicher und wird nie gespeichert.")
                            PrimaryButton("Mikrofon erlauben") { micPermission.launch(Manifest.permission.RECORD_AUDIO) }
                        }
                        Step.ERROR -> {
                            Info(error)
                            PrimaryButton("Nochmal versuchen") {
                                if (!VoiceModel.isInstalled(this@VoiceSetupActivity)) startDownload()
                                else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Info(text: String) {
        GText(
            text, size = 15.sp, color = Glass.Secondary, lineHeight = 21.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
        )
    }

    @androidx.compose.runtime.Composable
    private fun ProgressBar(p: Float) {
        val shape = RoundedCornerShape(4.dp)
        Box(Modifier.fillMaxWidth().height(8.dp).clip(shape).background(Glass.Fill12, shape)) {
            Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(8.dp).clip(shape).background(Glass.Blue, shape))
        }
    }
}
