package com.proxdash.data

enum class EffectsTier { FULL, REDUCED, MINIMAL }

data class EffectsInputs(
    val apiLevel: Int,
    val lowRam: Boolean,
    val memoryClassMb: Int,
    val batterySaver: Boolean,
    val frameTimeMs: Float?,
)

/** Battery saver is a ceiling even when a tier is selected manually. */
fun resolveEffects(choice: EffectsChoice, inputs: EffectsInputs): EffectsTier {
    if (inputs.batterySaver) return EffectsTier.MINIMAL
    if (choice != EffectsChoice.AUTO) return when (choice) {
        EffectsChoice.FULL -> EffectsTier.FULL
        EffectsChoice.REDUCED -> EffectsTier.REDUCED
        else -> EffectsTier.MINIMAL
    }
    return when {
        inputs.lowRam || inputs.memoryClassMb <= 128 || (inputs.frameTimeMs ?: 0f) >= 33f -> EffectsTier.MINIMAL
        inputs.apiLevel <= 26 || inputs.memoryClassMb <= 192 || (inputs.frameTimeMs ?: 0f) >= 23f -> EffectsTier.REDUCED
        else -> EffectsTier.FULL
    }
}

data class BackgroundBudget(val layers: Int, val framesPerSecond: Int)

fun backgroundBudget(mode: BackgroundChoice, tier: EffectsTier, animations: AnimationChoice,
    systemAnimationsEnabled: Boolean): BackgroundBudget {
    if (mode == BackgroundChoice.OFF) return BackgroundBudget(0, 0)
    if (mode == BackgroundChoice.STATIC || tier == EffectsTier.MINIMAL ||
        animations == AnimationChoice.OFF || !systemAnimationsEnabled) return BackgroundBudget(2, 0)
    val layers = if (mode == BackgroundChoice.FULL && tier == EffectsTier.FULL) 3 else 2
    val fps = when {
        tier == EffectsTier.REDUCED || animations == AnimationChoice.REDUCED -> 10
        mode == BackgroundChoice.SUBTLE -> 15
        else -> 30
    }
    return BackgroundBudget(layers, fps)
}
