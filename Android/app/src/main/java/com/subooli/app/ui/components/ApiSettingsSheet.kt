package com.subooli.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.data.ApiKeyPoolManager
import com.subooli.app.data.KeyTestResult
import com.subooli.app.model.ApiConnectionMode
import com.subooli.app.model.ApiKeyItem
import com.subooli.app.model.ApiKeyStatus
import com.subooli.app.model.ApiPoolSettings
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.KeySelectionMode
import com.subooli.app.ui.theme.LocalSubooliColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiSettingsSheet(
    language: AppLanguage,
    apiKeys: List<ApiKeyItem>,
    poolSettings: ApiPoolSettings,
    onDismiss: () -> Unit,
    onApiKeysChange: (List<ApiKeyItem>) -> Unit,
    onPoolSettingsChange: (ApiPoolSettings) -> Unit,
    onAddSingleKey: (label: String, key: String) -> Unit,
    onImportBulkKeys: (rawText: String) -> Unit,
    onTestKey: suspend (ApiKeyItem) -> KeyTestResult,
) {
    val colors = LocalSubooliColors.current
    val isFa = language == AppLanguage.FA
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var bulkMode by remember { mutableStateOf(false) }
    var singleLabel by remember { mutableStateOf("") }
    var singleKey by remember { mutableStateOf("") }
    var bulkText by remember { mutableStateOf("") }
    var cooldownText by remember(poolSettings.cooldownSeconds) {
        mutableStateOf(poolSettings.cooldownSeconds.toString())
    }

    val revealedMap = remember { mutableStateMapOf<String, Boolean>() }
    val testingMap = remember { mutableStateMapOf<String, Boolean>() }
    val latencyMap = remember { mutableStateMapOf<String, Long>() }
    var isTestingAll by remember { mutableStateOf(false) }
    var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            nowTick = System.currentTimeMillis()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.bgSurface,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column {
                        Text(
                            text = if (isFa) "مدیریت کلیدهای Gemini API" else "Gemini API Key Pool",
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (isFa) "جایگزینی خودکار، چرخش هوشمند و اتصال مستقیم یا پراکسی" else "Auto fallback, round-robin & Direct/Proxy routing",
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = if (isFa) "بستن" else "Close",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                // Connection Mode (Direct AI Studio vs Cloudflare Worker Proxy)
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (isFa) "مسیر اتصال به Gemini" else "API Connection Mode",
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                            .padding(2.dp),
                    ) {
                        listOf(
                            Triple(ApiConnectionMode.DIRECT, "مستقیم AI Studio", "Direct AI Studio"),
                            Triple(ApiConnectionMode.CLOUDFLARE_WORKER, "پراکسی Cloudflare", "Cloudflare Worker"),
                        ).forEach { (mode, fa, en) ->
                            val selected = poolSettings.connectionMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) colors.bgSurface else Color.Transparent)
                                    .clickable {
                                        onPoolSettingsChange(poolSettings.copy(connectionMode = mode))
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (isFa) fa else en,
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }

                    if (poolSettings.connectionMode == ApiConnectionMode.CLOUDFLARE_WORKER) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(colors.bgElevated)
                                    .border(1.dp, colors.borderStrong, RoundedCornerShape(9.dp))
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (poolSettings.workerBaseUrl.isEmpty()) {
                                    Text(
                                        text = "https://subooli.your-subdomain.workers.dev",
                                        color = colors.textMuted,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                                BasicTextField(
                                    value = poolSettings.workerBaseUrl,
                                    onValueChange = { url ->
                                        onPoolSettingsChange(poolSettings.copy(workerBaseUrl = url.trim()))
                                    },
                                    singleLine = true,
                                    cursorBrush = SolidColor(colors.accent),
                                    textStyle = TextStyle(
                                        color = colors.textPrimary,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = colors.borderSubtle)

                // Routing Strategy + Cooldown
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (isFa) "استراتژی مسیریابی کلیدها" else "Routing Strategy",
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                            .padding(2.dp),
                    ) {
                        listOf(
                            Triple(KeySelectionMode.FALLBACK, "جایگزینی ترتیبی", "Sequential Fallback"),
                            Triple(KeySelectionMode.ROUND_ROBIN, "چرخشی (Round-Robin)", "Round-Robin"),
                        ).forEach { (mode, fa, en) ->
                            val selected = poolSettings.mode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) colors.bgSurface else Color.Transparent)
                                    .clickable { onPoolSettingsChange(poolSettings.copy(mode = mode)) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (isFa) fa else en,
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isFa) "زمان انتظار پس از محدودیت (ثانیه)" else "Cooldown duration (seconds)",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Box(
                                modifier = Modifier
                                    .size(width = 76.dp, height = 34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.bgElevated)
                                    .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicTextField(
                                    value = cooldownText,
                                    onValueChange = { raw ->
                                        cooldownText = raw.filter { it.isDigit() }.take(3)
                                        val parsed = cooldownText.toIntOrNull()
                                        if (parsed != null && parsed in 10..600) {
                                            onPoolSettingsChange(poolSettings.copy(cooldownSeconds = parsed))
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    cursorBrush = SolidColor(colors.accent),
                                    textStyle = TextStyle(
                                        color = colors.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = colors.borderSubtle)

                // Add Single / Bulk Keys
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isFa) "افزودن کلید جدید" else "Add API Keys",
                            color = colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.bgElevated)
                                .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
                                .padding(2.dp),
                        ) {
                            listOf(false to (if (isFa) "تکی" else "Single"), true to (if (isFa) "گروهی" else "Bulk"))
                                .forEach { (isBulk, label) ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (bulkMode == isBulk) colors.bgSurface else Color.Transparent)
                                            .clickable { bulkMode = isBulk }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (bulkMode == isBulk) colors.textPrimary else colors.textSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                        }
                    }

                    if (!bulkMode) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(colors.bgElevated)
                                    .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (singleLabel.isEmpty()) {
                                    Text(
                                        text = if (isFa) "نام کلید (اختیاری)" else "Label (optional)",
                                        color = colors.textMuted,
                                        fontSize = 12.sp,
                                    )
                                }
                                BasicTextField(
                                    value = singleLabel,
                                    onValueChange = { singleLabel = it },
                                    singleLine = true,
                                    cursorBrush = SolidColor(colors.accent),
                                    textStyle = TextStyle(color = colors.textPrimary, fontSize = 12.sp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(colors.bgElevated)
                                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        if (singleKey.isEmpty()) {
                                            Text(
                                                text = "AIzaSy...",
                                                color = colors.textMuted,
                                                fontSize = 12.sp,
                                                fontFamily = FontFamily.Monospace,
                                            )
                                        }
                                        BasicTextField(
                                            value = singleKey,
                                            onValueChange = { singleKey = it },
                                            singleLine = true,
                                            visualTransformation = PasswordVisualTransformation(),
                                            cursorBrush = SolidColor(colors.accent),
                                            textStyle = TextStyle(
                                                color = colors.textPrimary,
                                                fontSize = 12.sp,
                                                fontFamily = FontFamily.Monospace,
                                            ),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .height(38.dp)
                                        .alpha(if (singleKey.isNotBlank()) 1f else 0.45f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(colors.accent)
                                        .clickable(enabled = singleKey.isNotBlank()) {
                                            onAddSingleKey(singleLabel, singleKey)
                                            singleLabel = ""
                                            singleKey = ""
                                        }
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = if (isFa) "افزودن" else "Add",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(92.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(colors.bgElevated)
                                        .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                                        .padding(10.dp),
                                ) {
                                    if (bulkText.isEmpty()) {
                                        Text(
                                            text = "Primary: AIzaSy...\nBackup: AIzaSy...\nAIzaSy...",
                                            color = colors.textMuted,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                    BasicTextField(
                                        value = bulkText,
                                        onValueChange = { bulkText = it },
                                        cursorBrush = SolidColor(colors.accent),
                                        textStyle = TextStyle(
                                            color = colors.textPrimary,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (isFa) "هر خط یک کلید (یا نام: کلید)" else "One key per line or Label: AIza...",
                                    color = colors.textMuted,
                                    fontSize = 11.sp,
                                )
                                Box(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .alpha(if (bulkText.isNotBlank()) 1f else 0.45f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(colors.accent)
                                        .clickable(enabled = bulkText.isNotBlank()) {
                                            onImportBulkKeys(bulkText)
                                            bulkText = ""
                                        }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (isFa) "وارد کردن" else "Import",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = colors.borderSubtle)

                // Key Pool List
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (isFa) "کلیدهای ثبت‌شده" else "Configured Keys",
                            color = colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${apiKeys.size} ${if (isFa) "کلید" else "keys"}",
                            color = colors.textMuted,
                            fontSize = 11.sp,
                        )
                    }

                    if (apiKeys.isEmpty()) {
                        Text(
                            text = if (isFa) "هنوز کلیدی اضافه نشده است." else "No API keys added yet.",
                            color = colors.textMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        apiKeys.forEach { item ->
                            val isRevealed = revealedMap[item.id] == true
                            val isTesting = testingMap[item.id] == true
                            val latency = latencyMap[item.id]
                            val remSec = item.cooldownUntil?.let { ((it - nowTick) / 1000L).coerceAtLeast(0L) } ?: 0L

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (item.enabled) 1f else 0.55f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.bgElevated.copy(alpha = 0.6f))
                                    .border(1.dp, colors.borderSubtle, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = item.label,
                                            color = colors.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        KeyStatusChip(item, remSec, latency, isFa)
                                    }

                                    Text(
                                        text = "${item.usageCount} ${if (isFa) "مصرف" else "uses"}",
                                        color = colors.textMuted,
                                        fontSize = 11.sp,
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(
                                                text = if (isRevealed) item.key else ApiKeyPoolManager.maskApiKey(item.key),
                                                color = colors.textSecondary,
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            Icon(
                                                imageVector = if (isRevealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = null,
                                                tint = colors.textMuted,
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clickable { revealedMap[item.id] = !isRevealed },
                                            )
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .height(28.dp)
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(if (item.enabled) colors.bgSurface else Color.Transparent)
                                                .border(1.dp, colors.borderSubtle, RoundedCornerShape(7.dp))
                                                .clickable {
                                                    onApiKeysChange(
                                                        apiKeys.map { if (it.id == item.id) it.copy(enabled = !it.enabled) else it }
                                                    )
                                                }
                                                .padding(horizontal = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = if (item.enabled) {
                                                    if (isFa) "فعال" else "On"
                                                } else {
                                                    if (isFa) "خاموش" else "Off"
                                                },
                                                color = if (item.enabled) colors.textPrimary else colors.textMuted,
                                                fontSize = 11.sp,
                                            )
                                        }

                                        Row(
                                            modifier = Modifier
                                                .height(28.dp)
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(colors.bgSurface)
                                                .border(1.dp, colors.borderSubtle, RoundedCornerShape(7.dp))
                                                .clickable(enabled = !isTesting) {
                                                    scope.launch {
                                                        testingMap[item.id] = true
                                                        val res = onTestKey(item)
                                                        latencyMap[item.id] = res.latencyMs
                                                        testingMap[item.id] = false
                                                    }
                                                }
                                                .padding(horizontal = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (isTesting) {
                                                CircularProgressIndicator(
                                                    strokeWidth = 1.6.dp,
                                                    color = colors.accent,
                                                    modifier = Modifier.size(11.dp),
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Refresh,
                                                    contentDescription = null,
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            }
                                            Text(
                                                text = if (isFa) "تست" else "Test",
                                                color = colors.textPrimary,
                                                fontSize = 11.sp,
                                            )
                                        }

                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(7.dp))
                                                .clickable {
                                                    onApiKeysChange(apiKeys.filterNot { it.id == item.id })
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = null,
                                                tint = colors.danger,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }

                                if (!item.lastError.isNullOrBlank()) {
                                    Text(
                                        text = item.lastError,
                                        color = colors.danger,
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            // Footer: Privacy note + Test All
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgCanvas.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = colors.success,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (isFa) {
                            "کلیدها با Android Keystore روی دستگاه رمزنگاری می‌شوند."
                        } else {
                            "Keys are encrypted locally with Android Keystore."
                        },
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                    )
                }

                Spacer(modifier = Modifier.size(8.dp))

                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .alpha(if (apiKeys.isNotEmpty() && !isTestingAll) 1f else 0.45f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgElevated)
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(8.dp))
                        .clickable(enabled = apiKeys.isNotEmpty() && !isTestingAll) {
                            scope.launch {
                                isTestingAll = true
                                for (k in apiKeys.filter { it.enabled }) {
                                    testingMap[k.id] = true
                                    val res = onTestKey(k)
                                    latencyMap[k.id] = res.latencyMs
                                    testingMap[k.id] = false
                                }
                                isTestingAll = false
                            }
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (isTestingAll) {
                        CircularProgressIndicator(
                            strokeWidth = 1.8.dp,
                            color = colors.accent,
                            modifier = Modifier.size(12.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Text(
                        text = if (isFa) "تست همه" else "Test All",
                        color = colors.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun KeyStatusChip(
    item: ApiKeyItem,
    remainingSec: Long,
    latencyMs: Long?,
    isFa: Boolean,
) {
    val colors = LocalSubooliColors.current
    when {
        item.status == ApiKeyStatus.RATE_LIMITED && remainingSec > 0L -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = colors.warning, modifier = Modifier.size(13.dp))
                Text(
                    text = if (isFa) "محدودیت (${remainingSec}ث)" else "Cooldown (${remainingSec}s)",
                    color = colors.warning,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        item.status == ApiKeyStatus.HEALTHY -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(13.dp))
                Text(
                    text = buildString {
                        append(if (isFa) "سالم" else "Healthy")
                        if (latencyMs != null && latencyMs > 0L) append(" · ${latencyMs}ms")
                    },
                    color = colors.success,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        item.status == ApiKeyStatus.INVALID -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = colors.danger, modifier = Modifier.size(13.dp))
                Text(
                    text = if (isFa) "نامعتبر" else "Invalid",
                    color = colors.danger,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        else -> {
            Text(
                text = if (isFa) "تست نشده" else "Idle",
                color = colors.textMuted,
                fontSize = 11.sp,
            )
        }
    }
}
