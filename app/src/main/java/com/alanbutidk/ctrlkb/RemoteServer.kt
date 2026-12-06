package com.alanbutidk.ctrlkb

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class RemoteServer(
    private val port: Int,
    private val pin: String,
    private val onInput: (JSONObject) -> Boolean
) {
    private var socket: ServerSocket? = null

    @Volatile
    private var fails = 0

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port))
        socket = s
        thread(isDaemon = true) {
            while (!s.isClosed) {
                val c = try {
                    s.accept()
                } catch (e: Exception) {
                    break
                }
                thread(isDaemon = true) { c.use { handle(it) } }
            }
        }
    }

    fun stop() {
        socket?.close()
        socket = null
    }

    private fun handle(c: Socket) {
        try {
            c.soTimeout = 5000
            val inp = c.getInputStream()
            val out = c.getOutputStream()
            val head = readHead(inp) ?: return
            val lines = head.split("\r\n")
            val parts = lines[0].split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val target = parts[1]
            val path = target.substringBefore("?")
            var len = 0
            for (l in lines.drop(1)) {
                if (l.startsWith("content-length:", ignoreCase = true)) {
                    len = l.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }
            when {
                method == "GET" && path == "/" ->
                    reply(out, 200, "text/html; charset=utf-8", REMOTE_PAGE.toByteArray(Charsets.UTF_8))
                method == "POST" && path == "/k" -> {
                    if (len !in 0..65536) {
                        reply(out, 413, "text/plain", "too big".toByteArray())
                        return
                    }
                    val body = ByteArray(len)
                    DataInputStream(inp).readFully(body)
                    val given = target.substringAfter("p=", "").substringBefore("&")
                    when {
                        fails >= 5 -> reply(out, 429, "text/plain", "locked".toByteArray())
                        given != pin -> {
                            fails++
                            reply(out, 403, "text/plain", "bad pin".toByteArray())
                        }
                        else -> {
                            fails = 0
                            val ok = onInput(JSONObject(String(body, Charsets.UTF_8)))
                            reply(out, if (ok) 200 else 409, "text/plain", (if (ok) "ok" else "no field").toByteArray())
                        }
                    }
                }
                else -> reply(out, 404, "text/plain", "not found".toByteArray())
            }
        } catch (e: Exception) {
            return
        }
    }

    private fun readHead(inp: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 8192) {
            val b = inp.read()
            if (b < 0) return null
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return buf.toString("ISO-8859-1")
        }
        return null
    }

    private fun reply(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val h = "HTTP/1.1 $code OK\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(h.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }
}
