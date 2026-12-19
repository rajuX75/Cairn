package com.cairn.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cairn.core.ui.R
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.error.AppError
import com.cairn.domain.model.ActiveModelStatus
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.ThemeMode

@Composable
fun CairnCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val border = BorderStroke(1.dp, CairnThemeTokens.extendedColors.cardBorder)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            border = border,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                content = content,
            )
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            border = border,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                content = content,
            )
        }
    }
}

@Composable
fun CairnSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun CompatibilityBadge(label: CompatibilityLabel, modifier: Modifier = Modifier) {
    val ext = CairnThemeTokens.extendedColors
    val cs = MaterialTheme.colorScheme

    val style = when (label) {
        CompatibilityLabel.EXCELLENT -> BadgeStyle(
            textRes = R.string.compat_excellent,
            icon = Icons.Outlined.CheckCircle,
            container = ext.offlineReadyContainer,
            content = ext.offlineReady,
        )
        CompatibilityLabel.GOOD -> BadgeStyle(
            textRes = R.string.compat_good,
            icon = Icons.Outlined.CheckCircle,
            container = cs.secondaryContainer,
            content = cs.onSecondaryContainer,
        )
        CompatibilityLabel.LIMITED -> BadgeStyle(
            textRes = R.string.compat_limited,
            icon = Icons.Outlined.WarningAmber,
            container = ext.warningContainer,
            content = ext.warning,
        )
        CompatibilityLabel.NOT_RECOMMENDED -> BadgeStyle(
            textRes = R.string.compat_not_recommended,
            icon = Icons.Outlined.ErrorOutline,
            container = cs.errorContainer,
            content = cs.onErrorContainer,
        )
        CompatibilityLabel.UNSUPPORTED -> BadgeStyle(
            textRes = R.string.compat_unsupported,
            icon = Icons.Outlined.Block,
            container = cs.surfaceVariant,
            content = cs.onSurfaceVariant,
        )
        CompatibilityLabel.EXPERIMENTAL -> BadgeStyle(
            textRes = R.string.compat_experimental,
            icon = Icons.Outlined.Science,
            container = ext.experimentalContainer,
            content = ext.experimental,
        )
    }

    val labelText = stringResource(style.textRes)
    Surface(
        modifier = modifier.semantics { contentDescription = labelText },
        shape = RoundedCornerShape(999.dp),
        color = style.container,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = style.icon,
                contentDescription = null,
                tint = style.content,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = labelText,
                style = MaterialTheme.typography.labelMedium,
                color = style.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class BadgeStyle(val textRes: Int, val icon: ImageVector, val container: Color, val content: Color)

@Composable
fun OfflineStatusChip(
    modifier: Modifier = Modifier,
    isOffline: Boolean = false,
    text: String = stringResource(
        if (isOffline) R.string.status_offline_mode_local else R.string.status_offline_ready,
    ),
    onClick: (() -> Unit)? = null,
) {
    val ext = CairnThemeTokens.extendedColors
    val container = if (isOffline) ext.warningContainer else ext.offlineReadyContainer
    val tint = if (isOffline) ext.warning else ext.offlineReady
    val a11yDescription = "$text. ${stringResource(R.string.status_offline_chip_cd)}"

    val pill: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = container,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(tint),
                )
                Icon(
                    imageVector = Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (onClick != null) {
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onClick)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = a11yDescription
                }
                .testTag("offline_status_chip"),
            contentAlignment = Alignment.Center,
        ) {
            pill()
        }
    } else {
        Box(modifier = modifier.testTag("offline_status_chip")) {
            pill()
        }
    }
}

@Composable
fun OfflineNoticeBanner(message: String, modifier: Modifier = Modifier, onInfoClick: (() -> Unit)? = null) {
    val ext = CairnThemeTokens.extendedColors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("offline_notice_banner"),
        shape = RoundedCornerShape(12.dp),
        color = ext.warningContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudOff,
                contentDescription = null,
                tint = ext.warning,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = ext.warning,
                modifier = Modifier.weight(1f),
            )
            if (onInfoClick != null) {
                TextButton(
                    onClick = onInfoClick,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("offline_notice_details_button"),
                ) {
                    Text(
                        text = stringResource(R.string.offline_notice_details),
                        color = ext.warning,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineModeSheet(isOffline: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val ext = CairnThemeTokens.extendedColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier.testTag("offline_mode_sheet"),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = if (isOffline) ext.warning else ext.offlineReady,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = stringResource(
                        if (isOffline) R.string.offline_sheet_title_offline else R.string.offline_sheet_title_ready,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            Text(
                text = stringResource(
                    if (isOffline) R.string.offline_sheet_subtitle_offline else R.string.offline_sheet_subtitle_ready,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = stringResource(R.string.offline_sheet_available_header),
                style = MaterialTheme.typography.titleSmall,
                color = ext.offlineReady,
            )
            OfflineSheetBullet(text = stringResource(R.string.offline_sheet_available_1))
            OfflineSheetBullet(text = stringResource(R.string.offline_sheet_available_2))
            OfflineSheetBullet(text = stringResource(R.string.offline_sheet_available_3))

            Text(
                text = stringResource(R.string.offline_sheet_online_header),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OfflineSheetBullet(text = stringResource(R.string.offline_sheet_online_1))
            OfflineSheetBullet(text = stringResource(R.string.offline_sheet_online_2))

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("offline_sheet_dismiss_button"),
            ) {
                Text(text = stringResource(R.string.offline_sheet_got_it))
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun OfflineSheetBullet(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun ModelStatusChip(
    status: ActiveModelStatus,
    modelName: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val ext = CairnThemeTokens.extendedColors
    val cs = MaterialTheme.colorScheme
    val chipStyle = when (status) {
        ActiveModelStatus.NO_MODEL -> ChipStyle(
            dotColor = cs.onSurfaceVariant,
            containerColor = cs.surfaceVariant,
            textColor = cs.onSurfaceVariant,
            label = stringResource(R.string.status_no_model_loaded),
        )
        ActiveModelStatus.IDLE -> ChipStyle(
            dotColor = cs.onSurfaceVariant,
            containerColor = cs.surfaceVariant,
            textColor = cs.onSurface,
            label = modelName ?: stringResource(R.string.status_no_model_loaded),
        )
        ActiveModelStatus.LOADING -> ChipStyle(
            dotColor = cs.primary,
            containerColor = cs.primaryContainer,
            textColor = cs.onPrimaryContainer,
            label = stringResource(R.string.status_model_loading),
        )
        ActiveModelStatus.READY -> ChipStyle(
            dotColor = ext.offlineReady,
            containerColor = ext.offlineReadyContainer,
            textColor = ext.offlineReady,
            label = modelName ?: stringResource(R.string.status_model_ready),
        )
        ActiveModelStatus.GENERATING -> ChipStyle(
            dotColor = cs.primary,
            containerColor = cs.primaryContainer,
            textColor = cs.onPrimaryContainer,
            label = stringResource(R.string.status_model_generating),
        )
        ActiveModelStatus.ERROR -> ChipStyle(
            dotColor = cs.error,
            containerColor = cs.errorContainer,
            textColor = cs.onErrorContainer,
            label = stringResource(R.string.status_model_error),
        )
    }

    val chipContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(chipStyle.dotColor),
            )
            Icon(
                imageVector = Icons.Outlined.Memory,
                contentDescription = null,
                tint = chipStyle.textColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = chipStyle.label,
                style = MaterialTheme.typography.labelMedium,
                color = chipStyle.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier
                .defaultMinSize(minHeight = 36.dp)
                .testTag("model_status_chip"),
            shape = RoundedCornerShape(999.dp),
            color = chipStyle.containerColor,
        ) {
            chipContent()
        }
    } else {
        Surface(
            modifier = modifier.testTag("model_status_chip"),
            shape = RoundedCornerShape(999.dp),
            color = chipStyle.containerColor,
        ) {
            chipContent()
        }
    }
}

private data class ChipStyle(val dotColor: Color, val containerColor: Color, val textColor: Color, val label: String)

@Composable
fun CairnMetricRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun CairnEmptyState(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.Info,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onAction,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("empty_state_action"),
            ) {
                Text(text = actionLabel)
            }
        }
    }
}

@Composable
fun CairnLoadingState(message: String = stringResource(R.string.loading_default), modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CairnLogoMark(size = 56.dp, animated = true)
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun CairnErrorState(error: AppError, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val (titleRes, bodyRes) = when (error) {
        is AppError.NetworkError -> R.string.error_network_title to R.string.error_network_body
        is AppError.RateLimited -> R.string.error_rate_limited_title to R.string.error_rate_limited_body
        is AppError.Gated -> R.string.error_gated_title to R.string.error_gated_body
        is AppError.InsufficientStorage -> R.string.error_storage_title to R.string.error_storage_body
        is AppError.OutOfMemory -> R.string.error_oom_title to R.string.error_oom_body
        is AppError.UnsupportedArchitecture ->
            R.string.error_unsupported_arch_title to
                R.string.error_unsupported_arch_body
        is AppError.Corrupt -> R.string.error_corrupt_title to R.string.error_corrupt_body
        is AppError.EngineCrash -> R.string.error_engine_title to R.string.error_engine_body
        is AppError.InvalidModelFile -> R.string.error_invalid_model_title to R.string.error_invalid_model_body
        is AppError.DuplicateDownload -> R.string.error_duplicate_title to R.string.error_duplicate_body
        is AppError.WifiRequired -> R.string.error_wifi_title to R.string.error_wifi_body
        else -> R.string.error_default_title to R.string.error_engine_body
    }

    CairnCard(modifier = modifier.testTag("cairn_error_state")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(bodyRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!error.technicalDetail.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = error.technicalDetail.orEmpty(),
                style = CairnMonoStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onRetry != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("error_retry_button"),
            ) {
                Text(text = stringResource(R.string.action_retry))
            }
        }
    }
}

@Preview(name = "Dark Badges", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Light Badges", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun CompatibilityBadgesPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompatibilityBadge(CompatibilityLabel.EXCELLENT)
            CompatibilityBadge(CompatibilityLabel.GOOD)
            CompatibilityBadge(CompatibilityLabel.LIMITED)
            CompatibilityBadge(CompatibilityLabel.NOT_RECOMMENDED)
            CompatibilityBadge(CompatibilityLabel.UNSUPPORTED)
            CompatibilityBadge(CompatibilityLabel.EXPERIMENTAL)
            OfflineStatusChip()
            ModelStatusChip(ActiveModelStatus.READY, "Llama-3.2-3B-Q4")
        }
    }
}
