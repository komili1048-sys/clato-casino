package ru.scarlet.table

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

const val TABLE_PORT = 47361
const val DISCOVERY_PORT = 47362
internal const val JOIN_ROOM = "join-v8"
private const val DISCOVERY = "SCARLET-TABLE/8"
private const val MAX_FRAME = 2 * 1024 * 1024

@Serializable
data class RoomListing(val room: String, val host: String, val players: Int)
data class FoundRoom(val address: String, val listing: RoomListing)

private fun Socket.send(frame: ByteArray) {
    if (frame.size > MAX_FRAME) throw IOException("Сетевое сообщение слишком длинное")
    DataOutputStream(getOutputStream()).apply {
        writeInt(frame.size)
        write(frame)
        flush()
    }
}
private fun Socket.receive(): String {
    val input = DataInputStream(getInputStream())
    val count = input.readInt()
    if (count !in 1..MAX_FRAME) throw IOException("Неверный размер сетевого сообщения")
    return ByteArray(count).also(input::readFully).decodeToString()
}

class RoomServer(
    private val tournament: Tournament, port: Int = TABLE_PORT, discoveryPort: Int? = DISCOVERY_PORT
) : Closeable {
    private val tcp = ServerSocket().apply {
        reuseAddress = true
        try { bind(InetSocketAddress(port)) } catch (e: IOException) { close(); throw e }
    }
    private val udp = discoveryPort?.let { udpPort ->
        runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                try { bind(InetSocketAddress(udpPort)) } catch (e: IOException) { close(); throw e }
            }
        }.getOrNull()
    }
    private val workers = java.util.concurrent.ThreadPoolExecutor(8, 8, 0, TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue(32), Executors.defaultThreadFactory())
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val closingWithNotice = AtomicBoolean()
    private val closed = AtomicBoolean()
    val port: Int get() = tcp.localPort
    internal val boundDiscoveryPort: Int? get() = udp?.localPort

    init {
        thread(isDaemon = true, name = "scarlet-tcp") {
            while (!tcp.isClosed) {
                val client = try { tcp.accept() } catch (_: IOException) { break }
                clients.add(client)
                if (closed.get()) {
                    closeClient(client)
                    break
                }
                try {
                    workers.execute {
                        try {
                            client.soTimeout = 2500
                            val request = Json.decodeFromString<Request>(client.receive())
                            if (!closed.get()) {
                                if (closingWithNotice.get()) tournament.stop()
                                val reply = tournament.handle(request)
                                client.send(Json.encodeToString(Reply.serializer(), reply).encodeToByteArray())
                            }
                        } catch (_: IOException) {
                            // A disconnected or timed-out client can reconnect with the same token.
                        } catch (_: IllegalArgumentException) {
                            // Discard invalid frames without affecting other clients.
                        } finally {
                            closeClient(client)
                        }
                    }
                } catch (_: RejectedExecutionException) { closeClient(client) }
            }
        }
        udp?.let { socket ->
            thread(isDaemon = true, name = "scarlet-discovery") {
                while (!socket.isClosed) {
                    val packet = DatagramPacket(ByteArray(64), 64)
                    try {
                        socket.receive(packet)
                        if (packet.data.decodeToString(endIndex = packet.length) == DISCOVERY) {
                            tournament.listing()?.let { listing ->
                                val response = Json.encodeToString(RoomListing.serializer(), listing).encodeToByteArray()
                                socket.send(DatagramPacket(response, response.size, packet.address, packet.port))
                            }
                        }
                    } catch (_: IOException) { if (socket.isClosed) break }
                }
            }
        }
    }

    private fun closeClient(client: Socket) {
        clients.remove(client)
        runCatching { client.close() }
    }

    fun cancelWithNotice() {
        if (closed.get() || !closingWithNotice.compareAndSet(false, true)) return
        thread(isDaemon = true, name = "scarlet-room-close") {
            tournament.stop()
            Thread.sleep(4500)
            close()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            tcp.close()
        } finally {
            udp?.close()
            clients.forEach(::closeClient)
            workers.shutdownNow()
        }
    }
}

class RoomClient(private val ip: String, private val port: Int = TABLE_PORT) {
    fun call(request: Request): Reply = Socket().use {
        it.connect(InetSocketAddress(ip, port), 1200)
        it.soTimeout = 2200
        it.send(Json.encodeToString(Request.serializer(), request).encodeToByteArray())
        Json.decodeFromString<Reply>(it.receive())
    }
}

fun findRooms(timeout: Long = 1050, discoveryPort: Int = DISCOVERY_PORT,
              targets: List<InetAddress> = broadcastTargets()): List<FoundRoom> {
    val results = linkedMapOf<String, FoundRoom>()
    DatagramSocket().use { socket ->
        socket.broadcast = true
        val message = DISCOVERY.encodeToByteArray()
        val destinations = targets.distinct()
        fun announce() {
            destinations.forEach { addr ->
                runCatching { socket.send(DatagramPacket(message, message.size, addr, discoveryPort)) }
            }
        }

        val start = System.nanoTime() / 1_000_000
        val end = start + timeout
        val retryAt = start + timeout / 2
        var retried = false
        announce()
        while (true) {
            val now = System.nanoTime() / 1_000_000
            if (now >= end) break
            if (!retried && now >= retryAt) {
                announce()
                retried = true
            }
            val wakeAt = if (retried) end else retryAt
            socket.soTimeout = (wakeAt - now).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
            val packet = DatagramPacket(ByteArray(2048), 2048)
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) { continue }
            runCatching {
                val listing = Json.decodeFromString<RoomListing>(packet.data.decodeToString(endIndex = packet.length))
                results[listing.room] = FoundRoom(packet.address.hostAddress.orEmpty(), listing)
            }
        }
    }
    return results.values.toList()
}

private fun broadcastTargets(): List<InetAddress> =
    listOf(InetAddress.getByName("255.255.255.255")) + runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { network -> network.interfaceAddresses.mapNotNull { it.broadcast } }
    }.getOrDefault(emptyList())

fun localAddresses(): List<String> = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        .sortedBy { !it.name.startsWith("wlan") }
        .flatMap { network -> network.inetAddresses.toList().filterIsInstance<java.net.Inet4Address>() }
        .mapNotNull { it.hostAddress }
}.getOrDefault(emptyList())
