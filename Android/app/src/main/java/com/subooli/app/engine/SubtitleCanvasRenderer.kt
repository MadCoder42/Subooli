package com.subooli.app.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.subooli.app.model.AnimationPresetId
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.ExportResolution
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.SubtitleStyle
import com.subooli.app.model.TextDirectionMode
import com.subooli.app.model.WordToken
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

object SubtitleCanvasRenderer {
    private val RTL_CHAR_REGEX = Regex("[\\u0590-\\u08FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF]")
    private val RGBA_REGEX = Regex(
        "rgba?\\(\\s*(\\d+(?:\\.\\d+)?)\\s*,\\s*(\\d+(?:\\.\\d+)?)\\s*,\\s*(\\d+(?:\\.\\d+)?)(?:\\s*,\\s*(\\d+(?:\\.\\d+)?))?\\s*\\)",
        RegexOption.IGNORE_CASE,
    )

    private data class MeasuredWord(
        val token: WordToken,
        val displayText: String,
        val width: Float,
        val top: Float,
        val bottom: Float,
    )

    private data class MeasuredLine(
        val words: List<MeasuredWord>,
        val totalWidth: Float,
    )

    private data class PositionedWord(
        val item: MeasuredWord,
        val wordCenterX: Float,
        val isActive: Boolean,
        val isSpoken: Boolean,
        val wordProgress: Float,
        val popFactor: Float,
        val baseAlpha: Float,
    )

    fun parseColorSafe(hex: String, fallback: Int = Color.WHITE): Int {
        val trimmed = hex.trim()
        if (trimmed.isEmpty()) return fallback

        val rgbaMatch = RGBA_REGEX.matchEntire(trimmed)
        if (rgbaMatch != null) {
            val r = rgbaMatch.groupValues[1].toFloatOrNull()?.roundToInt()?.coerceIn(0, 255) ?: return fallback
            val g = rgbaMatch.groupValues[2].toFloatOrNull()?.roundToInt()?.coerceIn(0, 255) ?: return fallback
            val b = rgbaMatch.groupValues[3].toFloatOrNull()?.roundToInt()?.coerceIn(0, 255) ?: return fallback
            val aFloat = rgbaMatch.groupValues.getOrNull(4)?.takeIf { it.isNotEmpty() }?.toFloatOrNull() ?: 1f
            val a = (aFloat.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
            return packArgb(a, r, g, b)
        }

        val raw = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed
        return when (raw.length) {
            3 -> {
                val r = raw[0].digitToIntOrNull(16)?.let { it * 17 } ?: return fallback
                val g = raw[1].digitToIntOrNull(16)?.let { it * 17 } ?: return fallback
                val b = raw[2].digitToIntOrNull(16)?.let { it * 17 } ?: return fallback
                packArgb(255, r, g, b)
            }
            6 -> {
                val rgb = raw.toLongOrNull(16) ?: return fallback
                (0xFF000000L or rgb).toInt()
            }
            8 -> {
                val argb = raw.toLongOrNull(16) ?: return fallback
                argb.toInt()
            }
            else -> fallback
        }
    }

    private fun packArgb(a: Int, r: Int, g: Int, b: Int): Int {
        return ((a and 0xFF) shl 24) or
            ((r and 0xFF) shl 16) or
            ((g and 0xFF) shl 8) or
            (b and 0xFF)
    }

    private fun withAlphaMultiplier(color: Int, alphaMultiplier: Float): Int {
        val baseAlpha = (color ushr 24) and 0xFF
        val finalAlpha = (baseAlpha * alphaMultiplier.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (finalAlpha shl 24)
    }

    private fun toEvenDimension(value: Double, maxDim: Int = 3840): Int {
        val clamped = value.roundToInt().coerceIn(2, maxDim)
        return if (clamped % 2 == 0) clamped else max(2, clamped - 1)
    }

    fun getOutputDimensions(
        aspectRatio: AspectRatioMode,
        resolution: ExportResolution,
        srcW: Int,
        srcH: Int,
    ): Pair<Int, Int> {
        if (resolution == ExportResolution.P720) {
            return if (aspectRatio == AspectRatioMode.PORTRAIT_9_16) 720 to 1280 else 1280 to 720
        }
        if (resolution == ExportResolution.P1080) {
            return if (aspectRatio == AspectRatioMode.PORTRAIT_9_16) 1080 to 1920 else 1920 to 1080
        }

        // ExportResolution.ORIGINAL
        if (srcW > 0 && srcH > 0) {
            val targetAspect = if (aspectRatio == AspectRatioMode.PORTRAIT_9_16) 9.0 / 16.0 else 16.0 / 9.0
            val srcAspect = srcW.toDouble() / srcH.toDouble()
            val sameOrientation = (aspectRatio == AspectRatioMode.PORTRAIT_9_16 && srcH >= srcW) ||
                (aspectRatio == AspectRatioMode.LANDSCAPE_16_9 && srcW >= srcH)
            val withinTolerance = abs(srcAspect - targetAspect) / targetAspect <= 0.08

            if (sameOrientation && withinTolerance) {
                val maxSource = max(srcW, srcH)
                val scaleFactor = if (maxSource > 3840) 3840.0 / maxSource.toDouble() else 1.0
                return toEvenDimension(srcW * scaleFactor, 3840) to
                    toEvenDimension(srcH * scaleFactor, 3840)
            }

            // Intentional aspect ratio conversion preserving source pixel scale up to 3840
            val maxSource = max(srcW, srcH)
            return if (aspectRatio == AspectRatioMode.PORTRAIT_9_16) {
                val targetH = toEvenDimension(max(360, maxSource).toDouble(), 3840)
                val targetW = toEvenDimension(targetH * 9.0 / 16.0, 2160)
                targetW to targetH
            } else {
                val targetW = toEvenDimension(max(360, maxSource).toDouble(), 3840)
                val targetH = toEvenDimension(targetW * 9.0 / 16.0, 2160)
                targetW to targetH
            }
        }

        return if (aspectRatio == AspectRatioMode.PORTRAIT_9_16) 1080 to 1920 else 1920 to 1080
    }

    private fun easeOutBackClamp(t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        val attack = min(1f, clamped / 0.45f)
        val c1 = 1.70158f
        val c3 = c1 + 1f
        return 1f + c3 * (attack - 1f).pow(3) + c1 * (attack - 1f).pow(2)
    }

    private fun findActiveCue(cues: List<SubtitleCue>, currentTimeSec: Double): SubtitleCue? {
        var fallback: SubtitleCue? = null
        for (cue in cues) {
            if (currentTimeSec >= cue.start && currentTimeSec <= cue.end) {
                return cue
            }
            if (currentTimeSec >= cue.start && currentTimeSec <= cue.end + 0.08) {
                fallback = cue
            }
        }
        return fallback
    }

    private fun resolveIsRtl(cue: SubtitleCue, directionMode: TextDirectionMode): Boolean {
        return when (directionMode) {
            TextDirectionMode.RTL -> true
            TextDirectionMode.LTR -> false
            TextDirectionMode.AUTO -> {
                val joined = cue.words.joinToString(" ") { it.word }
                when {
                    RTL_CHAR_REGEX.containsMatchIn(joined) -> true
                    cue.direction.equals("rtl", ignoreCase = true) -> true
                    cue.direction.equals("ltr", ignoreCase = true) -> false
                    else -> false
                }
            }
        }
    }

    private fun wrapMeasuredWords(
        words: List<MeasuredWord>,
        wordGap: Float,
        maxLineWidth: Float,
    ): List<MeasuredLine> {
        val lines = mutableListOf<MeasuredLine>()
        var currentWords = mutableListOf<MeasuredWord>()
        var currentWidth = 0f

        for (item in words) {
            val nextWidth = if (currentWords.isEmpty()) item.width else currentWidth + wordGap + item.width
            if (currentWords.isNotEmpty() && nextWidth > maxLineWidth) {
                lines.add(MeasuredLine(currentWords, currentWidth))
                currentWords = mutableListOf(item)
                currentWidth = item.width
            } else {
                currentWords.add(item)
                currentWidth = nextWidth
            }
        }
        if (currentWords.isNotEmpty()) {
            lines.add(MeasuredLine(currentWords, currentWidth))
        }
        return lines
    }

    private fun drawSafeZoneOverlay(
        canvas: Canvas,
        width: Float,
        height: Float,
        aspectRatio: AspectRatioMode,
    ) {
        val isVertical = aspectRatio == AspectRatioMode.PORTRAIT_9_16 || height > width
        val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (isVertical) 0x1AFF5E3A else 0x14FF5E3A
        }
        val dashUnit = max(6f, min(width, height) / 90f)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x5CFFFFFF
            strokeWidth = max(1.5f, min(width, height) / 480f)
            pathEffect = DashPathEffect(floatArrayOf(dashUnit * 1.2f, dashUnit * 0.9f), 0f)
        }

        if (isVertical) {
            val topH = height * 0.12f
            val bottomH = height * 0.20f
            val rightW = width * 0.14f
            canvas.drawRect(0f, 0f, width, topH, tintPaint)
            canvas.drawRect(0f, height - bottomH, width, height, tintPaint)
            canvas.drawRect(width - rightW, topH, width, height - bottomH, tintPaint)
            canvas.drawRect(width * 0.04f, topH, width - rightW, height - bottomH, borderPaint)
        } else {
            val marginX = width * 0.05f
            val marginY = height * 0.05f
            canvas.drawRect(0f, 0f, width, marginY, tintPaint)
            canvas.drawRect(0f, height - marginY, width, height, tintPaint)
            canvas.drawRect(0f, marginY, marginX, height - marginY, tintPaint)
            canvas.drawRect(width - marginX, marginY, width, height - marginY, tintPaint)
            canvas.drawRect(marginX, marginY, width - marginX, height - marginY, borderPaint)
        }
    }

    private fun drawSnapGuides(
        canvas: Canvas,
        width: Float,
        height: Float,
        snapCenterX: Boolean,
        snapCenterY: Boolean,
    ) {
        if (!snapCenterX && !snapCenterY) return
        val dashUnit = max(5f, min(width, height) / 110f)
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xD9FF5E3A.toInt()
            strokeWidth = max(1.5f, min(width, height) / 480f)
            pathEffect = DashPathEffect(floatArrayOf(dashUnit, dashUnit * 0.8f), 0f)
        }
        if (snapCenterX) {
            canvas.drawLine(width / 2f, 0f, width / 2f, height, guidePaint)
        }
        if (snapCenterY) {
            canvas.drawLine(0f, height / 2f, width, height / 2f, guidePaint)
        }
    }

    fun renderSubtitleOverlay(
        canvas: Canvas,
        cues: List<SubtitleCue>,
        currentTimeSec: Double,
        style: SubtitleStyle,
        width: Int,
        height: Int,
        typefaceResolver: (String, Int) -> Typeface,
        showSafeZone: Boolean = false,
        aspectRatio: AspectRatioMode = AspectRatioMode.PORTRAIT_9_16,
        snapCenterX: Boolean = false,
        snapCenterY: Boolean = false,
    ): RectF? {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return null

        if (showSafeZone) {
            drawSafeZoneOverlay(canvas, w, h, aspectRatio)
        }

        val activeCue = findActiveCue(cues, currentTimeSec)
        if (activeCue == null || activeCue.words.isEmpty()) {
            drawSnapGuides(canvas, w, h, snapCenterX, snapCenterY)
            return null
        }

        val scale = min(w, h) / 720f
        val isRtl = resolveIsRtl(activeCue, style.direction)
        val fontSize = max(12f, style.fontSize * scale)
        val typeface = typefaceResolver(style.fontFamily, style.fontWeight)

        val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            this.textSize = fontSize
            this.textAlign = Paint.Align.CENTER
        }

        val fontMetrics = measurePaint.fontMetrics
        val baselineOffset = -(fontMetrics.ascent + fontMetrics.descent) / 2f

        val baseSpaceWidth = max(measurePaint.measureText(" "), fontSize * 0.26f)
        val pillPadX = style.activePillPaddingX * scale
        val pillPadY = style.activePillPaddingY * scale
        val strokeLineWidth = if (style.strokeEnabled && style.strokeWidth > 0f) {
            style.strokeWidth * scale * 1.65f
        } else {
            0f
        }
        val popGapExtra = if (style.popScale > 1f) (style.popScale - 1f) * fontSize * 0.45f else 0f
        val wordGap = if (style.activePillEnabled) {
            max(baseSpaceWidth * 1.25f, pillPadX * 1.65f + strokeLineWidth * 0.5f + popGapExtra * 0.4f)
        } else {
            max(baseSpaceWidth, baseSpaceWidth + strokeLineWidth * 0.25f)
        }

        val tmpRect = Rect()
        val measuredWords = activeCue.words
            .filter { it.word.trim().isNotEmpty() }
            .map { token ->
                val displayText = if (style.uppercase) token.word.uppercase() else token.word
                val wordW = measurePaint.measureText(displayText)
                measurePaint.getTextBounds(displayText, 0, displayText.length, tmpRect)
                val hasBounds = tmpRect.height() > 0
                val top = if (hasBounds) tmpRect.top.toFloat() else -fontSize * 0.72f
                val bottom = if (hasBounds) tmpRect.bottom.toFloat() else fontSize * 0.20f
                MeasuredWord(token, displayText, wordW, top, bottom)
            }

        if (measuredWords.isEmpty()) {
            drawSnapGuides(canvas, w, h, snapCenterX, snapCenterY)
            return null
        }

        val maxLineWidth = w * 0.84f
        val lines = wrapMeasuredWords(measuredWords, wordGap, maxLineWidth)
        val lineHeightPx = fontSize * style.lineHeight
        val totalTextHeight = lines.size * lineHeightPx
        val maxMeasuredWidth = lines.maxOfOrNull { it.totalWidth } ?: 0f

        val fitScale = if (maxMeasuredWidth > w * 0.90f) (w * 0.90f) / maxMeasuredWidth else 1f

        val boxPadX = when {
            style.boxBgEnabled -> style.boxBgPaddingX * scale
            style.activePillEnabled -> pillPadX + 6f * scale
            else -> 14f * scale
        }
        val boxPadY = when {
            style.boxBgEnabled -> style.boxBgPaddingY * scale
            style.activePillEnabled -> pillPadY + 4f * scale
            else -> 10f * scale
        }

        val blockWidth = maxMeasuredWidth * fitScale + boxPadX * 2f
        val blockHeight = totalTextHeight * fitScale + boxPadY * 2f
        val centerX = style.posX * w
        val centerY = style.posY * h

        val bounds = RectF(
            centerX - blockWidth / 2f,
            centerY - blockHeight / 2f,
            centerX + blockWidth / 2f,
            centerY + blockHeight / 2f,
        )

        val textColorInt = parseColorSafe(style.textColor, Color.WHITE)
        val activeColorInt = parseColorSafe(style.activeWordColor, Color.WHITE)
        val pillColorInt = parseColorSafe(style.activePillColor, 0xFFFF5E3A.toInt())
        val boxColorInt = parseColorSafe(style.boxBgColor, 0xFF0E0F13.toInt())
        val strokeColorInt = parseColorSafe(style.strokeColor, Color.BLACK)
        val shadowColorInt = parseColorSafe(style.shadowColor, 0xA6000000.toInt())

        // Container background box
        if (style.boxBgEnabled && style.boxBgOpacity > 0f) {
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.FILL
                color = withAlphaMultiplier(boxColorInt, style.boxBgOpacity)
            }
            val boxRadius = style.boxBgRadius * scale
            canvas.drawRoundRect(bounds, boxRadius, boxRadius, boxPaint)
        }

        canvas.save()
        canvas.translate(centerX, centerY)
        if (fitScale != 1f) {
            canvas.scale(fitScale, fitScale)
        }

        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
            color = pillColorInt
            if (style.shadowEnabled) {
                setShadowLayer(10f * scale, 0f, 3f * scale, 0x59000000)
            }
        }
        val pillRadius = style.activePillRadius * scale
        val effectivePillPadY = pillPadY + strokeLineWidth * 0.25f
        val minInkHeight = fontSize * 0.72f

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            this.textSize = fontSize
            this.textAlign = Paint.Align.CENTER
            this.style = Paint.Style.STROKE
            this.strokeJoin = Paint.Join.ROUND
            this.strokeMiter = 2f
            this.strokeWidth = strokeLineWidth
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            this.textSize = fontSize
            this.textAlign = Paint.Align.CENTER
            this.style = Paint.Style.FILL
        }

        fun drawTextGlyph(
            displayText: String,
            fillColor: Int,
            alpha: Float,
            glowColor: Int? = null,
            glowBlur: Float = 0f,
        ) {
            if (strokeLineWidth > 0f) {
                strokePaint.color = withAlphaMultiplier(strokeColorInt, alpha)
                if (glowColor != null && glowBlur > 0f) {
                    strokePaint.setShadowLayer(glowBlur, 0f, 0f, glowColor)
                } else if (style.shadowEnabled && style.shadowBlur > 0f) {
                    strokePaint.setShadowLayer(
                        style.shadowBlur * scale,
                        0f,
                        2f * scale,
                        withAlphaMultiplier(shadowColorInt, alpha),
                    )
                } else {
                    strokePaint.clearShadowLayer()
                }
                canvas.drawText(displayText, 0f, baselineOffset, strokePaint)
            }

            fillPaint.color = withAlphaMultiplier(fillColor, alpha)
            if (glowColor != null && glowBlur > 0f) {
                fillPaint.setShadowLayer(glowBlur, 0f, 0f, glowColor)
            } else if (strokeLineWidth <= 0f && style.shadowEnabled && style.shadowBlur > 0f) {
                fillPaint.setShadowLayer(
                    style.shadowBlur * scale,
                    0f,
                    2f * scale,
                    withAlphaMultiplier(shadowColorInt, alpha),
                )
            } else {
                fillPaint.clearShadowLayer()
            }
            canvas.drawText(displayText, 0f, baselineOffset, fillPaint)
        }

        for (lineIdx in lines.indices) {
            val line = lines[lineIdx]
            val lineY = -totalTextHeight / 2f + lineIdx * lineHeightPx + lineHeightPx / 2f

            val lineSampleText = line.words.joinToString(" ") { it.displayText }
            measurePaint.getTextBounds(lineSampleText, 0, lineSampleText.length, tmpRect)
            val lineTop = if (tmpRect.height() > 0) tmpRect.top.toFloat() else -fontSize * 0.72f
            val lineBottom = if (tmpRect.height() > 0) tmpRect.bottom.toFloat() else fontSize * 0.20f

            var cursorX = if (isRtl) line.totalWidth / 2f else -line.totalWidth / 2f

            val positionedWords = line.words.map { item ->
                val wordCenterX = if (isRtl) cursorX - item.width / 2f else cursorX + item.width / 2f
                cursorX = if (isRtl) {
                    cursorX - item.width - wordGap
                } else {
                    cursorX + item.width + wordGap
                }

                val isActive = currentTimeSec >= item.token.start && currentTimeSec <= item.token.end
                val isSpoken = currentTimeSec > item.token.end
                val wordDur = max(0.05, item.token.end - item.token.start)
                val wordProgress = when {
                    isActive -> ((currentTimeSec - item.token.start) / wordDur).toFloat().coerceIn(0f, 1f)
                    isSpoken -> 1f
                    else -> 0f
                }

                val popFactor = if (isActive && style.popScale != 1f) {
                    1f + (style.popScale - 1f) * easeOutBackClamp(wordProgress)
                } else {
                    1f
                }

                val baseAlpha = if (!isActive && !isSpoken) {
                    style.upcomingOpacity.coerceIn(0.15f, 1f)
                } else {
                    1f
                }

                PositionedWord(item, wordCenterX, isActive, isSpoken, wordProgress, popFactor, baseAlpha)
            }

            // Pass 1: Active highlight pill(s) drawn underneath all glyphs
            if (style.activePillEnabled) {
                for (pw in positionedWords) {
                    if (!pw.isActive) continue
                    val pillW = pw.item.width + pillPadX * 2f
                    val topRelBaseline = min(lineTop, pw.item.top)
                    val bottomRelBaseline = max(lineBottom, pw.item.bottom)
                    val inkHeight = bottomRelBaseline - topRelBaseline
                    val extraInk = max(0f, minInkHeight - inkHeight) / 2f
                    val pillTop = baselineOffset + topRelBaseline - extraInk - effectivePillPadY
                    val pillBottom = baselineOffset + bottomRelBaseline + extraInk + effectivePillPadY

                    canvas.save()
                    canvas.translate(pw.wordCenterX, lineY)
                    if (pw.popFactor != 1f) {
                        canvas.scale(pw.popFactor, pw.popFactor)
                    }
                    canvas.drawRoundRect(
                        RectF(-pillW / 2f, pillTop, pillW / 2f, pillBottom),
                        pillRadius,
                        pillRadius,
                        pillPaint,
                    )
                    canvas.restore()
                }
            }

            // Pass 2: Non-active words first, then active word(s) on top
            val orderedWords = positionedWords.filter { !it.isActive } +
                positionedWords.filter { it.isActive }

            for (pw in orderedWords) {
                canvas.save()
                canvas.translate(pw.wordCenterX, lineY)
                if (pw.popFactor != 1f) {
                    canvas.scale(pw.popFactor, pw.popFactor)
                }

                when {
                    style.presetId == AnimationPresetId.KARAOKE_SWEEP -> {
                        if (pw.isActive) {
                            drawTextGlyph(
                                pw.item.displayText,
                                textColorInt,
                                style.upcomingOpacity.coerceIn(0.25f, 1f),
                            )

                            val pad = max(strokeLineWidth, 6f * scale)
                            val sweepSpan = pw.item.width + pad * 2f
                            val sweptWidth = sweepSpan * pw.wordProgress
                            val clipLeft = if (isRtl) {
                                pw.item.width / 2f + pad - sweptWidth
                            } else {
                                -pw.item.width / 2f - pad
                            }
                            val clipRight = clipLeft + sweptWidth

                            canvas.save()
                            canvas.clipRect(clipLeft, -lineHeightPx, clipRight, lineHeightPx)
                            drawTextGlyph(pw.item.displayText, activeColorInt, 1f)
                            canvas.restore()
                        } else if (pw.isSpoken) {
                            drawTextGlyph(pw.item.displayText, activeColorInt, 1f)
                        } else {
                            drawTextGlyph(pw.item.displayText, textColorInt, pw.baseAlpha)
                        }
                    }

                    style.presetId == AnimationPresetId.NEON_GLOW && pw.isActive -> {
                        val glowBlur = max(18f, style.shadowBlur) * scale
                        drawTextGlyph(
                            pw.item.displayText,
                            activeColorInt,
                            1f,
                            glowColor = activeColorInt,
                            glowBlur = glowBlur,
                        )
                        drawTextGlyph(
                            pw.item.displayText,
                            Color.WHITE,
                            0.45f,
                            glowColor = activeColorInt,
                            glowBlur = glowBlur * 0.45f,
                        )
                    }

                    else -> {
                        val color = if (pw.isActive) activeColorInt else textColorInt
                        drawTextGlyph(pw.item.displayText, color, pw.baseAlpha)
                    }
                }

                canvas.restore()
            }
        }

        canvas.restore()

        drawSnapGuides(canvas, w, h, snapCenterX, snapCenterY)
        return bounds
    }
}

fun parseColorSafe(hex: String, fallback: Int = Color.WHITE): Int =
    SubtitleCanvasRenderer.parseColorSafe(hex, fallback)

fun getOutputDimensions(
    aspectRatio: AspectRatioMode,
    resolution: ExportResolution,
    srcW: Int,
    srcH: Int,
): Pair<Int, Int> = SubtitleCanvasRenderer.getOutputDimensions(aspectRatio, resolution, srcW, srcH)

fun renderSubtitleOverlay(
    canvas: Canvas,
    cues: List<SubtitleCue>,
    currentTimeSec: Double,
    style: SubtitleStyle,
    width: Int,
    height: Int,
    typefaceResolver: (String, Int) -> Typeface,
    showSafeZone: Boolean = false,
    aspectRatio: AspectRatioMode = AspectRatioMode.PORTRAIT_9_16,
    snapCenterX: Boolean = false,
    snapCenterY: Boolean = false,
): RectF? = SubtitleCanvasRenderer.renderSubtitleOverlay(
    canvas = canvas,
    cues = cues,
    currentTimeSec = currentTimeSec,
    style = style,
    width = width,
    height = height,
    typefaceResolver = typefaceResolver,
    showSafeZone = showSafeZone,
    aspectRatio = aspectRatio,
    snapCenterX = snapCenterX,
    snapCenterY = snapCenterY,
)
