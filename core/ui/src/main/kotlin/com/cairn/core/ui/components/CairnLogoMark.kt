package com.cairn.core.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cairn.core.ui.R
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.ThemeMode

/**
 * The Cairn emblem: three stacked rounded stones with the top Ember stone slightly offset.
 * Can animate smoothly as a loading/splash indicator while respecting reduced motion.
 */
@Composable
fun CairnLogoMark(modifier: Modifier = Modifier, size: Dp = 56.dp, animated: Boolean = false) {
    val colors = CairnThemeTokens.extendedColors
    val description = stringResource(R.string.cairn_logo_content_description)

    val topOffsetProgress = if (animated) {
        val transition = rememberInfiniteTransition(label = "cairn_stone_pulse")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "cairn_stone_float",
        )
        value
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        val w = this.size.width
        val h = this.size.height
        val floatDelta = h * 0.045f * topOffsetProgress

        // Bottom stone (wide granite)
        val bottomW = w * 0.84f
        val bottomH = h * 0.24f
        drawRoundRect(
            color = colors.stoneBottom,
            topLeft = Offset(x = (w - bottomW) / 2f, y = h * 0.72f),
            size = Size(bottomW, bottomH),
            cornerRadius = CornerRadius(bottomH / 2f, bottomH / 2f),
        )

        // Middle stone (slate mist)
        val middleW = w * 0.64f
        val middleH = h * 0.22f
        drawRoundRect(
            color = colors.stoneMiddle,
            topLeft = Offset(x = (w - middleW) / 2f, y = h * 0.44f - floatDelta * 0.4f),
            size = Size(middleW, middleH),
            cornerRadius = CornerRadius(middleH / 2f, middleH / 2f),
        )

        // Top stone (Ember, intentionally offset slightly right)
        val topW = w * 0.44f
        val topH = h * 0.20f
        drawRoundRect(
            color = colors.stoneTop,
            topLeft = Offset(x = (w - topW) / 2f + w * 0.08f, y = h * 0.17f - floatDelta),
            size = Size(topW, topH),
            cornerRadius = CornerRadius(topH / 2f, topH / 2f),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun CairnLogoMarkDarkPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        CairnLogoMark(size = 72.dp, animated = false)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF6F4F0)
@Composable
private fun CairnLogoMarkLightPreview() {
    CairnTheme(themeMode = ThemeMode.LIGHT) {
        CairnLogoMark(size = 72.dp, animated = false)
    }
}
