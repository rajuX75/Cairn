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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.cairn.core.ui.components.CairnEmptyState
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.LocalCairnBottomBarPadding
import com.cairn.core.ui.components.OfflineModeSheet
import com.cairn.core.ui.components.OfflineNoticeBanner
import com.cairn.core.ui.components.OfflineStatusChip
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.CompatibilityFilter
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.ModelSort
import com.cairn.domain.model.ParameterSizeFilter

private val QUICK_MODEL_FAMILIES = listOf(
    "Qwen",
    "Llama",
    "Gemma",
    "Phi",
    "Mistral",
    "DeepSeek",
    "SmolLM",
)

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

    val compatibleCount = remember(uiState.models) {
        uiState.models.count {
            it.bestCompatibility in setOf(
                CompatibilityLabel.EXCELLENT,
                CompatibilityLabel.GOOD,
                CompatibilityLabel.LIMITED,
            )
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("explore_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.explore_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = stringResource(R.string.explore_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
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
                    top = 8.dp,
                    bottom = 16.dp + LocalCairnBottomBarPadding.current,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Device fit hero strip
                uiState.deviceProfile?.let { profile ->
                    item(key = "device_fit_card") {
                        ExploreDeviceFitCard(
                            profile = profile,
                            onOpenDeviceAnalysis = onOpenDeviceAnalysis,
                        )
                    }
                }

                // Modern pill search bar
                item(key = "search_bar") {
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
                                tint = MaterialTheme.colorScheme.primary,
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
                        shape = RoundedCornerShape(20.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onEvent(ExploreEvent.SubmitSearch) }),
                    )
                }

                // Quick 1-tap family pills
                item(key = "quick_families") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(QUICK_MODEL_FAMILIES) { family ->
                            val selected = uiState.searchText.trim().equals(family, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { onEvent(ExploreEvent.QuickFamilySelected(family)) },
                                label = { Text(text = family) },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.testTag("explore_family_${family.lowercase()}"),
                            )
                        }
                    }
                }

                // Compatibility + Parameter size filters
                item(key = "filter_rows") {
                    ExploreFilterRows(
                        compatibleFirst = uiState.compatibleFirst,
                        selectedCompatibility = uiState.compatibilityFilter,
                        selectedParameterSize = uiState.parameterSize,
                        onEvent = onEvent,
                    )
                }

                if (uiState.isOffline || uiState.fromCache) {
                    item(key = "offline_banner") {
                        OfflineNoticeBanner(
                            message = stringResource(R.string.explore_offline_banner),
                            modifier = Modifier.testTag("explore_offline_banner"),
                            onInfoClick = { showOfflineSheet = true },
                        )
                    }
                }

                // Results count + sort indicator + reset action
                if (uiState.models.isNotEmpty() || uiState.hasActiveFilters) {
                    item(key = "results_header") {
                        ExploreResultsHeader(
                            totalCount = uiState.models.size,
                            compatibleCount = compatibleCount,
                            sort = uiState.sort,
                            hasActiveFilters = uiState.hasActiveFilters,
                            onReset = { onEvent(ExploreEvent.ResetFilters) },
                            onOpenSort = { sortMenuExpanded = true },
                        )
                    }
                } else {
                    item(key = "estimate_hint") {
                        Text(
                            text = stringResource(R.string.explore_estimate_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                when {
                    uiState.isLoading && uiState.models.isEmpty() -> {
                        item(key = "loading_skeleton") {
                            ExploreLoadingSkeleton()
                        }
                    }
                    uiState.error != null && uiState.models.isEmpty() -> {
                        item(key = "error_state") {
                            CairnErrorState(
                                error = uiState.error,
                                onRetry = { onEvent(ExploreEvent.Retry) },
                            )
                        }
                    }
                    uiState.models.isEmpty() -> {
                        item(key = "empty_state") {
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
                            item(key = "pagination_error") {
                                CairnErrorState(
                                    error = uiState.error,
                                    onRetry = { onEvent(ExploreEvent.LoadMore) },
                                )
                            }
                        }
                        if (uiState.nextCursorUrl != null) {
                            item(key = "load_more") {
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
    compatibleFirst: Boolean,
    selectedCompatibility: CompatibilityFilter,
    selectedParameterSize: ParameterSizeFilter,
    onEvent: (ExploreEvent) -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "compatible_first") {
                FilterChip(
                    selected = compatibleFirst,
                    onClick = { onEvent(ExploreEvent.ToggleCompatibleFirst) },
                    leadingIcon = if (compatibleFirst) {
                        {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        null
                    },
                    label = { Text(text = stringResource(R.string.explore_filter_compatible_first)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ext.offlineReadyContainer,
                        selectedLabelColor = ext.offlineReady,
                        selectedLeadingIconColor = ext.offlineReady,
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("explore_compatible_first"),
                )
            }
            items(CompatibilityFilter.entries) { filter ->
                FilterChip(
                    selected = selectedCompatibility == filter,
                    onClick = { onEvent(ExploreEvent.SelectCompatibility(filter)) },
                    label = { Text(text = stringResource(compatFilterLabelRes(filter))) },
                    shape = RoundedCornerShape(999.dp),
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
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("explore_params_${filter.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun ExploreResultsHeader(
    totalCount: Int,
    compatibleCount: Int,
    sort: ModelSort,
    hasActiveFilters: Boolean,
    onReset: () -> Unit,
    onOpenSort: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = if (compatibleCount > 0) {
                stringResource(R.string.explore_results_compatible_format, totalCount, compatibleCount)
            } else {
                stringResource(R.string.explore_results_count, totalCount)
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(
                onClick = onOpenSort,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.explore_sort_chip_prefix, stringResource(sortLabelRes(sort))),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (hasActiveFilters) {
                TextButton(
                    onClick = onReset,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("explore_reset_filters_inline"),
                ) {
                    Text(
                        text = stringResource(R.string.explore_clear_filters_short),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
