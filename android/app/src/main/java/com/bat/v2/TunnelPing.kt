package com.bat.v2

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors

/**
 * A real round trip through the running tunnel.
 *
 * The number in the list is a TCP handshake with whatever answers the server's hostname on 443, which is
 * often something much closer than the machine the subscription names: a host that resolves to Montreal
 * or Amsterdam cannot answer in 60 ms from Egypt. So that number is labelled for what it is, and this
 * object measures the other thing: an HTTP request through the core's own SOCKS port, which goes all the
 * way to the far end and back. Ten attempts, median, only for the server that is actually connected.
 */
object TunnelPing {
    private const val SOCKS_PORT = 10808
    private const val URL_TEXT = "https://www.gstatic.com/generate_204"

    @Volatile var medianMs = -1L
        private set
    @Volatile var samples = 0
        private set
    @Volatile private var running = false
    private val pool = Executors.newSingleThreadExecutor()

    fun reset() {
        medianMs = -1L
        samples = 0
    }

    /** [times] requests, median of the ones that answered; the callback runs on the main thread */
    fun measure(times: Int = 10, onDone: (() -> Unit)? = null) {
        if (running) return
        running = true
        pool.execute {
            val took = ArrayList<Long>(times)
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", SOCKS_PORT))
            for (i in 0 until times) {
                val started = System.nanoTime()
                try {
                    val c = URL(URL_TEXT).openConnection(proxy) as HttpURLConnection
                    c.connectTimeout = 6000
                    c.readTimeout = 6000
                    c.instanceFollowRedirects = false
                    c.requestMethod = "GET"
                    c.inputStream.use { it.readBytes() }
                    took.add(((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L))
                } catch (e: Exception) {
                    AppLog.add("tunnel ping sample " + (i + 1) + " failed: " + (e.message ?: e.toString()))
                }
            }
            Collections.sort(took)
            medianMs = if (took.isEmpty()) -1L else took[took.size / 2]
            samples = took.size
            running = false
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone?.invoke() }
        }
    }
}
