package com.aishorts.studio.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.aishorts.studio.network.VisualThemePreset
import java.io.File
import java.io.FileOutputStream

object CoverGenerator {

  /**
   * Draws a single crisp YouTube Cover / Thumbnail PNG on the IO thread (~50ms, low memory),
   * avoiding multi-frame video encoding while still delivering branded 9:16 or 16:9 covers.
   */
  fun generateCoverPng(
    context: Context,
    sourceThumbFile: File?,
    outCoverFile: File,
    title: String,
    brandLabel: String,
    theme: VisualThemePreset,
    aspectRatio: String,
  ): Boolean {
    val isLandscape = aspectRatio == "16:9"
    val targetW = if (isLandscape) 1280 else 1080
    val targetH = if (isLandscape) 720 else 1920

    var outBmp: Bitmap? = null
    var rawThumb: Bitmap? = null
    return try {
      outBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(outBmp)

      val loaded =
        if (sourceThumbFile != null && sourceThumbFile.exists()) {
          BitmapFactory.decodeFile(sourceThumbFile.absolutePath)
        } else null
      rawThumb = loaded

      if (loaded != null) {
        val scale = maxOf(targetW.toFloat() / loaded.width, targetH.toFloat() / loaded.height)
        val drawW = loaded.width * scale
        val drawH = loaded.height * scale
        val left = (targetW - drawW) / 2f
        val top = (targetH - drawH) / 2f
        canvas.drawBitmap(loaded, null, RectF(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
      } else {
        canvas.drawColor(theme.tintBgHex)
      }

      // Top & Bottom vignette for legible bold text inside safe zones
      val gradPaint = Paint()
      gradPaint.shader =
        LinearGradient(
          0f,
          0f,
          0f,
          targetH.toFloat(),
          intArrayOf(
            Color.argb(215, 10, 10, 14),
            Color.argb(55, 10, 10, 14),
            Color.argb(230, 10, 10, 14),
          ),
          floatArrayOf(0f, 0.48f, 1f),
          Shader.TileMode.CLAMP,
        )
      canvas.drawRect(0f, 0f, targetW.toFloat(), targetH.toFloat(), gradPaint)

      // Subtle distinct template frame border (helps avoid repetitive thumbnails)
      val borderPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.STROKE
          strokeWidth = targetW * 0.012f
          color = theme.accentHex
        }
      val inset = targetW * 0.03f
      canvas.drawRoundRect(
        RectF(inset, inset, targetW - inset, targetH - inset),
        24f,
        24f,
        borderPaint,
      )

      // Upper safe-zone Title (Y ~12-26%)
      val cleanTitle =
        title
          .replace("#Shorts", "", ignoreCase = true)
          .replace("#shorts", "", ignoreCase = true)
          .trim()
          .uppercase()
          .ifBlank { "AI STUDIO" }
          .take(64)

      val titlePaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = theme.accentHex
          textSize = if (isLandscape) 64f else 72f
          typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
          setShadowLayer(10f, 0f, 4f, Color.BLACK)
        }
      val textWidth = (targetW * 0.84f).toInt()
      val layout =
        StaticLayout.Builder.obtain(cleanTitle, 0, cleanTitle.length, titlePaint, textWidth)
          .setAlignment(Layout.Alignment.ALIGN_CENTER)
          .setLineSpacing(6f, 1f)
          .setMaxLines(3)
          .build()

      canvas.save()
      val titleY = if (isLandscape) targetH * 0.12f else targetH * 0.13f
      canvas.translate((targetW - textWidth) / 2f, titleY)
      layout.draw(canvas)
      canvas.restore()

      // Lower Brand Stamp Badge
      val cleanBrand = brandLabel.trim().uppercase()
      if (cleanBrand.isNotEmpty()) {
        val badgeTextPaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentSecondaryHex
            textSize = if (isLandscape) 34f else 40f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.12f
          }
        val badgeW = badgeTextPaint.measureText(cleanBrand) + 72f
        val badgeH = if (isLandscape) 64f else 74f
        val badgeTop = if (isLandscape) targetH * 0.78f else targetH * 0.80f
        val badgeRect = RectF((targetW - badgeW) / 2f, badgeTop, (targetW + badgeW) / 2f, badgeTop + badgeH)
        val badgeBg =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 12, 12, 18)
          }
        val badgeStroke =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = theme.accentSecondaryHex
          }
        canvas.drawRoundRect(badgeRect, 18f, 18f, badgeBg)
        canvas.drawRoundRect(badgeRect, 18f, 18f, badgeStroke)
        val fm = badgeTextPaint.fontMetrics
        val baseline = badgeRect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(cleanBrand, badgeRect.centerX(), baseline, badgeTextPaint)
      }

      outCoverFile.parentFile?.mkdirs()
      FileOutputStream(outCoverFile).use { fos ->
        outBmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
      }
      outCoverFile.exists() && outCoverFile.length() > 1000L
    } catch (_: Exception) {
      false
    } finally {
      rawThumb?.recycle()
      outBmp?.recycle()
    }
  }
}
