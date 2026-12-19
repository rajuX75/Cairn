package com.cairn.feature.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnEmptyState
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.LocalCairnBottomBarPadding
import com.cairn.core.ui.components.CompatibilityBadge
import com.cairn.core.ui.components.OfflineModeSheet
import com.cairn.core.ui.components.OfflineNoticeBanner
import com.cairn.core.ui.components.OfflineStatusChip
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.CompatibilityFilter
import com.cairn.domain.model.ModelSort
import com.cairn.domain.model.ModelSummary
import com.cairn.domain.model.ParameterSizeFilter
import java.util.Locale

@Composable
fun ExploreRoute(
    onOpenDeviceAnalysis: () -> Unit,
    onOpenModelDetails: (String) -> Unit,
    viewModel: ExploreViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ExploreScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onOpenDeviceAnalysis = onOpenDeviceAnalysis,
        onOpenModelDetails = onOpenModelDetails,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(
    uiState: ExploreUiState,
    onEvent: (ExploreEvent) -> Unit,
    onOpenDeviceAnalysis: () -> Unit,
    onOpenModelDetails: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showOfflineSheet by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("explore_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.explore_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    if (uiState.isOffline) {
                        OfflineStatusChip(
                            isOffline = true,
                            onClick = { showOfflineSheet = true },
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { sortMenuExpanded = true },
                            modifier = Modifier.testTag("explore_sort_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Sort,
                                contentDescription = stringResource(R.string.explore_sort_cd),
                            )
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false },
                        ) {
                            ModelSort.entries.forEach { sort ->
                                DropdownMenuItem(
                                    text = { Text(text = stringResource(sortLabelRes(sort))) },
                                    onClick = {
                                        sortMenuExpanded = false
                                        onEvent(ExploreEvent.SelectSort(sort))
                                    },
                                    modifier = Modifier.testTag("explore_sort_${sort.name.lowercase()}"),
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onOpenDeviceAnalysis,
                        modifier = Modifier.testTag("explore_hardware_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = stringResource(R.string.explore_hardware_profile_cd),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .testTag("explore_model_list"),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = 12.dp + LocalCairnBottomBarPadding.current,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    OutlinedTextField(
                        value = uiState.searchText,
                        onValueChange = { onEvent(ExploreEvent.SearchChanged(it)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("explore_search_input"),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.explore_search_placeholder),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                            )
                        },
                        trailingIcon = {
                            if (uiState.searchText.isNotEmpty()) {
                                IconButton(
                                    onClick = { onEvent(ExploreEvent.ClearSearch) },
                                    modifier = Modifier.testTag("explore_search_clear"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = stringResource(R.string.explore_search_clear_cd),
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onEvent(ExploreEvent.SubmitSearch) }),
                    )
                }

                item {
                    ExploreFilterRows(
                        selectedCompatibility = uiState.compatibilityFilter,
                        selectedParameterSize = uiState.parameterSize,
                        onEvent = onEvent,
                    )
                }

                if (uiState.isOffline || uiState.fromCache) {
                    item {
                        OfflineNoticeBanner(
                            message = stringResource(R.string.explore_offline_banner),
                            modifier = Modifier.testTag("explore_offline_banner"),
                            onInfoClick = { showOfflineSheet = true },
                        )
                    }
                }

                item {
                    Text(
                        text = stringResource(R.string.explore_estimate_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                when {
                    uiState.isLoading && uiState.models.isEmpty() -> {
                        item {
                            CairnLoadingState(message = stringResource(R.string.explore_loading))
                        }
                    }
                    uiState.error != null && uiState.models.isEmpty() -> {
                        item {
                            CairnErrorState(
                                error = uiState.error,
                                onRetry = { onEvent(ExploreEvent.Retry) },
                            )
                        }
                    }
                    uiState.models.isEmpty() -> {
                        item {
                            CairnEmptyState(
                                title = stringResource(R.string.explore_empty_title),
                                description = stringResource(R.string.explore_empty_description),
                                icon = Icons.Outlined.Explore,
                                actionLabel = stringResource(R.string.explore_reset_filters_cta),
                                onAction = { onEvent(ExploreEvent.ResetFilters) },
                            )
                        }
                    }
                    else -> {
                        items(items = uiState.models, key = { it.repoId }) { model ->
                            ModelSummaryCard(
                                model = model,
                                onClick = { onOpenModelDetails(model.repoId) },
                            )
                        }
                        if (uiState.error != null) {
                            item {
                                CairnErrorState(
                                    error = uiState.error,
                                    onRetry = { onEvent(ExploreEvent.LoadMore) },
                                )
                            }
                        }
                        if (uiState.nextCursorUrl != null) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (uiState.isLoadingMore) {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                    } else {
                                        OutlinedButton(
                                            onClick = { onEvent(ExploreEvent.LoadMore) },
                                            enabled = !uiState.isOffline,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("explore_load_more"),
                                        ) {
                                            if (uiState.isOffline) {
                                                Icon(
                                                    imageVector = Icons.Outlined.CloudOff,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                            }
                                            Text(
                                                text = stringResource(
                                                    if (uiState.isOffline) {
                                                        R.string.explore_load_more_offline
                                                    } else {
                                                        R.string.explore_load_more
                                                    },
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOfflineSheet) {
        OfflineModeSheet(
            isOffline = uiState.isOffline,
            onDismiss = { showOfflineSheet = false },
        )
    }
}

@Composable
private fun ExploreFilterRows(
    selectedCompatibility: CompatibilityFilter,
    selectedParameterSize: ParameterSizeFilter,
    onEvent: (ExploreEvent) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CompatibilityFilter.entries) { filter ->
                FilterChip(
                    selected = selectedCompatibility == filter,
                    onClick = { onEvent(ExploreEvent.SelectCompatibility(filter)) },
                    label = { Text(text = stringResource(compatFilterLabelRes(filter))) },
                    modifier = Modifier.testTag("explore_compat_${filter.name.lowercase()}"),
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ParameterSizeFilter.entries) { filter ->
                FilterChip(
                    selected = selectedParameterSize == filter,
                    onClick = { onEvent(ExploreEvent.SelectParameterSize(filter)) },
                    label = { Text(text = stringResource(paramFilterLabelRes(filter))) },
                    modifier = Modifier.testTag("explore_params_${filter.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun ModelSummaryCard(model: ModelSummary, onClick: () -> Unit) {
    CairnCard(
        onClick = onClick,
        modifier = Modifier.testTag("model_card_${model.repoId.replace('/', '_')}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = model.author,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (model.gated) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = CairnThemeTokens.extendedColors.warningContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = CairnThemeTokens.extendedColors.warning,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = stringResource(R.string.explore_gated_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = CairnThemeTokens.extendedColors.warning,
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = model.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            model.bestCompatibility?.let { label ->
                CompatibilityBadge(label = label)
            }
            model.estimatedParamCount?.let { params ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = stringResource(R.string.explore_params_format, formatParamCount(params)),
                        style = CairnMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            model.license?.let { license ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = license,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.explore_downloads_format, formatCompactCount(model.downloads)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.FavoriteBorder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.explore_likes_format, formatCompactCount(model.likes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun sortLabelRes(sort: ModelSort): Int = when (sort) {
    ModelSort.DOWNLOADS -> R.string.explore_sort_downloads
    ModelSort.TRENDING -> R.string.explore_sort_trending
    ModelSort.LIKES -> R.string.explore_sort_likes
    ModelSort.RECENT -> R.string.explore_sort_recent
}

private fun compatFilterLabelRes(filter: CompatibilityFilter): Int = when (filter) {
    CompatibilityFilter.ALL -> R.string.explore_filter_compat_all
    CompatibilityFilter.COMPATIBLE_ONLY -> R.string.explore_filter_compat_compatible
    CompatibilityFilter.EXCELLENT_OR_GOOD -> R.string.explore_filter_compat_best
}

private fun paramFilterLabelRes(filter: ParameterSizeFilter): Int = when (filter) {
    ParameterSizeFilter.ANY -> R.string.explore_filter_params_any
    ParameterSizeFilter.UNDER_2B -> R.string.explore_filter_params_under_2b
    ParameterSizeFilter.FROM_2B_TO_4B -> R.string.explore_filter_params_2b_4b
    ParameterSizeFilter.FROM_4B_TO_8B -> R.string.explore_filter_params_4b_8b
    ParameterSizeFilter.OVER_8B -> R.string.explore_filter_params_over_8b
}

private fun formatCompactCount(value: Long): String = when {
    value >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}

private fun formatParamCount(params: Long): String = when {
    params >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", params / 1_000_000_000.0)
    params >= 1_000_000L -> String.format(Locale.US, "%.0fM", params / 1_000_000.0)
    else -> params.toString()
}
