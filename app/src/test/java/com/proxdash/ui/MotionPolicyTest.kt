package com.proxdash.ui

import com.proxdash.data.AnimationChoice
import com.proxdash.data.EffectsTier
import org.junit.Assert.assertEquals
import org.junit.Test

class MotionPolicyTest {
    @Test fun systemAndMinimalTierCanDisableMotion() {
        assertEquals(480, motionPolicy(AnimationChoice.FULL, EffectsTier.FULL, true).durationMs)
        assertEquals(180, motionPolicy(AnimationChoice.FULL, EffectsTier.REDUCED, true).durationMs)
        assertEquals(0, motionPolicy(AnimationChoice.FULL, EffectsTier.MINIMAL, true).durationMs)
        assertEquals(0, motionPolicy(AnimationChoice.FULL, EffectsTier.FULL, false).durationMs)
    }
}
