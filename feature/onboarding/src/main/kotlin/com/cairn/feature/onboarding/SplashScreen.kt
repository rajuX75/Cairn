package com.cairn.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cairn.core.ui.R as UiR
import com.cairn.core.ui.components.CairnLogoMark
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.domain.model.ThemeMode
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(onFinished: () -> Unit, modifier: Modifier = Modifier, isReady: Boolean = true) {
    val latestOnFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(isReady) {
        if (!isReady) return@LaunchedEffect
        delay(850L)
        latestOnFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .testTag("splash_screen"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CairnLogoMark(size = 84.dp, animated = true)
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(UiR.string.cairn_brand_name),
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(UiR.string.cairn_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SplashScreenDarkPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        SplashScreen(onFinished = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun SplashScreenLightPreview() {
    CairnTheme(themeMode = ThemeMode.LIGHT) {
        SplashScreen(onFinished = {})
    }
}
