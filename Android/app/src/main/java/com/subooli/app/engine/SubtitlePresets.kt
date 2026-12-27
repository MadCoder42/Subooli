package com.subooli.app.engine

import com.subooli.app.model.AnimationPresetId
import com.subooli.app.model.StylePreset
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.SubtitleStyle
import com.subooli.app.model.TextDirectionMode
import com.subooli.app.model.WordToken

object SubtitlePresets {
    val DEFAULT_STYLE = SubtitleStyle(
        presetId = AnimationPresetId.POP_PILL,
        fontFamily = "Vazirmatn",
        fontSize = 54f,
        fontWeight = 800,
        textColor = "#FFFFFF",
        activeWordColor = "#FFFFFF",
        upcomingOpacity = 0.78f,
        activePillEnabled = true,
        activePillColor = "#FF5E3A",
        activePillRadius = 14f,
        activePillPaddingX = 16f,
        activePillPaddingY = 8f,
        boxBgEnabled = false,
        boxBgColor = "#0E0F13",
        boxBgOpacity = 0.65f,
        boxBgRadius = 18f,
        boxBgPaddingX = 24f,
        boxBgPaddingY = 14f,
        strokeEnabled = true,
        strokeColor = "#000000",
        strokeWidth = 5f,
        shadowEnabled = true,
        shadowColor = "#A6000000",
        shadowBlur = 12f,
        popScale = 1.12f,
        maxWordsPerLine = 4,
        lineHeight = 1.35f,
        uppercase = false,
        direction = TextDirectionMode.AUTO,
        posX = 0.5f,
        posY = 0.76f,
    )

    private fun SubtitleStyle.withUserLayoutPreserved(current: SubtitleStyle): SubtitleStyle = copy(
        fontFamily = current.fontFamily,
        posX = current.posX,
        posY = current.posY,
        direction = current.direction,
        maxWordsPerLine = current.maxWordsPerLine,
    )

    val STYLE_PRESETS: List<StylePreset> = listOf(
        StylePreset(
            id = AnimationPresetId.POP_PILL,
            nameFa = "کپسول پاپ",
            nameEn = "Pop Pill",
            previewColor = "#16181F",
            previewAccent = "#FF5E3A",
            apply = { current ->
                DEFAULT_STYLE.copy(
                    presetId = AnimationPresetId.POP_PILL,
                    fontSize = 54f,
                    fontWeight = 800,
                    textColor = "#FFFFFF",
                    activeWordColor = "#FFFFFF",
                    upcomingOpacity = 0.78f,
                    activePillEnabled = true,
                    activePillColor = "#FF5E3A",
                    activePillRadius = 14f,
                    activePillPaddingX = 16f,
                    activePillPaddingY = 8f,
                    boxBgEnabled = false,
                    boxBgColor = "#0E0F13",
                    boxBgOpacity = 0.65f,
                    boxBgRadius = 18f,
                    boxBgPaddingX = 24f,
                    boxBgPaddingY = 14f,
                    strokeEnabled = true,
                    strokeColor = "#000000",
                    strokeWidth = 5f,
                    shadowEnabled = true,
                    shadowColor = "#A6000000",
                    shadowBlur = 12f,
                    popScale = 1.12f,
                    lineHeight = 1.35f,
                    uppercase = false,
                ).withUserLayoutPreserved(current)
            },
        ),
        StylePreset(
            id = AnimationPresetId.HORMOZI_BOLD,
            nameFa = "بولد هورموزی",
            nameEn = "Hormozi Bold",
            previewColor = "#111318",
            previewAccent = "#FFD60A",
            apply = { current ->
                DEFAULT_STYLE.copy(
                    presetId = AnimationPresetId.HORMOZI_BOLD,
                    fontSize = 60f,
                    fontWeight = 900,
                    textColor = "#FFFFFF",
                    activeWordColor = "#FFD60A",
                    upcomingOpacity = 0.88f,
                    activePillEnabled = false,
                    activePillColor = "#FFD60A",
                    activePillRadius = 12f,
                    activePillPaddingX = 14f,
                    activePillPaddingY = 6f,
                    boxBgEnabled = false,
                    boxBgColor = "#0E0F13",
                    boxBgOpacity = 0.60f,
                    boxBgRadius = 16f,
                    boxBgPaddingX = 20f,
                    boxBgPaddingY = 12f,
                    strokeEnabled = true,
                    strokeColor = "#000000",
                    strokeWidth = 8f,
                    shadowEnabled = true,
                    shadowColor = "#D9000000",
                    shadowBlur = 14f,
                    popScale = 1.18f,
                    lineHeight = 1.28f,
                    uppercase = true,
                ).withUserLayoutPreserved(current)
            },
        ),
        StylePreset(
            id = AnimationPresetId.KARAOKE_SWEEP,
            nameFa = "کارائوکه",
            nameEn = "Karaoke Sweep",
            previewColor = "#141720",
            previewAccent = "#FF9F2E",
            apply = { current ->
                DEFAULT_STYLE.copy(
                    presetId = AnimationPresetId.KARAOKE_SWEEP,
                    fontSize = 52f,
                    fontWeight = 800,
                    textColor = "#E5E7EB",
                    activeWordColor = "#FF9F2E",
                    upcomingOpacity = 0.72f,
                    activePillEnabled = false,
                    activePillColor = "#FF9F2E",
                    activePillRadius = 12f,
                    activePillPaddingX = 14f,
                    activePillPaddingY = 6f,
                    boxBgEnabled = true,
                    boxBgColor = "#0E0F13",
                    boxBgOpacity = 0.68f,
                    boxBgRadius = 18f,
                    boxBgPaddingX = 24f,
                    boxBgPaddingY = 14f,
                    strokeEnabled = true,
                    strokeColor = "#000000",
                    strokeWidth = 4f,
                    shadowEnabled = true,
                    shadowColor = "#8C000000",
                    shadowBlur = 10f,
                    popScale = 1.06f,
                    lineHeight = 1.35f,
                    uppercase = false,
                ).withUserLayoutPreserved(current)
            },
        ),
        StylePreset(
            id = AnimationPresetId.NEON_GLOW,
            nameFa = "درخشش نئون",
            nameEn = "Neon Glow",
            previewColor = "#0B1220",
            previewAccent = "#38BDF8",
            apply = { current ->
                DEFAULT_STYLE.copy(
                    presetId = AnimationPresetId.NEON_GLOW,
                    fontSize = 54f,
                    fontWeight = 800,
                    textColor = "#F8FAFC",
                    activeWordColor = "#38BDF8",
                    upcomingOpacity = 0.74f,
                    activePillEnabled = false,
                    activePillColor = "#38BDF8",
                    activePillRadius = 12f,
                    activePillPaddingX = 14f,
                    activePillPaddingY = 6f,
                    boxBgEnabled = true,
                    boxBgColor = "#090D16",
                    boxBgOpacity = 0.62f,
                    boxBgRadius = 20f,
                    boxBgPaddingX = 24f,
                    boxBgPaddingY = 14f,
                    strokeEnabled = true,
                    strokeColor = "#090D16",
                    strokeWidth = 3f,
                    shadowEnabled = true,
                    shadowColor = "#D938BDF8",
                    shadowBlur = 24f,
                    popScale = 1.10f,
                    lineHeight = 1.35f,
                    uppercase = false,
                ).withUserLayoutPreserved(current)
            },
        ),
        StylePreset(
            id = AnimationPresetId.MINIMAL_CLEAN,
            nameFa = "مینیمال خوانا",
            nameEn = "Minimal Clean",
            previewColor = "#16181F",
            previewAccent = "#FF6B4A",
            apply = { current ->
                DEFAULT_STYLE.copy(
                    presetId = AnimationPresetId.MINIMAL_CLEAN,
                    fontSize = 48f,
                    fontWeight = 700,
                    textColor = "#F8FAFC",
                    activeWordColor = "#FF6B4A",
                    upcomingOpacity = 0.82f,
                    activePillEnabled = false,
                    activePillColor = "#FF6B4A",
                    activePillRadius = 10f,
                    activePillPaddingX = 12f,
                    activePillPaddingY = 6f,
                    boxBgEnabled = true,
                    boxBgColor = "#0E0F13",
                    boxBgOpacity = 0.72f,
                    boxBgRadius = 16f,
                    boxBgPaddingX = 24f,
                    boxBgPaddingY = 14f,
                    strokeEnabled = false,
                    strokeColor = "#000000",
                    strokeWidth = 0f,
                    shadowEnabled = true,
                    shadowColor = "#73000000",
                    shadowBlur = 8f,
                    popScale = 1.04f,
                    lineHeight = 1.38f,
                    uppercase = false,
                ).withUserLayoutPreserved(current)
            },
        ),
    )

    fun applyPreset(current: SubtitleStyle, presetId: AnimationPresetId): SubtitleStyle {
        val preset = STYLE_PRESETS.firstOrNull { it.id == presetId } ?: STYLE_PRESETS.first()
        return preset.apply(current)
    }

    val DEMO_CUES_FA: List<SubtitleCue> = listOf(
        SubtitleCue(
            id = "demo-fa-1",
            start = 0.0,
            end = 2.6,
            direction = "rtl",
            words = listOf(
                WordToken("dfa-1", "زیرنویس", 0.0, 0.65),
                WordToken("dfa-2", "کلمه‌به‌کلمه", 0.65, 1.4),
                WordToken("dfa-3", "برای", 1.4, 1.9),
                WordToken("dfa-4", "ویدیوهات", 1.9, 2.6),
            ),
        ),
        SubtitleCue(
            id = "demo-fa-2",
            start = 2.65,
            end = 5.35,
            direction = "rtl",
            words = listOf(
                WordToken("dfa-5", "فونت", 2.65, 3.3),
                WordToken("dfa-6", "و", 3.3, 3.65),
                WordToken("dfa-7", "استایل", 3.65, 4.45),
                WordToken("dfa-8", "دلخواهت", 4.45, 5.35),
            ),
        ),
        SubtitleCue(
            id = "demo-fa-3",
            start = 5.4,
            end = 8.0,
            direction = "rtl",
            words = listOf(
                WordToken("dfa-9", "آماده", 5.4, 6.05),
                WordToken("dfa-10", "برای", 6.05, 6.6),
                WordToken("dfa-11", "ریلز", 6.6, 7.25),
                WordToken("dfa-12", "یوتیوب", 7.25, 8.0),
            ),
        ),
    )

    val DEMO_CUES_EN: List<SubtitleCue> = listOf(
        SubtitleCue(
            id = "demo-en-1",
            start = 0.0,
            end = 2.6,
            direction = "ltr",
            words = listOf(
                WordToken("den-1", "Word-by-word", 0.0, 0.8),
                WordToken("den-2", "subtitles", 0.8, 1.45),
                WordToken("den-3", "in", 1.45, 1.85),
                WordToken("den-4", "seconds", 1.85, 2.6),
            ),
        ),
        SubtitleCue(
            id = "demo-en-2",
            start = 2.65,
            end = 5.35,
            direction = "ltr",
            words = listOf(
                WordToken("den-5", "Customize", 2.65, 3.4),
                WordToken("den-6", "every", 3.4, 3.95),
                WordToken("den-7", "font", 3.95, 4.6),
                WordToken("den-8", "live", 4.6, 5.35),
            ),
        ),
        SubtitleCue(
            id = "demo-en-3",
            start = 5.4,
            end = 8.0,
            direction = "ltr",
            words = listOf(
                WordToken("den-9", "Export", 5.4, 6.05),
                WordToken("den-10", "crisp", 6.05, 6.65),
                WordToken("den-11", "MP4", 6.65, 7.3),
                WordToken("den-12", "ready", 7.3, 8.0),
            ),
        ),
    )
}

val DEFAULT_STYLE: SubtitleStyle get() = SubtitlePresets.DEFAULT_STYLE
val STYLE_PRESETS: List<StylePreset> get() = SubtitlePresets.STYLE_PRESETS
val DEMO_CUES_FA: List<SubtitleCue> get() = SubtitlePresets.DEMO_CUES_FA
val DEMO_CUES_EN: List<SubtitleCue> get() = SubtitlePresets.DEMO_CUES_EN
fun applyPreset(current: SubtitleStyle, presetId: AnimationPresetId): SubtitleStyle =
    SubtitlePresets.applyPreset(current, presetId)
