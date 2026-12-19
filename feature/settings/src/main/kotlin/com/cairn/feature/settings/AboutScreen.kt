package com.cairn.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(appVersion: String, onNavigateBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("about_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.about_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("about_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.about_back_cd),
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
                    .widthIn(max = 640.dp)
                    .testTag("about_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "about_header") {
                    CairnCard(modifier = Modifier.testTag("about_header_card")) {
                        Text(
                            text = "Cairn",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.about_tagline),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.about_version_format, appVersion),
                            style = CairnMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("about_version_text"),
                        )
                    }
                }

                item(key = "about_privacy") {
                    val ext = CairnThemeTokens.extendedColors
                    CairnCard(modifier = Modifier.testTag("about_privacy_card")) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = ext.offlineReady,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.about_privacy_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        PrivacyBullet(text = stringResource(R.string.about_privacy_bullet_1))
                        Spacer(modifier = Modifier.height(6.dp))
                        PrivacyBullet(text = stringResource(R.string.about_privacy_bullet_2))
                        Spacer(modifier = Modifier.height(6.dp))
                        PrivacyBullet(text = stringResource(R.string.about_privacy_bullet_3))
                    }
                }

                item(key = "about_licenses") {
                    CairnCard(modifier = Modifier.testTag("about_licenses_card")) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.about_licenses_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        AttributionItem(
                            title = stringResource(R.string.about_license_llamacpp_title),
                            detail = stringResource(R.string.about_license_llamacpp_detail),
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        AttributionItem(
                            title = stringResource(R.string.about_license_android_title),
                            detail = stringResource(R.string.about_license_android_detail),
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        AttributionItem(
                            title = stringResource(R.string.about_license_fonts_title),
                            detail = stringResource(R.string.about_license_fonts_detail),
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        AttributionItem(
                            title = stringResource(R.string.about_license_models_title),
                            detail = stringResource(R.string.about_license_models_detail),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyBullet(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodyMedium,
            color = CairnThemeTokens.extendedColors.offlineReady,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AttributionItem(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(name = "About Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "About Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "About Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun AboutScreenPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        AboutScreen(
            appVersion = "0.6.0-phase6 (6)",
            onNavigateBack = {},
        )
    }
}
