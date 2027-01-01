package tech.arnav.twofac.watch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import androidx.wear.compose.material.scrollAway
import androidx.wear.tooling.preview.devices.WearDevices
import kotlinx.coroutines.launch
import tech.arnav.twofac.watch.R
import tech.arnav.twofac.watch.datalayer.WatchCompanionInitResult
import tech.arnav.twofac.watch.datalayer.WatchCompanionRegistrar
import tech.arnav.twofac.watch.presentation.theme.TwofacTheme

@Composable
fun EmptyState(registrar: WatchCompanionRegistrar) {
    val scope = rememberCoroutineScope()
    var isInitializing by remember { mutableStateOf(false) }
    var initMessage by remember { mutableStateOf<String?>(null) }

    val syncRequestSent = stringResource(R.string.watch_sync_request_sent)
    val syncCompanionMissing = stringResource(R.string.watch_sync_companion_missing)
    val syncCompanionUnreachable = stringResource(R.string.watch_sync_companion_unreachable)

    EmptyStateContent(
        isInitializing = isInitializing,
        initMessage = initMessage,
        onSyncClick = {
            scope.launch {
                isInitializing = true
                initMessage = when (registrar.requestInitialization()) {
                    WatchCompanionInitResult.RequestSent -> syncRequestSent
                    WatchCompanionInitResult.CompanionAppMissing -> syncCompanionMissing
                    WatchCompanionInitResult.CompanionNotReachable -> syncCompanionUnreachable
                }
                isInitializing = false
            }
        },
    )
}

@Composable
internal fun EmptyStateContent(
    isInitializing: Boolean,
    initMessage: String?,
    onSyncClick: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val configuration = LocalConfiguration.current
    val isRound = configuration.isScreenRound
    val isCompact = configuration.screenHeightDp < 205
    val horizontalPadding = if (isRound) (configuration.screenWidthDp * 0.14f).dp else 12.dp
    val topPadding = if (isRound) {
        maxOf(if (isCompact) 30.dp else 36.dp, (configuration.screenHeightDp * 0.16f).dp)
    } else {
        24.dp
    }
    val bottomPadding = if (isRound) {
        (configuration.screenHeightDp * (if (isCompact) 0.18f else 0.22f)).dp
    } else {
        20.dp
    }

    val syncButtonLabel = stringResource(R.string.watch_sync_button)
    val syncRequestingLabel = stringResource(R.string.watch_sync_requesting)

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colors.background),
        timeText = {
            TimeText(modifier = Modifier.scrollAway(scrollState = scrollState))
        },
        vignette = {
            if (scrollState.maxValue > 0) {
                Vignette(vignettePosition = VignettePosition.TopAndBottom)
            }
        },
        positionIndicator = { PositionIndicator(scrollState = scrollState) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .rotaryScrollable(
                    behavior = RotaryScrollableDefaults.behavior(scrollableState = scrollState),
                    focusRequester = focusRequester,
                )
                .verticalScroll(scrollState)
                .padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = topPadding,
                    bottom = bottomPadding,
                )
                .testTag("watch_empty_list"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 8.dp, Alignment.CenterVertically),
        ) {
            Text(
                modifier = Modifier.fillMaxWidth(),
                style = if (isCompact) MaterialTheme.typography.caption2 else MaterialTheme.typography.body2,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colors.primary,
                text = stringResource(R.string.watch_empty_message),
            )
            Chip(
                onClick = onSyncClick,
                enabled = !isInitializing,
                colors = ChipDefaults.primaryChipColors(),
                modifier = Modifier
                    .wrapContentWidth()
                    .testTag("watch_sync_button"),
                label = {
                    Text(
                        text = if (isInitializing) syncRequestingLabel else syncButtonLabel,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
            if (initMessage != null) {
                Text(
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.caption1,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colors.primary,
                    text = initMessage,
                )
            }
        }
    }
}

@Preview(device = WearDevices.SMALL_ROUND, showSystemUi = true, fontScale = 1.0f)
@Composable
private fun EmptyStateSmallRoundPreview() {
    TwofacTheme {
        EmptyStateContent(
            isInitializing = false,
            initMessage = null,
            onSyncClick = {},
        )
    }
}

@Preview(device = WearDevices.SMALL_ROUND, showSystemUi = true, fontScale = 1.3f)
@Composable
private fun EmptyStateSmallRoundLargeFontPreview() {
    TwofacTheme {
        EmptyStateContent(
            isInitializing = false,
            initMessage = null,
            onSyncClick = {},
        )
    }
}

@Preview(device = WearDevices.LARGE_ROUND, showSystemUi = true, fontScale = 1.3f)
@Composable
private fun EmptyStateLargeRoundLargeFontWithMessagePreview() {
    TwofacTheme {
        EmptyStateContent(
            isInitializing = false,
            initMessage = "Phone not reachable.",
            onSyncClick = {},
        )
    }
}
