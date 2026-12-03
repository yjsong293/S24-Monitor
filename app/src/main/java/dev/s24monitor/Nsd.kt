package dev.s24monitor

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager

/** 무선 디버깅 서비스를 같은 Wi-Fi에서 찾아 IP/포트를 자동 입력 */
class Nsd(ctx: Context) {
    private val app = ctx.applicationContext
    private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var lock: WifiManager.MulticastLock? = null
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()

    fun start(onPair: (String, Int) -> Unit, onConnect: (String, Int) -> Unit) {
        stop()
        try {
            lock = wifi.createMulticastLock("s24mon").apply { setReferenceCounted(false); acquire() }
        } catch (_: Throwable) {}
        discover("_adb-tls-pairing._tcp", onPair)
        discover("_adb-tls-connect._tcp", onConnect)
    }

    private fun discover(type: String, cb: (String, Int) -> Unit) {
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                try {
                    nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            val h = serviceInfo.host?.hostAddress
                            if (h != null && !h.contains(':')) cb(h, serviceInfo.port)
                        }
                    })
                } catch (_: Throwable) {}
            }
        }
        try {
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l)
            listeners.add(l)
        } catch (_: Throwable) {}
    }

    fun stop() {
        listeners.forEach { try { nsd.stopServiceDiscovery(it) } catch (_: Throwable) {} }
        listeners.clear()
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }
}
