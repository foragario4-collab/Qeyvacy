/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Linien-Symbole, exakt aus den SVG-Pfaden des Entwurfs übernommen.
 */
package at.qeyvacy.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

object GlassIcons {

    private fun circle(cx: Float, cy: Float, r: Float): String =
        "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"

    private fun rect(x: Float, y: Float, w: Float, h: Float, rx: Float): String =
        "M${x + rx},${y}h${w - 2 * rx}a$rx,$rx 0 0,1 $rx,$rx" +
                "v${h - 2 * rx}a$rx,$rx 0 0,1 ${-rx},$rx" +
                "h${-(w - 2 * rx)}a$rx,$rx 0 0,1 ${-rx},${-rx}" +
                "v${-(h - 2 * rx)}a$rx,$rx 0 0,1 $rx,${-rx}z"

    private fun icon(
        name: String,
        vararg paths: String,
        size: Float = 24f,
        viewport: Float = 24f,
        viewportHeight: Float = viewport,
        stroke: Float = 2f
    ): ImageVector {
        val b = ImageVector.Builder(
            name = name,
            defaultWidth = size.dp,
            defaultHeight = (size * viewportHeight / viewport).dp,
            viewportWidth = viewport,
            viewportHeight = viewportHeight
        )
        paths.forEach { d ->
            b.addPath(
                pathData = addPathNodes(d),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
        return b.build()
    }

    val Key = icon("key", circle(8f, 12f, 4f), "M12 12h9M18 12v3M21 12v2")
    val KeySmall = icon("keysmall", circle(8f, 15f, 4f), "m11 12 9-9m-3 3 3 3", stroke = 2.4f)
    val File = icon("file", "M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z", "M14 3v5h5")
    val Fingerprint = icon(
        "fingerprint",
        "M6.5 5.5A8 8 0 0 1 20 11.5v1.5",
        "M4 9a8 8 0 0 0-.5 3v2",
        "M8 19.5c.6-1.6 1-3.5 1-5.5v-2a3 3 0 0 1 6 0v1",
        "M12 12v2.5c0 2.5-.7 4.8-2 6.7",
        "M15 16.5c-.2 1.7-.7 3.2-1.4 4.5",
        "M6.2 17.5c.5-1.1.8-2.3.8-3.5v-2a5 5 0 0 1 9.6-2",
        "M18 15.5c0 1.3-.2 2.6-.6 3.8",
        stroke = 1.5f
    )
    val Lock = icon("lock", rect(5f, 11f, 14f, 10f, 2f), "M8 11V7a4 4 0 0 1 8 0v4")
    val LockOpen = icon("lockopen", rect(5f, 11f, 14f, 10f, 2f), "M8 11V7a4 4 0 0 1 7.5-2", stroke = 2.2f)
    val ArrowRight = icon("arrow", "M5 12h14M13 6l6 6-6 6", stroke = 2.4f)
    val Gear = icon(
        "gear",
        circle(12f, 12f, 3f),
        "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-2.9 1.2V21a2 2 0 1 1-4 0v-.1A1.7 1.7 0 0 0 7 19.4l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1A1.7 1.7 0 0 0 3 13.7H3a2 2 0 1 1 0-4h.1A1.7 1.7 0 0 0 4.6 7l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1A1.7 1.7 0 0 0 10.3 3V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 2.9 1.2l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0 1.2 2.9H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
        stroke = 1.8f
    )
    val Search = icon("search", circle(11f, 11f, 7f), "m20 20-3.5-3.5")
    val Plus = icon("plus", "M12 5v14M5 12h14", stroke = 2.4f)
    val ChevronRight = icon("chevron", "m1 1 6 6-6 6", size = 8f, viewport = 8f, viewportHeight = 14f)
    val ChevronLeft = icon("back", "M8 2 2 8.5 8 15", size = 10f, viewport = 10f, viewportHeight = 17f, stroke = 2.4f)
    val Refresh = icon("refresh", "M21 12a9 9 0 1 1-3-6.7L21 8", "M21 3v5h-5", stroke = 2.2f)
    val Copy = icon(
        "copy",
        rect(9f, 9f, 11f, 11f, 2.5f),
        "M15 9V6.5A2.5 2.5 0 0 0 12.5 4h-6A2.5 2.5 0 0 0 4 6.5v6A2.5 2.5 0 0 0 6.5 15H9",
        stroke = 1.9f
    )
    val Eye = icon("eye", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", circle(12f, 12f, 3f), stroke = 1.9f)
    val EyeOff = icon(
        "eyeoff",
        "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z",
        circle(12f, 12f, 3f),
        "M3 3l18 18",
        stroke = 1.9f
    )
    val Timer = icon("timer", circle(12f, 13f, 8f), "M12 9v4l2 2M9 2h6")
    val Folder = icon("folder", "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    val Passkey = icon("passkey", circle(8f, 8f, 4f), "M2 21v-1a6 6 0 0 1 9-5.2M15 12a3 3 0 1 0 3 3M18 15v6m0-2h2")
    val Shield = icon("shield", "M12 3 5 6v5c0 4.5 3 8 7 10 4-2 7-5.5 7-10V6z", "m9 12 2 2 4-4")
    val Close = icon("close", "m1 1 10 10M11 1 1 11", size = 12f, viewport = 12f)
    val Check = icon("check", "m5 12 5 5 9-10", stroke = 3f)
    val Trash = icon("trash", "M4 7h16M10 11v6M14 11v6M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12M9 7V4h6v3")
}
