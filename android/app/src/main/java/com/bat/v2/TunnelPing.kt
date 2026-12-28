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
 * object measures the other thing: an HTTP request through the core's own SOCKS port, which leaves at the
 * far end of the tunnel and comes back. Ten attempts, median, only for the server that is connected.
 *
 * Every attempt is logged with its own time, the host and the HTTP status, so the number can be checked
 * instead of trusted: "tunnel ping 3/10: 78 ms, www.gstatic.com, HTTP 204".
 */
object TunnelPing {
    private const val SOCKS_PORT = 10808
    private const val HOST = "www.gstatic.com"
    private const val URL_TEXT = "https://$HOST/generate_204"

    @Volatile var medianMs = -1L
        private set
    @Volatile var samples = 0
        private set
    @Volatile var okSamples = 0
        private set
    @Volatile var lastRunAt = 0L
        private set
    @Volatile var running = false
        private set
    private val last = ArrayList<Long>()
    private val pool = Executors.newSingleThreadExecutor()

    fun reset() {
        medianMs = -1L
        samples = 0
        okSamples = 0
        lastRunAt = 0L
        synchronized(last) { last.clear() }
    }

    /** what the last run actually got, for the diagnostics page */
    fun summary(): String {
        if (lastRunAt == 0L) return "not measured yet"
        val values = synchronized(last) { last.joinToString("/") }
        val when_ = android.text.format.DateFormat.format("HH:mm:ss", lastRunAt).toString()
        return "median " + (if (medianMs > 0) "$medianMs ms" else "—") +
            ", $okSamples of $samples answered, at $when_" +
            (if (values.isNotEmpty()) " (samples $values ms)" else "")
    }

    /** [times] requests, median of the ones that answered; the callback runs on the main thread */
    fun measure(times: Int = 10, reason: String = "", onDone: (() -> Unit)? = null) {
        if (running) {
            AppLog.add("tunnel ping: skipped, a run is still in flight")
            return
        }
        running = true
        AppLog.add("tunnel ping: start, $times requests through 127.0.0.1:$SOCKS_PORT" +
            (if (reason.isNotBlank()) " ($reason)" else ""))
        pool.execute {
            val took = ArrayList<Long>(times)
            var ok = 0
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", SOCKS_PORT))
            for (i in 0 until times) {
                val started = System.nanoTime()
                try {
                    val c = URL(URL_TEXT).openConnection(proxy) as HttpURLConnection
                    c.connectTimeout = 6000
                    c.readTimeout = 6000
                    c.instanceFollowRedirects = false
                    c.requestMethod = "GET"
                    c.setRequestProperty("Cache-Control", "no-store")
                    val code = c.responseCode
                    c.inputStream.use { it.readBytes() }
                    val ms = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
                    // 204 is the answer generate_204 exists for: an empty body, straight from the edge
                    if (code == 204) { ok++; took.add(ms) }
                    AppLog.add("tunnel ping ${i + 1}/$times: $ms ms, $HOST, HTTP $code")
                } catch (e: Exception) {
                    AppLog.add("tunnel ping ${i + 1}/$times: failed, $HOST, " + (e.message ?: e.toString()))
                }
            }
            Collections.sort(took)
            medianMs = if (took.isEmpty()) -1L else took[took.size / 2]
            samples = times
            okSamples = ok
            lastRunAt = System.currentTimeMillis()
            synchronized(last) {
                last.clear()
                last.addAll(took)
            }
            running = false
            AppLog.add("tunnel ping: median " + (if (medianMs > 0) "$medianMs ms" else "none") +
                ", $ok of $times answered with 204")
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone?.invoke() }
        }
    }
}
