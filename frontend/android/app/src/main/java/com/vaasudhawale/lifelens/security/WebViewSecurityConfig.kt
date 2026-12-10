package com.vaasudhawale.lifelens.security

import android.webkit.WebSettings
import android.webkit.WebView

object WebViewSecurityConfig {
    fun apply(webView: WebView) {
        val settings: WebSettings = webView.settings
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        settings.allowUniversalAccessFromFileURLs = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.setGeolocationEnabled(false)
    }
}
