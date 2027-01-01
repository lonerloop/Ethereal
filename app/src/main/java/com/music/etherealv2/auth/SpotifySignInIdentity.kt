package com.music.etherealv2.auth

import android.os.Build
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

private val CHROME_VERSION = Regex("""Chrome/(\d+)((?:\.\d+)*)""")

internal fun chromeVersionOf(userAgent: String?): Pair<String, String>? {
    val match = CHROME_VERSION.find(userAgent ?: return null) ?: return null
    val major = match.groupValues[1]
    val full = major + match.groupValues[2].ifEmpty { ".0.0.0" }
    return major to full
}

internal val SPOTIFY_SIGN_IN_ORIGINS = setOf(
    "https://accounts.spotify.com",
    "https://challenge.spotify.com",
)

internal const val PLAIN_REQUESTED_WITH_SCRIPT = """
(function () {
  if (window.__etherealXrw) return;
  window.__etherealXrw = true;
  var H = 'X-Requested-With', V = 'XMLHttpRequest';
  function sameOrigin(u) {
    try { return new URL(u, location.href).origin === location.origin; } catch (e) { return false; }
  }
  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function (input, init) {
      try {
        var isRequest = typeof Request !== 'undefined' && input instanceof Request;
        var url = isRequest ? input.url : String(input);
        if (sameOrigin(url)) {
          var headers = new Headers((init && init.headers) || (isRequest ? input.headers : undefined));
          if (!headers.has(H)) {
            headers.set(H, V);
            init = Object.assign({}, init || {}, { headers: headers });
          }
        }
      } catch (e) {}
      return origFetch.call(this, input, init);
    };
  }
  var proto = XMLHttpRequest.prototype;
  var open = proto.open, setHeader = proto.setRequestHeader, send = proto.send;
  proto.open = function (method, url) {
    this.__ethSame = sameOrigin(url);
    this.__ethHasXrw = false;
    return open.apply(this, arguments);
  };
  proto.setRequestHeader = function (name, value) {
    if (String(name).toLowerCase() === 'x-requested-with') this.__ethHasXrw = true;
    return setHeader.apply(this, arguments);
  };
  proto.send = function () {
    try {
      if (this.__ethSame && !this.__ethHasXrw) setHeader.call(this, H, V);
    } catch (e) {}
    return send.apply(this, arguments);
  };
})();
"""

internal fun applySpotifySignInIdentity(webView: WebView, settings: WebSettings) {
    val version = chromeVersionOf(settings.userAgentString)

    if (version != null && WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
        val (major, full) = version
        fun brand(name: String, maj: String, fullVersion: String) =
            UserAgentMetadata.BrandVersion.Builder()
                .setBrand(name)
                .setMajorVersion(maj)
                .setFullVersion(fullVersion)
                .build()
        val brands = listOf(
            brand("Google Chrome", major, full),
            brand("Chromium", major, full),
            brand("Not_A Brand", "24", "24.0.0.0"),
        )
        runCatching {
            WebSettingsCompat.setUserAgentMetadata(
                settings,
                UserAgentMetadata.Builder()
                    .setBrandVersionList(brands)
                    .setFullVersion(full)
                    .setPlatform("Android")
                    .setPlatformVersion(Build.VERSION.RELEASE ?: "")
                    .setModel(Build.MODEL ?: "")
                    .setMobile(true)
                    .build(),
            )
        }
    }

    if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
        runCatching { WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet()) }
    }

    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        runCatching {
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                PLAIN_REQUESTED_WITH_SCRIPT,
                SPOTIFY_SIGN_IN_ORIGINS,
            )
        }
    }
}
