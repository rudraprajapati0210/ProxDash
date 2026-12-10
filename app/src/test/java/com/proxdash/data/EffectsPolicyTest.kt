package com.proxdash.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EffectsPolicyTest {
    private val capable = EffectsInputs(37, false, 512, false, 16f)

    @Test fun automaticTierRespondsToCapacityAndFrames() {
        assertEquals(EffectsTier.FULL, resolveEffects(EffectsChoice.AUTO, capable))
        assertEquals(EffectsTier.REDUCED, resolveEffects(EffectsChoice.AUTO, capable.copy(apiLevel = 24)))
        assertEquals(EffectsTier.REDUCED, resolveEffects(EffectsChoice.AUTO, capable.copy(frameTimeMs = 24f)))
        assertEquals(EffectsTier.MINIMAL, resolveEffects(EffectsChoice.AUTO, capable.copy(lowRam = true)))
        assertEquals(EffectsTier.MINIMAL, resolveEffects(EffectsChoice.AUTO, capable.copy(frameTimeMs = 35f)))
    }

    @Test fun batterySaverOverridesManualTierAndAnimationStops() {
        assertEquals(EffectsTier.MINIMAL,
            resolveEffects(EffectsChoice.FULL, capable.copy(batterySaver = true)))
        assertEquals(BackgroundBudget(2, 0), backgroundBudget(
            BackgroundChoice.FULL, EffectsTier.FULL, AnimationChoice.OFF, true))
        assertEquals(BackgroundBudget(2, 0), backgroundBudget(
            BackgroundChoice.FULL, EffectsTier.FULL, AnimationChoice.FULL, false))
        assertEquals(BackgroundBudget(0, 0), backgroundBudget(
            BackgroundChoice.OFF, EffectsTier.FULL, AnimationChoice.FULL, true))
        assertEquals(BackgroundBudget(3, 30), backgroundBudget(
            BackgroundChoice.FULL, EffectsTier.FULL, AnimationChoice.FULL, true))
    }
}
