package com.music.etherealv2.playback.audio.bitperfect.usb

internal object UsbVolumeIdentity {
    fun stableKey(serialNumber: String?): String? =
        serialNumber?.trim()?.takeIf { it.isNotEmpty() }?.let { "serial:$it" }
}
