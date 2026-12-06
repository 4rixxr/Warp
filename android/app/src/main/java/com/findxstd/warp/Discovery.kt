package com.findxstd.warp

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateMapOf
import com.findxstd.warp.core.WARP_PORT
import com.findxstd.warp.core.isLocalAddress
import com.findxstd.warp.core.randomBytes
import java.net.Inet4Address

data class Device(val name: String, val os: String, val address: String)

/** mDNS lewat NsdManager. Semua keadaan diubah di main thread. */
@Suppress("DEPRECATION")
class Discovery(context: Context) {
    private val type = "_warp._tcp."
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val main = Handler(Looper.getMainLooper())
    val devices = mutableStateMapOf<String, Device>()
    private var browser: NsdManager.DiscoveryListener? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var ownName: String? = null
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    fun start() {
        if (browser != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { main.post { browser = null } }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { main.post { queue.add(info); next() } }
            override fun onServiceLost(info: NsdServiceInfo) { main.post { devices.remove(info.serviceName) } }
        }
        browser = listener
        runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { browser = null }
    }

    /** Android lama hanya sanggup me-resolve satu layanan sekaligus. */
    private fun next() {
        if (resolving) return
        val info = queue.removeFirstOrNull() ?: return
        resolving = true
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, errorCode: Int) { main.post { resolving = false; next() } }
            override fun onServiceResolved(s: NsdServiceInfo) {
                main.post {
                    val hosts = if (Build.VERSION.SDK_INT >= 34) s.hostAddresses else listOfNotNull(s.host)
                    val address = hosts.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }.filter(::isLocalAddress)
                    if (address.isNotEmpty() && s.serviceName != ownName) {
                        val os = s.attributes["os"]?.decodeToString()?.take(16) ?: ""
                        devices[s.serviceName] = Device(s.serviceName.take(48), os, address.joinToString(",") { "$it:${s.port}" })
                    }
                    resolving = false; next()
                }
            }
        }
        runCatching { nsd.resolveService(info, listener) }.onFailure { resolving = false }
    }

    fun advertise() {
        withdraw()
        val tag = randomBytes(2).joinToString("") { "%02x".format(it) }
        val info = NsdServiceInfo().apply {
            serviceName = "${Build.MODEL.take(40)} $tag"
            serviceType = type
            port = WARP_PORT
            setAttribute("os", "android")
        }
        ownName = info.serviceName
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(s: NsdServiceInfo) { main.post { ownName = s.serviceName; devices.remove(s.serviceName) } }
            override fun onRegistrationFailed(s: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(s: NsdServiceInfo) {}
            override fun onUnregistrationFailed(s: NsdServiceInfo, errorCode: Int) {}
        }
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener); registration = listener }
    }

    fun withdraw() { registration?.let { runCatching { nsd.unregisterService(it) } }; registration = null }
    fun stop() { withdraw(); browser?.let { runCatching { nsd.stopServiceDiscovery(it) } }; browser = null }
}
