package com.music.etherealv2.data.sources

import android.security.NetworkSecurityPolicy
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun cleartextPermitted(url: String): Boolean {
    val host = url.trim().toHttpUrlOrNull()?.host ?: return true
    return runCatching { NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(host) }
        .getOrDefault(true)
}
