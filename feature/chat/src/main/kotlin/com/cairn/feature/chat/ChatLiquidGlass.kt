package com.cairn.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cairn.core.ui.theme.CairnThemeTokens

/**
 * Semantic translucent color palette for liquid glass chat surfaces,
 * derived dynamically from [MaterialTheme.colorScheme] and [CairnThemeTokens].
 */
@Immutable
internal data class ChatGlassPalette(
    val isDark: Boolean,
    val bodyTop: Color,
    val bodyMid: Color,
    val bodyBottom: Color,
    val userTop: Color,
    val userBottom: Color,
    val rimTop: Color,
    val rimMid: Color,
    val rimBottom: Color,
    val userRimTop: Color,
    val userRimBottom: Color,
    val sheenTop: Color,
    val userSheenTop: Color,
    val shadowOuter: Color,
    val shadowInner: Color,
    val headerScrimTop: Color,
    val headerScrimBottom: Color,
    val bottomScrim: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val glowAccent: Color,
    val pillSurface: Color,
    val pillRim: Color,
    val subtleSurface: Color,
    val composerGlow: Color,
    val warningTop: Color,
    val warningBottom: Color,
    val warningRim: Color,
    val errorTop: Color,
    val errorBottom: Color,
    val errorRim: Color,
    val sheetContainer: Color,
)

@Composable
internal fun rememberChatGlassPalette(): ChatGlassPalette {
    val cs = MaterialTheme.colorScheme
    val ext = CairnThemeTokens.extendedColors
    val isDark = cs.background.luminance() < 0.5f

    return remember(cs, ext, isDark) {
        if (isDark) {
            ChatGlassPalette(
                isDark = true,
                bodyTop = cs.surfaceContainerHigh.copy(alpha = 0.70f),
                bodyMid = cs.surface.copy(alpha = 0.56f),
                bodyBottom = cs.surfaceContainerLowest.copy(alpha = 0.74f),
                userTop = cs.primary.copy(alpha = 0.30f),
                userBottom = cs.primaryContainer.copy(alpha = 0.58f),
                rimTop = Color.White.copy(alpha = 0.30f),
                rimMid = cs.outline.copy(alpha = 0.22f),
                rimBottom = Color.White.copy(alpha = 0.10f),
                userRimTop = Color.White.copy(alpha = 0.44f),
                userRimBottom = cs.primary.copy(alpha = 0.32f),
                sheenTop = Color.White.copy(alpha = 0.12f),
                userSheenTop = Color.White.copy(alpha = 0.20f),
                shadowOuter = Color.Black.copy(alpha = 0.24f),
                shadowInner = Color.Black.copy(alpha = 0.38f),
                headerScrimTop = cs.background.copy(alpha = 0.90f),
                headerScrimBottom = cs.background.copy(alpha = 0.0f),
                bottomScrim = cs.background.copy(alpha = 0.88f),
                glowPrimary = cs.primary.copy(alpha = 0.15f),
                glowSecondary = ext.offlineReady.copy(alpha = 0.11f),
                glowAccent = ext.experimental.copy(alpha = 0.08f),
                pillSurface = cs.surfaceContainerHigh.copy(alpha = 0.62f),
                pillRim = Color.White.copy(alpha = 0.18f),
                subtleSurface = cs.surfaceContainerHighest.copy(alpha = 0.42f),
                composerGlow = cs.primary.copy(alpha = 0.28f),
                warningTop = ext.warningContainer.copy(alpha = 0.78f),
                warningBottom = ext.warningContainer.copy(alpha = 0.52f),
                warningRim = ext.warning.copy(alpha = 0.42f),
                errorTop = cs.errorContainer.copy(alpha = 0.82f),
                errorBottom = cs.errorContainer.copy(alpha = 0.58f),
                errorRim = cs.error.copy(alpha = 0.42f),
                sheetContainer = cs.surfaceContainerLow.copy(alpha = 0.95f),
            )
        } else {
            ChatGlassPalette(
                isDark = false,
                bodyTop = Color.White.copy(alpha = 0.86f),
                bodyMid = cs.surfaceVariant.copy(alpha = 0.68f),
                bodyBottom = cs.surface.copy(alpha = 0.80f),
                userTop = Color.White.copy(alpha = 0.82f),
                userBottom = cs.primaryContainer.copy(alpha = 0.74f),
                rimTop = Color.White.copy(alpha = 0.95f),
                rimMid = cs.outline.copy(alpha = 0.26f),
                rimBottom = Color.White.copy(alpha = 0.64f),
                userRimTop = Color.White.copy(alpha = 0.96f),
                userRimBottom = cs.primary.copy(alpha = 0.34f),
                sheenTop = Color.White.copy(alpha = 0.62f),
                userSheenTop = Color.White.copy(alpha = 0.56f),
                shadowOuter = Color.Black.copy(alpha = 0.06f),
                shadowInner = Color.Black.copy(alpha = 0.11f),
                headerScrimTop = cs.background.copy(alpha = 0.92f),
                headerScrimBottom = cs.background.copy(alpha = 0.0f),
                bottomScrim = cs.background.copy(alpha = 0.88f),
                glowPrimary = cs.primary.copy(alpha = 0.10f),
                glowSecondary = ext.offlineReady.copy(alpha = 0.09f),
                glowAccent = ext.experimental.copy(alpha = 0.07f),
                pillSurface = Color.White.copy(alpha = 0.72f),
                pillRim = Color.White.copy(alpha = 0.88f),
                subtleSurface = cs.surfaceContainer.copy(alpha = 0.65f),
                composerGlow = cs.primary.copy(alpha = 0.22f),
                warningTop = ext.warningContainer.copy(alpha = 0.88f),
                warningBottom = ext.warningContainer.copy(alpha = 0.68f),
                warningRim = ext.warning.copy(alpha = 0.38f),
                errorTop = cs.errorContainer.copy(alpha = 0.90f),
                errorBottom = cs.errorContainer.copy(alpha = 0.74f),
                errorRim = cs.error.copy(alpha = 0.34f),
                sheetContainer = cs.surfaceContainerLowest.copy(alpha = 0.96f),
            )
        }
    }
}

/**
 * Full-bleed atmospheric backdrop behind the chat canvas so translucent liquid glass
 * cards, bubbles, and the floating composer pill pick up subtle depth.
 */
@Composable
internal fun ChatAmbientBackdrop(palette: ChatGlassPalette, modifier: Modifier = Modifier) {
    val base = MaterialTheme.colorScheme.background
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(base)
            .drawBehind {
                val w = size.width
                val h = size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.glowPrimary, Color.Transparent),
                        center = Offset(x = w * 0.88f, y = h * 0.10f),
                        radius = w * 0.78f,
                    ),
                    center = Offset(x = w * 0.88f, y = h * 0.10f),
                    radius = w * 0.78f,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.glowSecondary, Color.Transparent),
                        center = Offset(x = w * 0.08f, y = h * 0.42f),
                        radius = w * 0.72f,
                    ),
                    center = Offset(x = w * 0.08f, y = h * 0.42f),
                    radius = w * 0.72f,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.glowAccent, Color.Transparent),
                        center = Offset(x = w * 0.76f, y = h * 0.82f),
                        radius = w * 0.82f,
                    ),
                    center = Offset(x = w * 0.76f, y = h * 0.82f),
                    radius = w * 0.82f,
                )
            },
    )
}

/**
 * Renders a layered liquid glass surface with soft outer shadow, translucent vertical
 * gradient fill, upper specular highlight sheen, and crisp diagonal rim stroke.
 */
internal fun Modifier.chatLiquidGlass(
    shape: Shape,
    topColor: Color,
    midColor: Color,
    bottomColor: Color,
    rimTop: Color,
    rimMid: Color,
    rimBottom: Color,
    sheenTop: Color,
    shadowOuter: Color = Color.Transparent,
    shadowInner: Color = Color.Transparent,
    strokeWidth: Dp = 1.dp,
    elevationSpread: Dp = 0.dp,
): Modifier = this
    .drawBehind {
        if (elevationSpread > 0.dp && (shadowOuter.alpha > 0f || shadowInner.alpha > 0f)) {
            val spreadPx = elevationSpread.toPx()
            val radiusPx = when (shape) {
                is RoundedCornerShape -> shape.bottomEnd.toPx(size, this)
                else -> 24.dp.toPx()
            }
            if (shadowOuter.alpha > 0f) {
                drawRoundRect(
                    color = shadowOuter,
                    topLeft = Offset(-spreadPx * 0.35f, spreadPx * 0.45f),
                    size = Size(size.width + spreadPx * 0.7f, size.height + spreadPx * 0.7f),
                    cornerRadius = CornerRadius(radiusPx + spreadPx * 0.4f),
                )
            }
            if (shadowInner.alpha > 0f) {
                drawRoundRect(
                    color = shadowInner,
                    topLeft = Offset(0f, spreadPx * 0.25f),
                    size = Size(size.width, size.height + spreadPx * 0.12f),
                    cornerRadius = CornerRadius(radiusPx + 1.dp.toPx()),
                )
            }
        }
    }
    .clip(shape)
    .background(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to topColor,
                0.48f to midColor,
                1.0f to bottomColor,
            ),
        ),
        shape = shape,
    )
    .drawWithContent {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply {
            when (outline) {
                is Outline.Rounded -> addRoundRect(outline.roundRect)
                is Outline.Rectangle -> addRect(outline.rect)
                is Outline.Generic -> addPath(outline.path)
            }
        }
        // Subtle top inner specular highlight behind text/icons.
        clipPath(path) {
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to sheenTop,
                        0.40f to Color.Transparent,
                    ),
                    startY = 0f,
                    endY = size.height * 0.52f,
                ),
            )
        }
        drawContent()
        // Crisp diagonal glass rim border drawn on top so edges catch light cleanly.
        val rimBrush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to rimTop,
                0.45f to rimMid,
                1.0f to rimBottom,
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        drawPath(
            path = path,
            brush = rimBrush,
            style = Stroke(width = strokeWidth.toPx()),
        )
    }

internal fun Modifier.chatLiquidGlassPill(
    palette: ChatGlassPalette,
    shape: Shape = RoundedCornerShape(999.dp),
): Modifier = chatLiquidGlass(
    shape = shape,
    topColor = palette.pillSurface,
    midColor = palette.pillSurface.copy(alpha = palette.pillSurface.alpha * 0.88f),
    bottomColor = palette.subtleSurface,
    rimTop = palette.rimTop,
    rimMid = palette.pillRim,
    rimBottom = palette.rimBottom,
    sheenTop = palette.sheenTop,
)
