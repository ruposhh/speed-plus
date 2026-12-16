package com.speedplus.app.core.network

import android.content.Context

/** Test server addresses. A blank custom server means Cloudflare's public ones. */
object Endpoints {
    @Volatile var custom: String = ""
        private set

    val down: String get() = if (custom.isEmpty()) "https://speed.cloudflare.com/__down" else "$custom/__down"
    val up: String get() = if (custom.isEmpty()) "https://speed.cloudflare.com/__up" else "$custom/__up"
    val ping: String get() = if (custom.isEmpty()) "https://cp.cloudflare.com/generate_204" else "$custom/generate_204"

    fun load(context: Context) {
        custom = prefs(context).getString("server", "").orEmpty()
    }

    fun save(context: Context, url: String) {
        custom = url
        prefs(context).edit().putString("server", url).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("speedplus_server", Context.MODE_PRIVATE)
}
