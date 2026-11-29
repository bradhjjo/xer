package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow

/**
 * [collectAsState] on the main thread. In the app that is where composition runs anyway; under
 * Compose's UI tests effects run unconfined, so a flow set from a background thread would resume its
 * collector there and recompose off the test's thread, which fails now and then (measure during
 * layout, a popup without a looper).
 */
@Composable
internal fun <T> StateFlow<T>.collectOnMain(): State<T> = collectAsState(context = Dispatchers.Main.immediate)
