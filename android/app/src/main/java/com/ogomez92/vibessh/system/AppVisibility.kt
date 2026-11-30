package com.ogomez92.vibessh.system

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner

/** Whether any app screen is currently visible to the user. */
class AppVisibility {
    private val lifecycle = ProcessLifecycleOwner.get().lifecycle

    val isForeground: Boolean get() = lifecycle.currentStateFlow.value.isAtLeast(Lifecycle.State.STARTED)
}
