package com.nexus.app.features.privacy

import android.content.Context
import java.net.InetSocketAddress
import java.net.Socket

object OrbotHelper {
    private const val ORBOT_PACKAGE = "org.torproject.android"
    private const val SOCKS_PORT = 9050

    fun isOrbotInstalled(ctx: Context): Boolean {
        return try {
            ctx.packageManager.getPackageInfo(ORBOT_PACKAGE, 0)
            true
        } catch (_: Exception) { false }
    }

    fun isOrbotRunning(): Boolean {
        return try {
            Socket().use { it.connect(InetSocketAddress("127.0.0.1", SOCKS_PORT), 300) }
            true
        } catch (_: Exception) { false }
    }

    // OkHttp proxy helper removed — routing is now handled by
    // ProxyController.setProxyOverride() in SecureWebViewActivity.
}
