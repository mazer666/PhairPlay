package com.phairplay.miracast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import com.phairplay.util.Logger
import java.io.Closeable
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Parse a clear MS-MICE Source Ready message before calling back to its peer. */
internal fun sourcePort(input: DataInputStream): Int {
    var left = input.readUnsignedShort() - 4
    require(left in 5..4092 && input.readUnsignedByte() == 1 && input.readUnsignedByte() == 1)
    var port = 0
    var id = false
    while (left > 0) {
        require(left >= 3)
        val type = input.readUnsignedByte()
        val size = input.readUnsignedShort()
        require(size <= left - 3)
        when (type) {
            2 -> {
                require(size == 2 && port == 0)
                port = input.readUnsignedShort()
                require(port >= 1024)
            }
            else -> {
                if (type == 3) {
                    require(!id && size == 16)
                    id = true
                }
                input.readFully(ByteArray(size))
            }
        }
        left -= 3 + size
    }
    require(id && port != 0)
    return port
}

/**
 * Start alongside the legacy listener to accept clear infrastructure requests
 * and observe Wi-Fi Direct groups formed by Android. Close on receiver stop.
 * DNS-SD alone cannot set the system Wi-Fi Display information element.
 */
internal class WfdDiscovery(
    private val context: Context,
    private val manager: WifiP2pManager,
    private val channel: WifiP2pManager.Channel,
    private val connect: (InetAddress, Int, Socket?) -> Socket?
) : Closeable {
    @Volatile private var closed = false
    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    private var nsd: NsdManager? = null
    private var registered = false
    private var owner: InetAddress? = null

    private val listener = object : NsdManager.RegistrationListener {
        override fun onServiceRegistered(info: NsdServiceInfo) = Logger.i("WFD infrastructure advertised")
        override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) = Logger.w("WFD registration failed $code")
        override fun onServiceUnregistered(info: NsdServiceInfo) = Logger.i("WFD infrastructure withdrawn")
        override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Logger.w("WFD removal failed $code")
    }

    private val groups = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!closed && intent.action == WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION) {
                runCatching { inspectGroup() }
            }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun inspectGroup() {
        manager.requestConnectionInfo(channel) { info ->
            if (closed) return@requestConnectionInfo
            if (!info.groupFormed || info.isGroupOwner) {
                owner = null
                return@requestConnectionInfo
            }
            val address = info.groupOwnerAddress ?: return@requestConnectionInfo
            if (address == owner || !address.isSiteLocalAddress) return@requestConnectionInfo
            runCatching {
                manager.requestGroupInfo(channel) { group ->
                    if (closed || group == null || group.isGroupOwner || owner == address) return@requestGroupInfo
                    if (Build.VERSION.SDK_INT >= 31) {
                        val display = group.owner?.wfdInfo ?: return@requestGroupInfo
                        if (!display.isEnabled || display.deviceType !in listOf(0, 3)) return@requestGroupInfo
                        owner = address
                        connect(address, display.controlPort.takeIf { it in 1024..65535 } ?: 7236, null)
                    }
                }
            }
        }
    }

    fun start(scope: CoroutineScope) {
        runCatching {
            val filter = IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(groups, filter, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(groups, filter)
            registered = true
            inspectGroup()
        }.onFailure { Logger.w("WFD group monitoring unavailable") }
        scope.launch {
            try {
                ServerSocket(7250, 2).use { socket ->
                    server = socket
                    advertise()
                    while (!closed) {
                        socket.accept().use request@{ peer ->
                            client = peer
                            if (closed || !peer.inetAddress.isSiteLocalAddress) return@request
                            peer.soTimeout = 4000
                            runCatching {
                                val input = DataInputStream(peer.getInputStream().buffered())
                                val port = sourcePort(input)
                                if (closed) return@request
                                val rtsp = connect(peer.inetAddress, port, peer) ?: return@request
                                // Keep TCP 7250 alive for STOP_PROJECTION. Ending either
                                // control channel tears down the other and its UDP worker.
                                try {
                                    peer.soTimeout = 0
                                    val length = input.readUnsignedShort()
                                    require(length in 4..4096)
                                    require(input.readUnsignedByte() == 1 && input.readUnsignedByte() == 2)
                                    peer.soTimeout = 4000
                                    input.readFully(ByteArray(length - 4))
                                } catch (_: java.io.IOException) {
                                    // RTSP teardown also closes this socket.
                                } finally {
                                    rtsp.close()
                                }
                            }.onFailure { Logger.w("Unsupported WFD infrastructure request") }
                        }
                        client = null
                    }
                }
            } catch (e: Exception) {
                if (!closed) Logger.w("WFD infrastructure unavailable")
            } finally {
                withdraw()
            }
        }
    }

    @Synchronized private fun advertise() {
        if (closed) return
        val service = NsdServiceInfo().apply {
            serviceName = "PhairPlay"
            serviceType = "_display._tcp"
            port = 7250
            setAttribute("container_id", UUID.randomUUID().toString())
        }
        val system = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        system.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
        nsd = system
    }

    @Synchronized private fun withdraw() {
        runCatching { nsd?.unregisterService(listener) }
        nsd = null
    }

    override fun close() {
        closed = true
        if (registered) runCatching { context.unregisterReceiver(groups) }
        withdraw()
        runCatching { server?.close() }
        runCatching { client?.close() }
    }
}
