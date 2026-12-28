package oolong.client.ui.components

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.shareIn

/** How long a network that just came up is given to settle before it is asked anything. */
private const val SettleMillis = 500L

/**
 * While [enabled], calls [onRetry] once the device is on another network than the one it failed
 * on, or on one at all after having none: what failed for want of a connection then loads by
 * itself. Only while the app is in front, and once for each failure, so a server out of reach is
 * not asked over and over.
 */
@Composable
fun RetryOnReconnect(enabled: Boolean, onRetry: () -> Unit) {
    if (!enabled || LocalInspectionMode.current) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnRetry by rememberUpdatedState(onRetry)
    val connectivity = remember(context) { context.applicationContext.getSystemService<ConnectivityManager>() } ?: return
    val failedOn = remember { connectivity.activeNetwork }
    LaunchedEffect(lifecycle) {
        var retried = false
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (retried) return@repeatOnLifecycle
            var lost = failedOn == null
            defaultNetworks(connectivity).first { network ->
                if (network == null) lost = true
                network != null && (lost || network != failedOn)
            }
            delay(SettleMillis)
            retried = true
            currentOnRetry()
        }
    }
}

private var networks: Flow<Network?>? = null

/** [followDefaultNetwork], followed once for all who wait, as every picture on screen may. */
private fun defaultNetworks(connectivity: ConnectivityManager): Flow<Network?> = networks ?: connectivity.followDefaultNetwork()
    .shareIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)
    .also { networks = it }

/** The network the device goes by, followed as it changes; null once it is lost. */
private fun ConnectivityManager.followDefaultNetwork(): Flow<Network?> = callbackFlow {
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            trySend(network)
        }

        override fun onLost(network: Network) {
            trySend(null)
        }
    }
    // Refused once an app holds too many of them; the button to retry is still there then
    val registered = runCatching { registerDefaultNetworkCallback(callback) }.isSuccess
    awaitClose { if (registered) unregisterNetworkCallback(callback) }
}
