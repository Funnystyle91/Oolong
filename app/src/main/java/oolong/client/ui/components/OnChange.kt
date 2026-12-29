package oolong.client.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Runs [action] when [value] is not what it was, also when it changed while another page was over
 * this one: the page then learns of it as it shows again.
 */
@Composable
fun OnChange(value: String, action: () -> Unit) {
    var known by rememberSaveable { mutableStateOf(value) }
    val currentAction by rememberUpdatedState(action)
    LaunchedEffect(value) {
        if (value == known) return@LaunchedEffect
        known = value
        currentAction()
    }
}

/** Runs [onLogin] once the user is signed in with another login than before, or with one at last. */
@Composable
fun OnLogin(onLogin: () -> Unit) {
    val login = LocalAccount.current?.let { "${it.uid} ${it.bduss.hashCode()}" }.orEmpty()
    OnChange(login) { if (login.isNotEmpty()) onLogin() }
}
