package com.resic.music.service

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import com.resic.music.domain.model.EqualizerConfig
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioEffectsManager @Inject constructor() {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var activeSessionId: Int = 0
    private var lastConfig: EqualizerConfig = EqualizerConfig()

    fun onAudioSessionIdChanged(audioSessionId: Int) {
        attachToAudioSession(audioSessionId, lastConfig)
    }

    fun attachToAudioSession(audioSessionId: Int, config: EqualizerConfig) {
        lastConfig = config
        activeSessionId = audioSessionId
        release()
        if (audioSessionId == 0 || !config.enabled) return

        runCatching {
            equalizer = Equalizer(0, audioSessionId).apply {
                enabled = true
                val bands = numberOfBands.toInt()
                val range = bandLevelRange
                config.bandLevelsMb.take(bands).forEachIndexed { idx, level ->
                    val clamped = level.coerceIn(range[0], range[1])
                    setBandLevel(idx.toShort(), clamped)
                }
            }
        }

        runCatching {
            bassBoost = BassBoost(0, audioSessionId).apply {
                if (strengthSupported) {
                    enabled = true
                    setStrength(config.bassBoostStrength.coerceIn(0, 1000))
                }
            }
        }

        runCatching {
            virtualizer = Virtualizer(0, audioSessionId).apply {
                if (strengthSupported) {
                    enabled = true
                    setStrength(config.virtualizerStrength.coerceIn(0, 1000))
                }
            }
        }
    }

    fun applyConfig(config: EqualizerConfig) {
        lastConfig = config
        if (!config.enabled) {
            release()
            return
        }
        if (equalizer == null && activeSessionId != 0) {
            attachToAudioSession(activeSessionId, config)
            return
        }
        runCatching {
            equalizer?.let { eq ->
                eq.enabled = true
                val range = eq.bandLevelRange
                config.bandLevelsMb.take(eq.numberOfBands.toInt()).forEachIndexed { idx, level ->
                    eq.setBandLevel(idx.toShort(), level.coerceIn(range[0], range[1]))
                }
            }
            bassBoost?.let { bb ->
                if (bb.strengthSupported) {
                    bb.enabled = true
                    bb.setStrength(config.bassBoostStrength.coerceIn(0, 1000))
                }
            }
            virtualizer?.let { virt ->
                if (virt.strengthSupported) {
                    virt.enabled = true
                    virt.setStrength(config.virtualizerStrength.coerceIn(0, 1000))
                }
            }
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
    }
}
