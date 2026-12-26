package com.fly97.pulse.android.data.realtime

import android.util.Log
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * OkHttp 实现的 WS 传输。握手请求只设置 `Origin`（与服务端同源策略一致），
 * **不携带 Cookie 头**——凭证面收敛为一次性 ticket 查询参数。
 */
class OkHttpWsTransport : WsTransport {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        // WS 长连接：读超时必须关闭，心跳由应用层 client.ping 维持。
        .readTimeout(0, TimeUnit.SECONDS)
        .build()

    override fun open(url: String, origin: String, listener: WsListener): WsSession {
        val request = Request.Builder()
            .url(url)
            .apply { if (origin.isNotEmpty()) header("Origin", origin) }
            .build()
        val ws = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    listener.onFrame(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    listener.onFrame(bytes.utf8())
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    listener.onClosed()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.w("PulseRealtime", "websocket failure: ${t.message}")
                    listener.onFailure(t)
                }
            },
        )
        return object : WsSession {
            override fun send(text: String): Boolean = ws.send(text)

            override fun cancel() {
                ws.cancel()
            }
        }
    }
}
