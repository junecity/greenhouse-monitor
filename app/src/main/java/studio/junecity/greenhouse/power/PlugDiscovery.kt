package studio.junecity.greenhouse.power

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal fun nearbyPlugs(context:Context) = callbackFlow<Pair<String,String>> {
    val manager=context.getSystemService(NsdManager::class.java)
    val resolver=Mutex()
    val scan=object:NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type:String) {}
        override fun onDiscoveryStopped(type:String) {}
        override fun onStartDiscoveryFailed(type:String,error:Int) { close() }
        override fun onStopDiscoveryFailed(type:String,error:Int) {}
        override fun onServiceLost(info:NsdServiceInfo) {}
        override fun onServiceFound(info:NsdServiceInfo) {
            if(!info.serviceName.startsWith("ShellyPlugUSG4",true)) return
            launch {
                resolver.withLock {
                    val address=suspendCoroutine<String?> { cont ->
                        try {
                            manager.resolveService(info,object:NsdManager.ResolveListener {
                                override fun onResolveFailed(service:NsdServiceInfo,code:Int) { cont.resume(null) }
                                override fun onServiceResolved(service:NsdServiceInfo) { cont.resume(service.host?.hostAddress?.let { if(service.port == 80) it else "$it:${service.port}" }) }
                            })
                        } catch(_:RuntimeException) {cont.resume(null)}
                    }
                    address?.let(::localPlugAddress)?.let { trySend(info.serviceName to it) }
                }
            }
        }
    }
    try {manager.discoverServices("_shelly._tcp.",NsdManager.PROTOCOL_DNS_SD,scan)}
    catch(_:RuntimeException) {close()}
    awaitClose {runCatching {manager.stopServiceDiscovery(scan)}}
}
