package com.vaasudhawale.lifelens

import android.graphics.Color
import android.os.Bundle
import android.webkit.WebView
import com.getcapacitor.BridgeActivity
import com.vaasudhawale.lifelens.bridge.LifeLensNativePlugin
import com.vaasudhawale.lifelens.security.WebViewSecurityConfig

class MainActivity : BridgeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(LifeLensNativePlugin::class.java)
        super.onCreate(savedInstanceState)

        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        window.statusBarColor = Color.parseColor("#050505")
        window.navigationBarColor = Color.parseColor("#050505")

        bridge?.webView?.let { webView ->
            WebViewSecurityConfig.apply(webView)
        }
    }
}
