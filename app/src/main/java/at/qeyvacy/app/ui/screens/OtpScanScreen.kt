/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bildschirm "2FA-Code einrichten" aus dem Entwurf.
 * QR-Erkennung komplett auf dem Gerät mit ZXing (ohne Google-Dienste).
 */
package at.qeyvacy.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassChip
import at.qeyvacy.app.ui.GlassField
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.LinkButton
import at.qeyvacy.app.ui.PrimaryButton
import at.qeyvacy.app.ui.glassClick
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.kunzisoft.keepass.otp.OtpEntryFields
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val MAX_OTP_INPUT = 2048

/** Prüft eine Eingabe (otpauth-Link oder geheimer Schlüssel) und liefert einen otpauth-Link. */
fun normalizeOtpInput(input: String): String? {
    val text = input.trim()
    // QR-Inhalte sind fremde Daten: Länge begrenzen, nur otpauth mit gültigem Schlüssel (Audit N5)
    if (text.isEmpty() || text.length > MAX_OTP_INPUT) return null
    if (text.startsWith("otpauth://", ignoreCase = true)) {
        val secret = try {
            android.net.Uri.parse(text).getQueryParameter("secret")
        } catch (_: Exception) {
            null
        }
        val clean = secret?.replace(" ", "")?.uppercase(Locale.ROOT)?.trimEnd('=')
        if (clean.isNullOrEmpty() || clean.length < 16 || clean.length > 512 || !clean.all { it in 'A'..'Z' || it in '2'..'7' }) return null
        return try {
            if (OtpEntryFields.parseOTPUri(text) != null) text else null
        } catch (_: Exception) {
            null
        }
    }
    val secret = text.replace(" ", "").replace("-", "").uppercase(Locale.ROOT).trimEnd('=')
    if (secret.length < 16 || !secret.all { it in 'A'..'Z' || it in '2'..'7' }) return null
    val uri = "otpauth://totp/Qeyvacy?secret=$secret"
    return if (OtpEntryFields.parseOTPUri(uri) != null) uri else null
}

@Composable
fun OtpScanScreen(onCancel: () -> Unit, onResult: (String) -> Unit) {
    val context = LocalContext.current
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var manual by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var scanned by remember { mutableStateOf<String?>(null) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCamera = granted
    }
    LaunchedEffect(Unit) {
        if (!hasCamera) permission.launch(Manifest.permission.CAMERA)
    }
    LaunchedEffect(scanned) {
        scanned?.let { onResult(it) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Glass.BackgroundDeep)
            .background(
                Brush.radialGradient(
                    0f to Color(0xFF1A2230),
                    0.55f to Color(0xFF0A0D13),
                    1f to Glass.BackgroundDeep
                )
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.fillMaxWidth().height(44.dp)) {
                LinkButton("Abbrechen", Modifier.align(Alignment.CenterStart), onClick = onCancel)
                GText("2FA-Code", size = 17.sp, weight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
            }
            GText(
                "Halte die Kamera auf den QR-Code, den dir die Website beim Einrichten der 2FA zeigt.",
                size = 15.sp,
                color = Glass.Secondary,
                textAlign = TextAlign.Center,
                lineHeight = 21.sp,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .widthIn(max = 290.dp)
            )
            Box(
                Modifier
                    .padding(top = 18.dp)
                    .size(260.dp)
            ) {
                Box(
                    Modifier
                        .padding(4.dp)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(20.dp))
                ) {
                    if (hasCamera) {
                        QrCamera { text ->
                            if (text.startsWith("otpauth://", ignoreCase = true)) {
                                val ok = normalizeOtpInput(text)
                                if (ok != null) scanned = ok else error = "Dieser QR-Code enthält keinen gültigen 2FA-Schlüssel."
                            } else {
                                error = "Das ist kein 2FA-QR-Code."
                            }
                        }
                    } else {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .glassClick { permission.launch(Manifest.permission.CAMERA) },
                            contentAlignment = Alignment.Center
                        ) {
                            GText(
                                "Kamera-Zugriff erlauben",
                                size = 15.sp,
                                weight = FontWeight.Medium,
                                color = Glass.BlueLight
                            )
                        }
                    }
                }
                Corners()
                ScanLine()
            }
            GlassChip(
                "Bleibt nur auf deinem Handy",
                GlassIcons.Lock,
                iconTint = Color(0xD9EBEBF5),
                modifier = Modifier.padding(top = 12.dp)
            )
            ErrorText(error)
        }

        // Unteres Glas-Blatt: Schlüssel von Hand eingeben
        Box(
            Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .padding(8.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val shape = RoundedCornerShape(34.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xE61E2028), shape)
                    .border(1.dp, Glass.Stroke14, shape)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GText("Kein QR-Code?", size = 15.sp, weight = FontWeight.SemiBold)
                val fieldShape = RoundedCornerShape(14.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .background(Glass.Fill08, fieldShape)
                        .border(1.dp, Glass.Stroke12, fieldShape)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    GlassField(
                        value = manual,
                        onValueChange = { manual = it; error = null },
                        placeholder = "Geheimen Schlüssel eingeben",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                PrimaryButton("Hinzufügen", height = 50.dp, radius = 14.dp, fontSize = 16.sp) {
                    val uri = normalizeOtpInput(manual)
                    if (uri == null) error = "Ungültiger Schlüssel. Bitte genau so eingeben, wie die Website ihn zeigt."
                    else onResult(uri)
                }
            }
        }
    }
}

/** Weiße Sucher-Ecken (46 dp lang, 4 dp stark, Radius 22 dp). */
@Composable
private fun BoxScope.Corners() {
    Canvas(Modifier.matchParentSize()) {
        val w = 4.dp.toPx()
        val len = 46.dp.toPx()
        val r = 22.dp.toPx()
        val half = w / 2
        val path = Path().apply {
            moveTo(half, len)
            lineTo(half, r)
            arcTo(Rect(half, half, half + 2 * (r - half), half + 2 * (r - half)), 180f, 90f, false)
            lineTo(len, half)
        }
        val style = Stroke(width = w, cap = StrokeCap.Butt)
        listOf(1f to 1f, -1f to 1f, 1f to -1f, -1f to -1f).forEach { (sx, sy) ->
            withTransform({ scale(sx, sy, pivot = center) }) {
                drawPath(path, Color.White, style = style)
            }
        }
    }
}

@Composable
private fun BoxScope.ScanLine() {
    val t = rememberInfiniteTransition(label = "scan")
    val y by t.animateFloat(
        initialValue = 40f,
        targetValue = 216f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "y"
    )
    Box(
        Modifier
            .align(Alignment.TopStart)
            .offset(x = 24.dp, y = y.dp)
            .width(212.dp)
            .height(2.dp)
            .shadow(8.dp, RoundedCornerShape(1.dp), ambientColor = Glass.Blue, spotColor = Glass.Blue)
            .background(Glass.Blue, RoundedCornerShape(1.dp))
    )
}

/** Kamera-Vorschau mit QR-Erkennung. */
@Composable
private fun QrCamera(onText: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val done = remember { AtomicBoolean(false) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                val reader = MultiFormatReader().apply {
                    setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
                }
                analysis.setAnalyzer(executor) { image ->
                    val text = decode(reader, image)
                    if (text != null && done.compareAndSet(false, true)) {
                        ContextCompat.getMainExecutor(context).execute {
                            onText(text)
                            // Bei falschem Code weiter scannen
                            if (!text.startsWith("otpauth://", ignoreCase = true)) done.set(false)
                        }
                    }
                }
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) {
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            try {
                provider?.unbindAll()
            } catch (_: Exception) {
            }
            executor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

private fun decode(reader: MultiFormatReader, image: ImageProxy): String? {
    return try {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val width = image.width
        val height = image.height
        val data = ByteArray(rowStride * height)
        buffer.rewind()
        buffer.get(data, 0, minOf(buffer.remaining(), data.size))
        val source = PlanarYUVLuminanceSource(data, rowStride, height, 0, 0, width, height, false)
        val result = reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
        result.text
    } catch (_: NotFoundException) {
        null
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
        image.close()
    }
}
