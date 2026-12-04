package com.kingzcheung.xime.runtime.adaptation

data class KeyEffectDefaults(val animation: Boolean, val glow: Boolean, val highlight: Boolean = true) {
    companion object {
        fun forTier(tier: PerformanceTier) = KeyEffectDefaults(
            animation = tier == PerformanceTier.HIGH,
            glow = tier == PerformanceTier.HIGH,
            highlight = tier != PerformanceTier.LOW,
        )
    }
}

/** First-run key effects follow the shared [PerformanceTiers]: instant highlight from medium, animated effects only on high. */
object DeviceKeyEffectDefaults {
    fun choose(device: DeviceCapabilities,
               thresholds: PerformanceTiers.CpuThresholds? = PerformanceTiers.cpuThresholds): KeyEffectDefaults {
        val tier = PerformanceTiers.classify(device, thresholds)
        return KeyEffectDefaults.forTier(tier)
    }
}
