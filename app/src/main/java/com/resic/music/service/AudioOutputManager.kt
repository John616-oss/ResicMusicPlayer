package com.resic.music.service

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AudioDeviceItem(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isExternal: Boolean
)

data class AudioOutputUiState(
    val volumeFraction: Float = 0.7f,
    val activeDeviceName: String = "This Device",
    val activeDeviceType: String = "Speaker",
    val devices: List<AudioDeviceItem> = emptyList()
)

@Singleton
class AudioOutputManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(readSnapshot())
    val state: StateFlow<AudioOutputUiState> = _state.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refresh()
    }

    private val volumeObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            refresh()
        }
    }

    init {
        runCatching {
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
            context.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                volumeObserver
            )
        }
    }

    fun refresh() {
        _state.value = readSnapshot()
    }

    fun setVolume(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (clamped * max).roundToInt().coerceIn(0, max)
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
        _state.value = _state.value.copy(volumeFraction = clamped)
    }

    fun openSystemAudioSwitcher() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_VOLUME)
        } else {
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }

    private fun readSnapshot(): AudioOutputUiState {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        val volFraction = current.toFloat() / max.toFloat()

        val rawOutputs = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())

        val mapped = rawOutputs.mapNotNull { info ->
            when {
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> {
                    val product = info.productName?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                    AudioDeviceItem(info.id, product ?: "Bluetooth Audio", "Bluetooth", isExternal = true)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER) -> {
                    val product = info.productName?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                    AudioDeviceItem(info.id, product ?: "LE Audio", "Bluetooth LE", isExternal = true)
                }
                info.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    info.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> {
                    AudioDeviceItem(info.id, "Wired Headphones", "3.5mm / Jack", isExternal = true)
                }
                info.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    info.type == AudioDeviceInfo.TYPE_USB_DEVICE -> {
                    val product = info.productName?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                    AudioDeviceItem(info.id, product ?: "USB Audio", "USB-C DAC", isExternal = true)
                }
                info.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
                    AudioDeviceItem(info.id, "This Device", "Device Speaker", isExternal = false)
                }
                else -> null
            }
        }.distinctBy { "${it.name}:${it.typeLabel}" }

        val preferred = mapped.firstOrNull { it.typeLabel.startsWith("Bluetooth") }
            ?: mapped.firstOrNull { it.isExternal }
            ?: mapped.firstOrNull()
            ?: AudioDeviceItem(0, "This Device", "Device Speaker", isExternal = false)

        val finalDevices = mapped.ifEmpty { listOf(preferred) }

        return AudioOutputUiState(
            volumeFraction = volFraction,
            activeDeviceName = preferred.name,
            activeDeviceType = preferred.typeLabel,
            devices = finalDevices
        )
    }
}
