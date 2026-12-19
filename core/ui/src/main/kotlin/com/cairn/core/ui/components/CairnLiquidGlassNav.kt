package com.cairn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.domain.model.ThemeMode

/**
 * Extra bottom clearance reserved by top-level scrolling lists and FABs when the
 * floating [LiquidGlassBottomBar] overlays the viewport.
 */
val LocalCairnBottomBarPadding = compositionLocalOf<Dp> { 0.dp }

/**
 * Estimated resting height of the floating [LiquidGlassBottomBar], excluding system nav bars.
 */
val CairnLiquidGlassBarClearance: Dp = 88.dp

@Immutable
data class LiquidGlassTabItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

@Immutable
data class LiquidGlassSegmentItem(val label: String, val testTag: String)

@Immutable
private data class LiquidGlassPalette(
    val isDark: Boolean,
    val bodyTop: Color,
    val bodyMid: Color,
    val bodyBottom: Color,
    val rimTop: Color,
    val rimMid: Color,
    val rimBottom: Color,
    val sheenTop: Color,
    val shadowOuter: Color,
    val shadowInner: Color,
    val indicatorTop: Color,
    val indicatorBottom: Color,
    val indicatorRimTop: Color,
    val indicatorRimBottom: Color,
    val indicatorSheen: Color,
    val causticGlow: Color,
    val selectedIconTint: Color,
    val selectedLabelColor: Color,
    val unselectedTint: Color,
    val scrimBottom: Color,
)

@Composable
private fun rememberLiquidGlassPalette(): LiquidGlassPalette {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    return remember(cs, isDark) {
        if (isDark) {
            LiquidGlassPalette(
                isDark = true,
                bodyTop = cs.surfaceContainerHigh.copy(alpha = 0.72f),
                bodyMid = cs.surface.copy(alpha = 0.56f),
                bodyBottom = cs.surfaceContainerLowest.copy(alpha = 0.76f),
                rimTop = Color.White.copy(alpha = 0.34f),
                rimMid = cs.outline.copy(alpha = 0.24f),
                rimBottom = Color.White.copy(alpha = 0.14f),
                sheenTop = Color.White.copy(alpha = 0.13f),
                shadowOuter = Color.Black.copy(alpha = 0.28f),
                shadowInner = Color.Black.copy(alpha = 0.42f),
                indicatorTop = cs.primary.copy(alpha = 0.30f),
                indicatorBottom = cs.primary.copy(alpha = 0.14f),
                indicatorRimTop = Color.White.copy(alpha = 0.46f),
                indicatorRimBottom = cs.primary.copy(alpha = 0.28f),
                indicatorSheen = Color.White.copy(alpha = 0.22f),
                causticGlow = cs.primary.copy(alpha = 0.26f),
                selectedIconTint = cs.primary,
                selectedLabelColor = cs.onSurface,
                unselectedTint = cs.onSurfaceVariant.copy(alpha = 0.86f),
                scrimBottom = cs.background.copy(alpha = 0.62f),
            )
        } else {
            LiquidGlassPalette(
                isDark = false,
                bodyTop = Color.White.copy(alpha = 0.78f),
                bodyMid = cs.surfaceVariant.copy(alpha = 0.56f),
                bodyBottom = cs.surface.copy(alpha = 0.74f),
                rimTop = Color.White.copy(alpha = 0.94f),
                rimMid = cs.outline.copy(alpha = 0.30f),
                rimBottom = Color.White.copy(alpha = 0.62f),
                sheenTop = Color.White.copy(alpha = 0.62f),
                shadowOuter = Color.Black.copy(alpha = 0.08f),
                shadowInner = Color.Black.copy(alpha = 0.14f),
                indicatorTop = Color.White.copy(alpha = 0.72f),
                indicatorBottom = cs.primary.copy(alpha = 0.16f),
                indicatorRimTop = Color.White.copy(alpha = 0.96f),
                indicatorRimBottom = cs.primary.copy(alpha = 0.34f),
                indicatorSheen = Color.White.copy(alpha = 0.55f),
                causticGlow = cs.primary.copy(alpha = 0.20f),
                selectedIconTint = cs.primary,
                selectedLabelColor = cs.onSurface,
                unselectedTint = cs.onSurfaceVariant.copy(alpha = 0.88f),
                scrimBottom = cs.background.copy(alpha = 0.56f),
            )
        }
    }
}

private val GlassCapsuleShape = RoundedCornerShape(32.dp)
private val GlassIndicatorShape = RoundedCornerShape(26.dp)
private val GlassPillShape = RoundedCornerShape(999.dp)
private val BarHorizontalPadding = 16.dp
private val BarBottomPadding = 10.dp
private val BarInnerPadding = 6.dp
private val RailOuterPadding = 12.dp
private val RailWidth = 84.dp

@Composable
fun LiquidGlassBottomBar(
    items: List<LiquidGlassTabItem>,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val palette = rememberLiquidGlassPalette()
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    var lastIndex by remember { mutableIntStateOf(safeIndex) }
    val movingForward = safeIndex >= lastIndex
    SideEffect {
        lastIndex = safeIndex
    }

    val leadingSpring = spring<Dp>(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium)
    val trailingSpring = spring<Dp>(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.55f to palette.scrimBottom.copy(alpha = palette.scrimBottom.alpha * 0.45f),
                        1.0f to palette.scrimBottom,
                    ),
                ),
            )
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(
                start = BarHorizontalPadding,
                end = BarHorizontalPadding,
                top = 8.dp,
                bottom = BarBottomPadding,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .defaultMinSize(minHeight = 64.dp)
                .drawGlassShadow(palette = palette, cornerRadius = 32.dp),
        ) {
            val innerWidth = (maxWidth - BarInnerPadding * 2).coerceAtLeast(1.dp)
            val slotWidth = innerWidth / items.size
            val targetStart = slotWidth * safeIndex
            val targetEnd = targetStart + slotWidth

            val indicatorStart by animateDpAsState(
                targetValue = targetStart,
                animationSpec = if (movingForward) trailingSpring else leadingSpring,
                label = "glass_bar_indicator_start",
            )
            val indicatorEnd by animateDpAsState(
                targetValue = targetEnd,
                animationSpec = if (movingForward) leadingSpring else trailingSpring,
                label = "glass_bar_indicator_end",
            )
            val activeWidth = (indicatorEnd - indicatorStart).coerceAtLeast(slotWidth * 0.85f)
            val causticCenterFraction =
                (((indicatorStart + indicatorEnd) / 2f) / innerWidth).coerceIn(0f, 1f)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(GlassCapsuleShape)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to palette.bodyTop,
                                0.48f to palette.bodyMid,
                                1.0f to palette.bodyBottom,
                            ),
                        ),
                    )
                    .drawBehind {
                        // Top specular glass sheen
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(palette.sheenTop, Color.Transparent),
                                startY = 0f,
                                endY = size.height * 0.52f,
                            ),
                        )
                        // Refracted caustic glow tracking the liquid pill
                        val glowCenterX = BarInnerPadding.toPx() +
                            causticCenterFraction * (size.width - BarInnerPadding.toPx() * 2f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.causticGlow, Color.Transparent),
                                center = Offset(glowCenterX, size.height * 0.54f),
                                radius = size.height * 1.15f,
                            ),
                            radius = size.height * 1.15f,
                            center = Offset(glowCenterX, size.height * 0.54f),
                        )
                        // Subtle bottom bounce highlight
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, palette.rimBottom.copy(alpha = 0.25f)),
                                startY = size.height * 0.72f,
                                endY = size.height,
                            ),
                        )
                    }
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            colorStops = arrayOf(
                                0.0f to palette.rimTop,
                                0.45f to palette.rimMid,
                                1.0f to palette.rimBottom,
                            ),
                            start = Offset.Zero,
                            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                        ),
                        shape = GlassCapsuleShape,
                    )
                    .padding(BarInnerPadding),
            ) {
                // Sliding liquid indicator droplet
                Box(
                    modifier = Modifier
                        .matchParentSize(),
                ) {
                    Box(
                        modifier = Modifier
                            .offset(x = indicatorStart)
                            .width(activeWidth)
                            .fillMaxHeight()
                            .clip(GlassIndicatorShape)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(palette.indicatorTop, palette.indicatorBottom),
                                ),
                            )
                            .drawBehind {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(palette.indicatorSheen, Color.Transparent),
                                        startY = 0f,
                                        endY = size.height * 0.48f,
                                    ),
                                )
                            }
                            .border(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    colors = listOf(palette.indicatorRimTop, palette.indicatorRimBottom),
                                ),
                                shape = GlassIndicatorShape,
                            ),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items.forEachIndexed { index, item ->
                        val isSelected = index == safeIndex
                        val iconTint by animateColorAsState(
                            targetValue = if (isSelected) palette.selectedIconTint else palette.unselectedTint,
                            animationSpec = tween(durationMillis = 180),
                            label = "glass_tab_icon_tint",
                        )
                        val labelColor by animateColorAsState(
                            targetValue = if (isSelected) palette.selectedLabelColor else palette.unselectedTint,
                            animationSpec = tween(durationMillis = 180),
                            label = "glass_tab_label_color",
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.08f else 1.0f,
                            animationSpec = spring(
                                dampingRatio = 0.62f,
                                stiffness = Spring.StiffnessMedium,
                            ),
                            label = "glass_tab_icon_scale",
                        )
                        val interactionSource = remember { MutableInteractionSource() }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
                                .clip(GlassIndicatorShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = ripple(
                                        bounded = true,
                                        color = MaterialTheme.colorScheme.primary,
                                    ),
                                    role = Role.Tab,
                                    onClick = { onItemSelected(index) },
                                )
                                .semantics {
                                    selected = isSelected
                                    role = Role.Tab
                                    contentDescription = item.label
                                }
                                .padding(horizontal = 4.dp, vertical = 7.dp)
                                .testTag(item.testTag),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    },
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = labelColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LiquidGlassNavigationRail(
    items: List<LiquidGlassTabItem>,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val palette = rememberLiquidGlassPalette()
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    var lastIndex by remember { mutableIntStateOf(safeIndex) }
    val movingDown = safeIndex >= lastIndex
    SideEffect {
        lastIndex = safeIndex
    }

    val leadingSpring = spring<Dp>(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium)
    val trailingSpring = spring<Dp>(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow)
    val slotHeight = 68.dp
    val slotSpacing = 6.dp
    val step = slotHeight + slotSpacing

    Box(
        modifier = modifier
            .fillMaxHeight()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
            .padding(start = RailOuterPadding, top = 16.dp, bottom = 16.dp, end = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        val totalHeight = slotHeight * items.size + slotSpacing * (items.size - 1)
        val targetTop = step * safeIndex
        val targetBottom = targetTop + slotHeight

        val indicatorTop by animateDpAsState(
            targetValue = targetTop,
            animationSpec = if (movingDown) trailingSpring else leadingSpring,
            label = "glass_rail_indicator_top",
        )
        val indicatorBottom by animateDpAsState(
            targetValue = targetBottom,
            animationSpec = if (movingDown) leadingSpring else trailingSpring,
            label = "glass_rail_indicator_bottom",
        )
        val activeHeight = (indicatorBottom - indicatorTop).coerceAtLeast(slotHeight * 0.85f)
        val causticFraction =
            (((indicatorTop + indicatorBottom) / 2f) / totalHeight).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .width(RailWidth)
                .drawGlassShadow(palette = palette, cornerRadius = 32.dp)
                .clip(GlassCapsuleShape)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to palette.bodyTop,
                            0.5f to palette.bodyMid,
                            1.0f to palette.bodyBottom,
                        ),
                    ),
                )
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(palette.sheenTop, Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.35f,
                        ),
                    )
                    val glowY = BarInnerPadding.toPx() +
                        causticFraction * (size.height - BarInnerPadding.toPx() * 2f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(palette.causticGlow, Color.Transparent),
                            center = Offset(size.width * 0.5f, glowY),
                            radius = size.width * 0.95f,
                        ),
                        radius = size.width * 0.95f,
                        center = Offset(size.width * 0.5f, glowY),
                    )
                }
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to palette.rimTop,
                            0.45f to palette.rimMid,
                            1.0f to palette.rimBottom,
                        ),
                        start = Offset.Zero,
                        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                    ),
                    shape = GlassCapsuleShape,
                )
                .padding(BarInnerPadding),
        ) {
            // Sliding vertical liquid indicator droplet
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(totalHeight),
            ) {
                Box(
                    modifier = Modifier
                        .offset(y = indicatorTop)
                        .fillMaxWidth()
                        .height(activeHeight)
                        .clip(GlassIndicatorShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(palette.indicatorTop, palette.indicatorBottom),
                            ),
                        )
                        .drawBehind {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(palette.indicatorSheen, Color.Transparent),
                                    startY = 0f,
                                    endY = size.height * 0.45f,
                                ),
                            )
                        }
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(palette.indicatorRimTop, palette.indicatorRimBottom),
                            ),
                            shape = GlassIndicatorShape,
                        ),
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(slotSpacing),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = index == safeIndex
                    val iconTint by animateColorAsState(
                        targetValue = if (isSelected) palette.selectedIconTint else palette.unselectedTint,
                        animationSpec = tween(durationMillis = 180),
                        label = "glass_rail_icon_tint",
                    )
                    val labelColor by animateColorAsState(
                        targetValue = if (isSelected) palette.selectedLabelColor else palette.unselectedTint,
                        animationSpec = tween(durationMillis = 180),
                        label = "glass_rail_label_color",
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.08f else 1.0f,
                        animationSpec = spring(
                            dampingRatio = 0.62f,
                            stiffness = Spring.StiffnessMedium,
                        ),
                        label = "glass_rail_icon_scale",
                    )
                    val interactionSource = remember { MutableInteractionSource() }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minWidth = 48.dp, minHeight = slotHeight)
                            .clip(GlassIndicatorShape)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(
                                    bounded = true,
                                    color = MaterialTheme.colorScheme.primary,
                                ),
                                role = Role.Tab,
                                onClick = { onItemSelected(index) },
                            )
                            .semantics {
                                selected = isSelected
                                role = Role.Tab
                                contentDescription = item.label
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp)
                            .testTag(item.testTag),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                },
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LiquidGlassSegmentedTabs(
    items: List<LiquidGlassSegmentItem>,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val palette = rememberLiquidGlassPalette()
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    var lastIndex by remember { mutableIntStateOf(safeIndex) }
    val movingForward = safeIndex >= lastIndex
    SideEffect {
        lastIndex = safeIndex
    }

    val leadingSpring = spring<Dp>(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium)
    val trailingSpring = spring<Dp>(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow)
    val inset = 4.dp

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .drawGlassShadow(palette = palette, cornerRadius = 28.dp),
    ) {
        val innerWidth = (maxWidth - inset * 2).coerceAtLeast(1.dp)
        val slotWidth = innerWidth / items.size
        val targetStart = slotWidth * safeIndex
        val targetEnd = targetStart + slotWidth

        val indicatorStart by animateDpAsState(
            targetValue = targetStart,
            animationSpec = if (movingForward) trailingSpring else leadingSpring,
            label = "glass_segment_start",
        )
        val indicatorEnd by animateDpAsState(
            targetValue = targetEnd,
            animationSpec = if (movingForward) leadingSpring else trailingSpring,
            label = "glass_segment_end",
        )
        val activeWidth = (indicatorEnd - indicatorStart).coerceAtLeast(slotWidth * 0.85f)
        val causticCenterFraction =
            (((indicatorStart + indicatorEnd) / 2f) / innerWidth).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(GlassPillShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(palette.bodyTop, palette.bodyMid, palette.bodyBottom),
                    ),
                )
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(palette.sheenTop, Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.50f,
                        ),
                    )
                    val glowX = inset.toPx() + causticCenterFraction * (size.width - inset.toPx() * 2f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(palette.causticGlow, Color.Transparent),
                            center = Offset(glowX, size.height * 0.52f),
                            radius = size.height * 1.1f,
                        ),
                        radius = size.height * 1.1f,
                        center = Offset(glowX, size.height * 0.52f),
                    )
                }
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to palette.rimTop,
                            0.5f to palette.rimMid,
                            1.0f to palette.rimBottom,
                        ),
                        start = Offset.Zero,
                        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                    ),
                    shape = GlassPillShape,
                )
                .padding(inset),
        ) {
            Box(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .offset(x = indicatorStart)
                        .width(activeWidth)
                        .fillMaxHeight()
                        .clip(GlassPillShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(palette.indicatorTop, palette.indicatorBottom),
                            ),
                        )
                        .drawBehind {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(palette.indicatorSheen, Color.Transparent),
                                    startY = 0f,
                                    endY = size.height * 0.48f,
                                ),
                            )
                        }
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(palette.indicatorRimTop, palette.indicatorRimBottom),
                            ),
                            shape = GlassPillShape,
                        ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = index == safeIndex
                    val labelColor by animateColorAsState(
                        targetValue = if (isSelected) palette.selectedLabelColor else palette.unselectedTint,
                        animationSpec = tween(durationMillis = 180),
                        label = "glass_segment_label_color",
                    )
                    val interactionSource = remember { MutableInteractionSource() }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
                            .clip(GlassPillShape)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(
                                    bounded = true,
                                    color = MaterialTheme.colorScheme.primary,
                                ),
                                role = Role.Tab,
                                onClick = { onItemSelected(index) },
                            )
                            .semantics {
                                selected = isSelected
                                role = Role.Tab
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag(item.testTag),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun Modifier.drawGlassShadow(palette: LiquidGlassPalette, cornerRadius: Dp): Modifier = drawBehind {
    val radiusPx = cornerRadius.toPx()
    // Soft ambient outer halo — avoids muddy silhouette inside translucent glass fills
    drawRoundRect(
        color = palette.shadowOuter,
        topLeft = Offset(x = -2.dp.toPx(), y = 6.dp.toPx()),
        size = Size(width = size.width + 4.dp.toPx(), height = size.height + 2.dp.toPx()),
        cornerRadius = CornerRadius(radiusPx + 2.dp.toPx(), radiusPx + 2.dp.toPx()),
    )
    drawRoundRect(
        color = palette.shadowInner,
        topLeft = Offset(x = 2.dp.toPx(), y = 4.dp.toPx()),
        size = Size(width = size.width - 4.dp.toPx(), height = size.height),
        cornerRadius = CornerRadius(radiusPx, radiusPx),
        style = Stroke(width = 3.dp.toPx()),
    )
}

private val previewItems = listOf(
    LiquidGlassTabItem("Home", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    LiquidGlassTabItem("Explore", Icons.Filled.Explore, Icons.Outlined.Explore, "nav_explore"),
    LiquidGlassTabItem("Library", Icons.Filled.Inventory2, Icons.Outlined.Inventory2, "nav_library"),
    LiquidGlassTabItem("Chats", Icons.Filled.Forum, Icons.Outlined.Forum, "nav_chats"),
)

@Preview(name = "Liquid Glass Bar Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun LiquidGlassBottomBarDarkPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        LiquidGlassBottomBar(
            items = previewItems,
            selectedIndex = 1,
            onItemSelected = {},
        )
    }
}

@Preview(name = "Liquid Glass Bar Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Composable
private fun LiquidGlassBottomBarLightPreview() {
    CairnTheme(themeMode = ThemeMode.LIGHT) {
        LiquidGlassBottomBar(
            items = previewItems,
            selectedIndex = 0,
            onItemSelected = {},
        )
    }
}

@Preview(
    name = "Liquid Glass Bar 200%",
    fontScale = 2.0f,
    showBackground = true,
    backgroundColor = 0xFF14161A,
)
@Composable
private fun LiquidGlassBottomBarLargeFontPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        LiquidGlassBottomBar(
            items = previewItems,
            selectedIndex = 2,
            onItemSelected = {},
        )
    }
}

@Preview(name = "Liquid Glass Segmented Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun LiquidGlassSegmentedTabsPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.padding(16.dp)) {
            LiquidGlassSegmentedTabs(
                items = listOf(
                    LiquidGlassSegmentItem("Files", "tab_files"),
                    LiquidGlassSegmentItem("Model card", "tab_card"),
                ),
                selectedIndex = 0,
                onItemSelected = {},
            )
        }
    }
}
