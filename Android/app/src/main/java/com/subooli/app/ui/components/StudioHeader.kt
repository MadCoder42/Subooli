package com.subooli.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.data.ApiKeyPoolManager
import com.subooli.app.model.ApiKeyItem
import com.subooli.app.model.ApiKeyStatus
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.ThemeMode
import com.subooli.app.ui.theme.LocalSubooliColors

@Composable
fun StudioHeader(
    aspectRatio: AspectRatioMode,
    language: AppLanguage,
    theme: ThemeMode,
    apiKeys: List<ApiKeyItem>,
    canExport: Boolean,
    isCompactWidth: Boolean,
    onAspectRatioChange: (AspectRatioMode) -> Unit,
    onToggleLanguage: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenApiSheet: () -> Unit,
    onOpenExportSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val isFa = language == AppLanguage.FA

    val now = System.currentTimeMillis()
    val enabledKeys = apiKeys.filter { it.enabled }
    val availableKeys = enabledKeys.filter { ApiKeyPoolManager.isKeyAvailable(it, now) }
    val hasHealthy = availableKeys.any { it.status == ApiKeyStatus.HEALTHY }

    val keyDotColor = when {
        enabledKeys.isEmpty() -> colors.danger
        availableKeys.isEmpty() -> colors.danger
        hasHealthy -> colors.success
        else -> colors.warning
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .background(colors.bgSurface)
            .padding(horizontal = if (isCompactWidth) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Brand Logo
        BrandLogo(compact = isCompactWidth)

        // Center: Aspect Ratio Segmented Control (9:16 | 16:9)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(colors.bgElevated)
                .border(1.dp, colors.borderSubtle, RoundedCornerShape(9.dp))
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AspectSegmentButton(
                label = "9:16",
                selected = aspectRatio == AspectRatioMode.PORTRAIT_9_16,
                icon = Icons.Rounded.Smartphone,
                onClick = { onAspectRatioChange(AspectRatioMode.PORTRAIT_9_16) },
            )
            AspectSegmentButton(
                label = "16:9",
                selected = aspectRatio == AspectRatioMode.LANDSCAPE_16_9,
                icon = Icons.Rounded.Tv,
                onClick = { onAspectRatioChange(AspectRatioMode.LANDSCAPE_16_9) },
            )
        }

        // End: Language, Theme, API Keys, Export CTA
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Language Toggle
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgElevated)
                    .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleLanguage)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isFa) "EN" else "FA",
                    color = colors.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Theme Toggle
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgElevated)
                    .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleTheme),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (theme == ThemeMode.DARK) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = if (isFa) "تغییر تم" else "Toggle theme",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }

            // API Keys button with semantic health dot
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgElevated)
                    .border(1.dp, colors.borderSubtle, RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenApiSheet),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = if (isFa) "کلیدهای API" else "API Keys",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-4).dp, y = 4.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(keyDotColor)
                        .border(1.dp, colors.bgElevated, CircleShape),
                )
            }

            // Primary Coral Export CTA
            Row(
                modifier = Modifier
                    .height(32.dp)
                    .alpha(if (canExport) 1f else 0.45f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        brush = Brush.linearGradient(listOf(colors.accent, colors.accent2))
                    )
                    .clickable(enabled = canExport, onClick = onOpenExportSheet)
                    .padding(horizontal = if (isCompactWidth) 9.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = if (isFa) "خروجی" else "Export",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
                if (!isCompactWidth) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isFa) "خروجی" else "Export",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun AspectSegmentButton(
    label: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val colors = LocalSubooliColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) colors.bgSurface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) colors.textPrimary else colors.textSecondary,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            color = if (selected) colors.textPrimary else colors.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}
