package com.subooli.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subooli.app.ui.theme.LocalSubooliColors

@Composable
fun BrandLogo(
    compact: Boolean = false,
    iconSize: Dp = if (compact) 28.dp else 30.dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            Canvas(modifier = Modifier.size(iconSize)) {
                val s = size.width / 64f
                val grad = Brush.linearGradient(
                    colors = listOf(Color(0xFFFF5E3A), Color(0xFFFF9F2E)),
                    start = Offset(6f * s, 4f * s),
                    end = Offset(58f * s, 60f * s),
                )

                // Rounded Coral -> Amber squircle
                drawRoundRect(
                    brush = grad,
                    topLeft = Offset(2f * s, 2f * s),
                    size = Size(60f * s, 60f * s),
                    cornerRadius = CornerRadius(16f * s, 16f * s),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(3f * s, 3f * s),
                    size = Size(58f * s, 58f * s),
                    cornerRadius = CornerRadius(15f * s, 15f * s),
                    style = Stroke(width = 1.5f * s),
                )

                // Three rhythmic soundwave bars
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.92f),
                    topLeft = Offset(15.5f * s, 21f * s),
                    size = Size(7.5f * s, 15f * s),
                    cornerRadius = CornerRadius(3.75f * s, 3.75f * s),
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(28.25f * s, 13f * s),
                    size = Size(7.5f * s, 23f * s),
                    cornerRadius = CornerRadius(3.75f * s, 3.75f * s),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.92f),
                    topLeft = Offset(41f * s, 17f * s),
                    size = Size(7.5f * s, 15f * s),
                    cornerRadius = CornerRadius(3.75f * s, 3.75f * s),
                )

                // Subtitle pill + secondary segment
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(13f * s, 42f * s),
                    size = Size(23f * s, 9.5f * s),
                    cornerRadius = CornerRadius(4.75f * s, 4.75f * s),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.52f),
                    topLeft = Offset(39f * s, 42f * s),
                    size = Size(12f * s, 9.5f * s),
                    cornerRadius = CornerRadius(4.75f * s, 4.75f * s),
                )
            }

            if (!compact) {
                Spacer(modifier = Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "Subooli",
                        color = colors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .background(
                                brush = Brush.linearGradient(
                                    listOf(Color(0xFFFF5E3A), Color(0xFFFF9F2E))
                                ),
                                shape = CircleShape,
                            )
                    )
                }
            }
        }
    }
}
