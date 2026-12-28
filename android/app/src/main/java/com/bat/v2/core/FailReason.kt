package com.bat.v2.core

/** One short word for a failed server, for the list row, and the longer sentence for the log. */
object FailReason {

    fun short(msg: String?): String {
        val m = (msg ?: "").lowercase()
        return when {
            m.isBlank() -> "failed"
            m.contains("timeout") || m.contains("timed out") -> "timeout"
            m.contains("refused") || m.contains("unreachable") || m.contains("no route") -> "refused"
            m.contains("x509") || m.contains("certificate") || m.contains("pinned") -> "cert"
            m.contains("xhttp") -> "xhttp"
            m.contains("reset") || m.contains("closed pipe") || m.contains("eof") ||
                m.contains("broken pipe") -> "reset"
            else -> "failed"
        }
    }

    fun long(msg: String?): String = when (short(msg)) {
        "timeout" -> "the server did not answer in time"
        "refused" -> "the server refused the connection"
        "cert" -> "the certificate was rejected"
        "reset" -> "the server closed the connection"
        else -> msg?.takeIf { it.isNotBlank() } ?: "failed"
    }
}
