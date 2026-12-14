/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ime

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Bundle
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi

/** Aussehen der Konto-Vorschläge, die das Autofill in der Tastaturleiste zeigt. */
object InlineStyle {
    /**
     * [w]/[h] = genaue Größe des Vorschlags in Pixeln. Der Hintergrund wird genau in dieser Größe
     * gezeichnet (runde Ecken, nichts verzerrt oder abgeschnitten).
     */
    fun build(context: Context, w: Int, h: Int): Bundle {
        val d = context.resources.displayMetrics.density
        fun px(v: Float) = (v * d).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp)
        val r = h / 2.7f
        val inset = d * 0.5f
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(56, 76, 157, 255) }
        val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = d
            color = Color.argb(96, 76, 157, 255)
        }
        cv.drawRoundRect(inset, inset, w - inset, h - inset, r, r, fill)
        cv.drawRoundRect(inset, inset, w - inset, h - inset, r, r, stroke)
        val chip = ViewStyle.Builder()
            .setBackground(Icon.createWithBitmap(bmp))
            .setPadding(px(12f), 0, px(14f), 0)
            .build()
        val title = TextViewStyle.Builder()
            .setTextColor(Color.WHITE)
            .setTextSize(15f)
            .setTypeface("sans-serif-medium", Typeface.NORMAL)
            .setLayoutMargin(px(8f), 0, px(6f), 0)
            .build()
        val subtitle = TextViewStyle.Builder()
            .setTextColor(Color.argb(150, 255, 255, 255))
            .setTextSize(13f)
            .setLayoutMargin(0, 0, 0, 0)
            .build()
        val icon = ImageViewStyle.Builder()
            .setMaxWidth(px(20f))
            .setMaxHeight(px(20f))
            .setLayoutMargin(0, 0, 0, 0)
            .build()
        val style = InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(chip)
            .setTitleStyle(title)
            .setSubtitleStyle(subtitle)
            .setStartIconStyle(icon)
            .setSingleIconChipStyle(chip)
            .setSingleIconChipIconStyle(icon)
            .build()
        return UiVersions.newStylesBuilder().addStyle(style).build()
    }
}
