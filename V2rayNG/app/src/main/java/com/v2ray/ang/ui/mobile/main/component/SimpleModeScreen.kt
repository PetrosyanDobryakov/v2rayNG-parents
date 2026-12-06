package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.SimpleModeSelector
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.colorFabActive
import com.v2ray.ang.ui.mobile.compose.colorFabInactiveDark
import com.v2ray.ang.ui.mobile.compose.colorFabInactiveLight
import com.v2ray.ang.vm.SimpleModeUiState

private const val SIMPLE_MAX_WIDTH = 480

@Composable
fun regionLabel(region: String): String {
    return when (region) {
        AppConfig.SIMPLE_REGION_AUTO -> stringResource(R.string.simple_region_auto)
        AppConfig.SIMPLE_REGION_OTHER -> stringResource(R.string.simple_region_other)
        SimpleModeSelector.REGION_RU -> stringResource(R.string.simple_region_ru)
        else -> region
    }
}

@Composable
fun qualityLabel(quality: SimpleModeSelector.Quality): String {
    return when (quality) {
        SimpleModeSelector.Quality.EXCELLENT -> stringResource(R.string.simple_quality_excellent)
        SimpleModeSelector.Quality.GOOD -> stringResource(R.string.simple_quality_good)
        SimpleModeSelector.Quality.MEDIUM -> stringResource(R.string.simple_quality_medium)
        SimpleModeSelector.Quality.POOR -> stringResource(R.string.simple_quality_poor)
        SimpleModeSelector.Quality.NONE -> stringResource(R.string.simple_quality_none)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimpleModeScreen(
    state: SimpleModeUiState,
    isRunning: Boolean,
    statusText: String,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRegionChange: (String) -> Unit,
    onExitSimpleMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkTheme = LocalDarkTheme.current
    val scroll = rememberScrollState()
    var regionExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 20.dp, end = 20.dp, top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Status dot + state
        val dotColor = when {
            state.isBusy -> MaterialTheme.colorScheme.tertiary
            isRunning -> Color(0xFF2E9E5B)
            else -> MaterialTheme.colorScheme.outline
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.titleMedium
            )
        }
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.simple_quality_prefix, qualityLabel(state.quality)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.size(20.dp))

        // Big connect button in the v2rayNG FAB language.
        // Tapping while busy cancels the running auto-connect.
        FloatingActionButton(
            onClick = {
                if (isRunning) onDisconnect() else onConnect()
            },
            modifier = Modifier.size(96.dp),
            shape = CircleShape,
            containerColor = if (isRunning) colorFabActive
            else if (isDarkTheme) colorFabInactiveDark
            else colorFabInactiveLight
        ) {
            if (state.isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(32.dp),
                    color = Color.White,
                    strokeWidth = 3.dp
                )
            } else {
                Icon(
                    painter = if (isRunning) painterResource(R.drawable.ic_stop_24dp)
                    else painterResource(R.drawable.ic_play_24dp),
                    contentDescription = stringResource(
                        if (isRunning) R.string.acc_stop else R.string.acc_start
                    ),
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            text = stringResource(
                if (state.isBusy) R.string.simple_stage_working
                else if (isRunning) R.string.simple_tap_to_disconnect
                else R.string.simple_tap_to_connect
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.size(12.dp))

        // Scrollable middle: server card, region, live log.
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = SIMPLE_MAX_WIDTH.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(16.dp)
            ) {
                Text(
                    text = stringResource(R.string.simple_server_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    text = state.selectedRemark.ifEmpty { stringResource(R.string.simple_no_server) },
                    style = MaterialTheme.typography.bodyLarge
                )
                if (state.selectedDelayMillis > 0) {
                    Text(
                        text = stringResource(
                            R.string.simple_delay_value,
                            state.selectedDelayMillis
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.size(12.dp))
                ExposedDropdownMenuBox(
                    expanded = regionExpanded,
                    onExpandedChange = { if (!state.isBusy) regionExpanded = !regionExpanded }
                ) {
                    OutlinedTextField(
                        value = regionLabel(state.region),
                        onValueChange = {},
                        readOnly = true,
                        enabled = !state.isBusy,
                        label = { Text(stringResource(R.string.simple_region_title)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(regionExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(type = ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = regionExpanded,
                        onDismissRequest = { regionExpanded = false }
                    ) {
                        state.availableRegions.forEach { region ->
                            DropdownMenuItem(
                                text = { Text(regionLabel(region)) },
                                onClick = {
                                    regionExpanded = false
                                    if (region != state.region) onRegionChange(region)
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.size(12.dp))

            // Live log: last steps, no credentials
            if (state.logLines.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .widthIn(max = SIMPLE_MAX_WIDTH.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(12.dp)
                ) {
                    state.logLines.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.size(4.dp))
            }

            state.errorResId?.let { resId ->
                Text(
                    text = stringResource(resId),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.size(4.dp))
            }

            state.stageResId?.let { resId ->
                Text(
                    text = stringResource(resId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
            }
        }

        // Pinned at the bottom, clear of the system buttons.
        TextButton(onClick = onExitSimpleMode) {
            Text(stringResource(R.string.simple_exit_to_full))
        }
        NavigationBarsSpacer()
    }
}

/** Full-width variant used by the host when a plain Button is preferred. */
@Composable
fun SimpleModeConnectButton(
    isRunning: Boolean,
    isBusy: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = { if (isRunning) onDisconnect() else onConnect() },
        enabled = !isBusy,
        modifier = modifier
            .widthIn(max = SIMPLE_MAX_WIDTH.dp)
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isRunning) colorFabActive else MaterialTheme.colorScheme.primary
        )
    ) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
            Spacer(Modifier.size(8.dp))
        }
        Text(
            stringResource(if (isRunning) R.string.simple_disconnect else R.string.simple_connect),
            style = MaterialTheme.typography.titleMedium
        )
    }
}
