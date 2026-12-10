package com.proxdash.ui

import com.proxdash.data.EffectsInputs

data class EffectsRuntime(
    val visible: Boolean = false,
    val inputs: EffectsInputs = EffectsInputs(24, false, 256, false, null),
    val systemAnimationsEnabled: Boolean = true,
)
