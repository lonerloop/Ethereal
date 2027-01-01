package com.music.etherealv2.data.listentogether

import java.util.UUID

internal class PartySecretStore(
    private val readSecure: () -> String?,
    private val writeSecureVerified: (String) -> Boolean,
    private val readLegacy: () -> String?,
    private val removeLegacy: () -> Unit,
    private val generate: () -> String = { UUID.randomUUID().toString() },
) {
    fun secretOrNull(): String? {
        readSecure()?.takeIf { it.isNotBlank() }?.let { return it }
        val candidate = readLegacy()?.takeIf { it.isNotBlank() } ?: generate()
        if (!writeSecureVerified(candidate)) return null
        removeLegacy()
        return candidate
    }
}
