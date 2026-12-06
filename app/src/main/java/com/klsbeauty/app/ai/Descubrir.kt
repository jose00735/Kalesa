package com.klsbeauty.app.ai

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class EstacionEncontrada(val nombre: String, val url: String)

/** Busca estaciones Kalesa en el Wi-Fi (anunciadas por mDNS como _kalesa-ia._tcp). */
fun buscarEstaciones(ctx: Context): Flow<List<EstacionEncontrada>> = callbackFlow {
    val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    val vistas = linkedMapOf<String, EstacionEncontrada>()
    fun resolver(s: NsdServiceInfo) {
        @Suppress("DEPRECATION")
        nsd.resolveService(s, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) {}
            override fun onServiceResolved(info: NsdServiceInfo) {
                val ip = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses.firstOrNull { it is java.net.Inet4Address } ?: info.hostAddresses.firstOrNull()
                         else @Suppress("DEPRECATION") info.host
                val h = ip?.hostAddress ?: return
                vistas[info.serviceName] = EstacionEncontrada(info.serviceName, "http://$h:${info.port}")
                trySend(vistas.values.toList())
            }
        })
    }
    val l = object : NsdManager.DiscoveryListener {
        override fun onStartDiscoveryFailed(t: String, c: Int) { close() }
        override fun onStopDiscoveryFailed(t: String, c: Int) {}
        override fun onDiscoveryStarted(t: String) {}
        override fun onDiscoveryStopped(t: String) {}
        override fun onServiceFound(s: NsdServiceInfo) { resolver(s) }
        override fun onServiceLost(s: NsdServiceInfo) { vistas.remove(s.serviceName); trySend(vistas.values.toList()) }
    }
    nsd.discoverServices("_kalesa-ia._tcp", NsdManager.PROTOCOL_DNS_SD, l)
    awaitClose { runCatching { nsd.stopServiceDiscovery(l) } }
}
