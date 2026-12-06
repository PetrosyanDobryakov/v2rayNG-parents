package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.vm.SimpleModeViewModel

@Composable
fun SimpleModeHost(
    mainViewModel: MainViewModel,
    simpleViewModel: SimpleModeViewModel = viewModel(),
    onRequestStart: (String) -> Unit,
    onStop: () -> Unit,
    onExitSimpleMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mainUi by mainViewModel.uiState.collectAsStateWithLifecycle()
    val simpleState by simpleViewModel.simpleState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        simpleViewModel.refreshSnapshot()
    }
    LaunchedEffect(mainUi.isRunning) {
        simpleViewModel.setQuality(mainUi.isRunning)
    }

    SimpleModeScreen(
        state = simpleState,
        isRunning = mainUi.isRunning,
        statusText = mainViewModel.formatStatus(mainUi.status),
        onConnect = {
            if (simpleState.isBusy) {
                simpleViewModel.cancelWork()
            } else {
                simpleViewModel.smartConnect(
                    context = context,
                    requestStart = onRequestStart,
                    isRunning = { mainViewModel.uiState.value.isRunning }
                )
            }
        },
        onDisconnect = onStop,
        onRegionChange = { simpleViewModel.setRegion(it) },
        onExitSimpleMode = {
            simpleViewModel.cancelWork()
            onExitSimpleMode()
        },
        modifier = modifier
    )
}
