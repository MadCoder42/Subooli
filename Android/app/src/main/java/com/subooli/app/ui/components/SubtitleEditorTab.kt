package com.subooli.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.data.GeminiApiClient
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.CachedSubtitleEntry
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.WordToken
import com.subooli.app.ui.theme.LocalSubooliColors
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToLong

private fun formatCueTime(sec: Double): String {
    val safe = max(0.0, if (sec.isFinite()) sec else 0.0)
    val mins = (safe / 60).toInt()
    val rem = safe % 60.0
    return String.format(Locale.US, "%02d:%05.2f", mins, rem)
}

private fun round2(sec: Double): Double = (sec * 100.0).roundToLong() / 100.0

private fun recalcCue(cue: SubtitleCue): SubtitleCue {
    if (cue.words.isEmpty()) return cue
    val start = cue.words.first().start
    val end = max(start + 0.08, cue.words.last().end)
    val text = cue.words.joinToString(" ") { it.word }
    return cue.copy(
        start = start,
        end = end,
        direction = GeminiApiClient.detectTextDirection(text),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitleEditorTab(
    language: AppLanguage,
    cues: List<SubtitleCue>,
    currentTimeSec: Double,
    maxWordsPerLine: Int,
    activeCacheEntry: CachedSubtitleEntry?,
    hasVideo: Boolean,
    onCuesChange: (List<SubtitleCue>) -> Unit,
    onSeekTo: (Double) -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val isFa = language == AppLanguage.FA

    var selectedPair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showFindReplace by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }

    val activeCueId = remember(cues, currentTimeSec) {
        cues.firstOrNull { currentTimeSec >= it.start && currentTimeSec <= it.end }?.id
    }

    fun updateWord(cueId: String, wordId: String, transform: (WordToken) -> WordToken) {
        val next = cues.map { cue ->
            if (cue.id != cueId) cue
            else recalcCue(
                cue.copy(
                    words = cue.words.map { w ->
                        if (w.id != wordId) w
                        else {
                            val updated = transform(w)
                            val safeStart = max(0.0, round2(updated.start))
                            val safeEnd = max(safeStart + 0.05, round2(updated.end))
                            updated.copy(start = safeStart, end = safeEnd)
                        }
                    }
                )
            )
        }
        onCuesChange(next)
    }

    fun addWordAfter(cueId: String, wordId: String) {
        var createdId = ""
        val next = cues.map { cue ->
            if (cue.id != cueId) cue
            else {
                val idx = cue.words.indexOfFirst { it.id == wordId }
                if (idx == -1) cue
                else {
                    val cur = cue.words[idx]
                    val nextW = cue.words.getOrNull(idx + 1)
                    val newStart = cur.end
                    val newEnd = if (nextW != null && nextW.start > newStart + 0.1) {
                        minOf(nextW.start, newStart + 0.35)
                    } else {
                        newStart + 0.35
                    }
                    createdId = "w_${System.currentTimeMillis()}_${idx}"
                    val inserted = WordToken(
                        id = createdId,
                        word = if (isFa) "کلمه" else "word",
                        start = round2(newStart),
                        end = round2(newEnd),
                    )
                    val mutable = cue.words.toMutableList()
                    mutable.add(idx + 1, inserted)
                    recalcCue(cue.copy(words = mutable))
                }
            }
        }
        onCuesChange(next)
        if (createdId.isNotEmpty()) selectedPair = cueId to createdId
    }

    fun deleteWord(cueId: String, wordId: String) {
        val next = buildList {
            for (cue in cues) {
                if (cue.id != cueId) {
                    add(cue)
                } else {
                    val remaining = cue.words.filterNot { it.id == wordId }
                    if (remaining.isNotEmpty()) {
                        add(recalcCue(cue.copy(words = remaining)))
                    }
                }
            }
        }
        selectedPair = null
        onCuesChange(next)
    }

    fun splitAtWord(cueId: String, wordId: String) {
        val next = buildList {
            for (cue in cues) {
                if (cue.id != cueId) {
                    add(cue)
                } else {
                    val idx = cue.words.indexOfFirst { it.id == wordId }
                    if (idx <= 0) {
                        add(cue)
                    } else {
                        val firstWords = cue.words.subList(0, idx)
                        val secondWords = cue.words.subList(idx, cue.words.size)
                        add(recalcCue(cue.copy(words = firstWords)))
                        val newCueId = "cue_${System.currentTimeMillis()}"
                        add(
                            recalcCue(
                                SubtitleCue(
                                    id = newCueId,
                                    words = secondWords,
                                    start = secondWords.first().start,
                                    end = secondWords.last().end,
                                )
                            )
                        )
                        selectedPair = newCueId to wordId
                    }
                }
            }
        }
        onCuesChange(next)
    }

    fun mergeWithNext(cueIdx: Int) {
        if (cueIdx < 0 || cueIdx >= cues.lastIndex) return
        val merged = recalcCue(
            cues[cueIdx].copy(words = cues[cueIdx].words + cues[cueIdx + 1].words)
        )
        val next = cues.take(cueIdx) + merged + cues.drop(cueIdx + 2)
        onCuesChange(next)
    }

    fun addNewCue() {
        val lastEnd = cues.lastOrNull()?.end ?: currentTimeSec
        val start = round2(lastEnd + 0.1)
        val mid = round2(start + 0.6)
        val end = round2(start + 1.2)
        val ts = System.currentTimeMillis()
        val cueId = "cue_$ts"
        val w1Id = "w_${ts}_1"
        val newCue = SubtitleCue(
            id = cueId,
            start = start,
            end = end,
            direction = if (isFa) "rtl" else "ltr",
            words = listOf(
                WordToken(w1Id, if (isFa) "زیرنویس" else "Subtitle", start, mid),
                WordToken("w_${ts}_2", if (isFa) "جدید" else "text", mid, end),
            ),
        )
        onCuesChange(cues + newCue)
        selectedPair = cueId to w1Id
        onSeekTo(start)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Top Action Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgSurface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorChipButton(
                        label = if (isFa) "جستجو" else "Find",
                        icon = Icons.Rounded.Search,
                        active = showFindReplace,
                        onClick = { showFindReplace = !showFindReplace },
                    )
                    EditorChipButton(
                        label = if (isFa) "چینش خطوط" else "Re-group",
                        icon = Icons.Rounded.ViewAgenda,
                        enabled = cues.isNotEmpty(),
                        onClick = {
                            val allWords = cues.flatMap { it.words }
                            if (allWords.isNotEmpty()) {
                                selectedPair = null
                                onCuesChange(GeminiApiClient.buildCuesFromWords(allWords, maxWordsPerLine))
                            }
                        },
                    )
                }

                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.accent)
                        .clickable { addNewCue() }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (isFa) "خط جدید" else "Add Cue",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (showFindReplace) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InlineInputBox(
                        value = findQuery,
                        placeholder = if (isFa) "جستجو..." else "Find...",
                        onValueChange = { findQuery = it },
                        modifier = Modifier.weight(1f),
                    )
                    InlineInputBox(
                        value = replaceText,
                        placeholder = if (isFa) "جایگزین..." else "Replace...",
                        onValueChange = { replaceText = it },
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .alpha(if (findQuery.isNotEmpty()) 1f else 0.45f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgHover)
                            .clickable(enabled = findQuery.isNotEmpty()) {
                                val updated = cues.map { cue ->
                                    recalcCue(
                                        cue.copy(
                                            words = cue.words.map { w ->
                                                w.copy(word = w.word.replace(findQuery, replaceText))
                                            }
                                        )
                                    )
                                }
                                onCuesChange(updated)
                            }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isFa) "جایگزینی" else "Replace",
                            color = colors.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = colors.borderSubtle)

        // Subtle Cache Status Strip
        if (activeCacheEntry != null) {
            val cp = activeCacheEntry.checkpoint
            val isPartial = cp != null && cp.completedChunks > 0 && cp.completedChunks < cp.totalChunks

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgElevated.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = buildString {
                                append(if (isFa) "کش شده برای: " else "Cached for: ")
                                append(activeCacheEntry.fileName)
                                if (isPartial && cp != null) {
                                    append(
                                        if (isFa) " (${cp.completedChunks}/${cp.totalChunks} قطعه)"
                                        else " (${cp.completedChunks}/${cp.totalChunks} chunks)"
                                    )
                                }
                            },
                            color = colors.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!hasVideo) {
                            Text(
                                text = if (isFa) {
                                    "برای پخش یا خروجی، همین ویدیو را دوباره انتخاب کنید"
                                } else {
                                    "Re-select this video to preview or export"
                                },
                                color = colors.textMuted,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .border(1.dp, colors.borderSubtle, RoundedCornerShape(7.dp))
                        .clickable(onClick = onClearCache)
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isFa) "پاک کردن کش" else "Clear Cache",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            HorizontalDivider(color = colors.borderSubtle)
        }

        // Scrollable Cue List
        if (cues.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (isFa) "هنوز زیرنویسی وجود ندارد" else "No subtitles yet",
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (isFa) "از تب هوش مصنوعی استفاده کنید یا خط جدید بسازید." else "Use AI Generate or add a cue manually.",
                        color = colors.textMuted,
                        fontSize = 12.sp,
                    )
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                itemsIndexed(cues, key = { _, cue -> cue.id }) { cueIdx, cue ->
                    val isCueActive = cue.id == activeCueId
                    val selectedWord = if (selectedPair?.first == cue.id) {
                        cue.words.firstOrNull { it.id == selectedPair?.second }
                    } else null
                    val selectedWordIdx = selectedWord?.let { sw -> cue.words.indexOfFirst { it.id == sw.id } } ?: -1

                    val cueDir = remember(cue.direction, cue.words) {
                        if (cue.direction == "rtl" || cue.direction == "ltr") cue.direction
                        else GeminiApiClient.detectTextDirection(cue.words.joinToString(" ") { it.word })
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isCueActive) colors.accentSoft.copy(alpha = 0.45f) else Color.Transparent)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Cue Meta Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = "${formatCueTime(cue.start)} — ${formatCueTime(cue.end)}",
                                    color = if (isCueActive) colors.accent else colors.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clickable { onSeekTo(cue.start) },
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (cueIdx < cues.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { mergeWithNext(cueIdx) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MergeType,
                                            contentDescription = if (isFa) "ادغام با خط بعد" else "Merge with next",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (selectedPair?.first == cue.id) selectedPair = null
                                            onCuesChange(cues.filterNot { it.id == cue.id })
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = if (isFa) "حذف خط" else "Delete cue",
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }

                        // Word Chips
                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (cueDir == "rtl") LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                cue.words.forEach { word ->
                                    val isPlayingWord = currentTimeSec >= word.start && currentTimeSec <= word.end
                                    val isSelected = selectedPair?.first == cue.id && selectedPair?.second == word.id
                                    val matchesFind = findQuery.isNotEmpty() && word.word.contains(findQuery, ignoreCase = true)

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(
                                                when {
                                                    isSelected -> colors.accent
                                                    isPlayingWord -> colors.accentSoft
                                                    matchesFind -> colors.warning.copy(alpha = 0.22f)
                                                    else -> colors.bgElevated
                                                }
                                            )
                                            .border(
                                                1.dp,
                                                when {
                                                    isSelected -> colors.accent
                                                    isPlayingWord -> colors.accent.copy(alpha = 0.45f)
                                                    matchesFind -> colors.warning.copy(alpha = 0.5f)
                                                    else -> colors.borderSubtle
                                                },
                                                RoundedCornerShape(7.dp),
                                            )
                                            .clickable {
                                                selectedPair = if (isSelected) null else (cue.id to word.id)
                                                onSeekTo(word.start)
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = word.word,
                                            color = when {
                                                isSelected -> Color.White
                                                isPlayingWord -> colors.accent
                                                else -> colors.textPrimary
                                            },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }

                        // Inline Word Inspector
                        if (selectedWord != null) {
                            HorizontalDivider(color = colors.borderSubtle)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (isFa) "ویرایش کلمه انتخاب‌شده" else "Edit selected word",
                                        color = colors.textSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = if (isFa) "بستن" else "Close",
                                        tint = colors.textMuted,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clickable { selectedPair = null },
                                    )
                                }

                                InlineInputBox(
                                    value = selectedWord.word,
                                    placeholder = "",
                                    onValueChange = { txt ->
                                        updateWord(cue.id, selectedWord.id) { it.copy(word = txt) }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        TimeStepper(
                                            label = if (isFa) "شروع (ثانیه)" else "Start (s)",
                                            value = selectedWord.start,
                                            onStep = { delta ->
                                                updateWord(cue.id, selectedWord.id) { it.copy(start = max(0.0, it.start + delta)) }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                        TimeStepper(
                                            label = if (isFa) "پایان (ثانیه)" else "End (s)",
                                            value = selectedWord.end,
                                            onStep = { delta ->
                                                updateWord(cue.id, selectedWord.id) {
                                                    it.copy(end = max(it.start + 0.05, it.end + delta))
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        EditorChipButton(
                                            label = if (isFa) "کلمه بعد" else "Add After",
                                            icon = Icons.Rounded.Add,
                                            onClick = { addWordAfter(cue.id, selectedWord.id) },
                                        )
                                        if (selectedWordIdx > 0) {
                                            EditorChipButton(
                                                label = if (isFa) "جدا کردن" else "Split",
                                                icon = Icons.Rounded.ContentCut,
                                                onClick = { splitAtWord(cue.id, selectedWord.id) },
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .height(28.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .clickable { deleteWord(cue.id, selectedWord.id) }
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = colors.danger,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = if (isFa) "حذف" else "Delete",
                                            color = colors.danger,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colors.borderSubtle)
                }
            }
        }
    }
}

@Composable
private fun EditorChipButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = LocalSubooliColors.current
    Row(
        modifier = Modifier
            .height(30.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.accentSoft else colors.bgElevated)
            .border(
                1.dp,
                if (active) colors.accent.copy(alpha = 0.4f) else colors.borderSubtle,
                RoundedCornerShape(8.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) colors.accent else colors.textSecondary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = if (active) colors.accent else colors.textPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun InlineInputBox(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgElevated)
            .border(1.dp, colors.borderStrong, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) {
            Text(text = placeholder, color = colors.textMuted, fontSize = 12.sp)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            cursorBrush = SolidColor(colors.accent),
            textStyle = TextStyle(
                color = colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TimeStepper(
    label: String,
    value: Double,
    onStep: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, color = colors.textMuted, fontSize = 11.sp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgElevated)
                .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clickable { onStep(-0.05) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "-0.05s",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = String.format(Locale.US, "%.2f", value),
                color = colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clickable { onStep(0.05) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "+0.05s",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
