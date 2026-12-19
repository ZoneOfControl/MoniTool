package com.monitool.app.data

import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import com.monitool.app.i18n.S

sealed interface ConnState {
    data object Idle : ConnState
    data class Connecting(val name: String) : ConnState
    data class Connected(val pc: SavedPc) : ConnState
    data class Failed(val message: String, val needsPairing: Boolean = false) : ConnState
}

const val HISTORY = 90

/** Rolling series for the sparklines; newest value last. */
data class History(val series: Map<String, List<Float>> = emptyMap()) {
    operator fun get(k: String): List<Float> = series[k].orEmpty()
    fun push(values: Map<String, Float?>): History {
        val m = series.toMutableMap()
        values.forEach { (k, v) ->
            if (v != null && !v.isNaN()) m[k] = (m[k].orEmpty() + v).takeLast(HISTORY)
        }
        return History(m)
    }
}

/**
 * One WebSocket session to a PC agent. Reconnects by itself while a target is set.
 * Pairing: call [pair] with the 6-digit code shown on the PC; the token is saved via [onPaired].
 */
class AgentClient(
    private val scope: CoroutineScope,
    private val onPaired: (SavedPc) -> Unit,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        // send every small message (a trackpad move) at once instead of letting TCP bunch them up
        .socketFactory(NoDelaySocketFactory)
        .build()

    private val _state = MutableStateFlow<ConnState>(ConnState.Idle)
    val state: StateFlow<ConnState> = _state

    private val _snap = MutableStateFlow<Snapshot?>(null)
    val snapshot: StateFlow<Snapshot?> = _snap

    private val _history = MutableStateFlow(History())
    val history: StateFlow<History> = _history

    /** Phone ⇄ PC round trip, ms. */
    private val _rtt = MutableStateFlow<Double?>(null)
    val rtt: StateFlow<Double?> = _rtt

    private val _deck = MutableStateFlow<DeckState?>(null)
    val deck: StateFlow<DeckState?> = _deck

    private var ws: WebSocket? = null
    private var wantDeck = false
    private var target: SavedPc? = null
    private var pairCode: String? = null
    private var loop: Job? = null
    private var gen = 0
    private var rateMs = 1000
    private var wantSensors = false
    private val pings = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private var pingN = 0

    fun connect(pc: SavedPc) {
        pairCode = null
        start(pc)
    }

    /** Pair with a newly found PC; [pc] has an empty token. */
    fun pair(pc: SavedPc, code: String) {
        pairCode = code.trim()
        start(pc)
    }

    fun disconnect() {
        target = null
        gen++
        loop?.cancel()
        ws?.close(1000, "bye")
        ws = null
        _state.value = ConnState.Idle
        _snap.value = null
        _history.value = History()
        _rtt.value = null
        _deck.value = null
    }

    fun setRate(ms: Int) {
        rateMs = ms
        ws?.send(JSONObject().put("t", "rate").put("ms", ms).toString())
    }

    fun setSensors(on: Boolean) {
        wantSensors = on
        ws?.send(JSONObject().put("t", "sensors").put("on", on).toString())
    }

    /** Subscribe to {"t":"deck"} (now playing, volume, taskbar apps) while the remote is open. */
    fun setDeck(on: Boolean) {
        wantDeck = on
        if (isDemo) _deck.value = if (on) Demo.deck(demoVol, demoMute, demoPlaying) else null
        ws?.send(JSONObject().put("t", "deck").put("on", on).toString())
    }

    /** One remote command, e.g. cmd("keys", "k" to "win+d"). See docs/PROTOCOL.md. */
    fun cmd(action: String, vararg args: Pair<String, Any>) {
        if (_state.value !is ConnState.Connected) return
        if (isDemo) { demoCmd(action, args.toMap()); return }
        val o = JSONObject().put("t", "cmd").put("a", action)
        args.forEach { (k, v) -> o.put(k, v) }
        ws?.send(o.toString())
    }

    /** Shows a volume change at once instead of waiting for the PC's echo. */
    fun optimisticVolume(v: Double) {
        _deck.value = _deck.value?.copy(vol = v, mute = if (v > 0) false else _deck.value!!.mute)
    }

    private fun start(pc: SavedPc) {
        target = pc
        val my = ++gen
        loop?.cancel()
        ws?.cancel()
        ws = null
        _snap.value = null
        _history.value = History()
        _deck.value = null
        if (pc.id == Demo.ID) { loop = startDemo(my); return }
        loop = scope.launch {
            var backoff = 1000L
            while (isActive && gen == my) {
                _state.value = ConnState.Connecting(pc.name)
                val closed = kotlinx.coroutines.CompletableDeferred<String?>()
                ws = http.newWebSocket(
                    Request.Builder().url("ws://${pc.host}:${pc.port}/ws").build(),
                    Listener(my, closed),
                )
                // ping loop while the socket is alive
                val pinger = launch {
                    while (isActive) {
                        delay(2000)
                        if (_state.value is ConnState.Connected) {
                            val n = ++pingN
                            pings[n] = System.nanoTime()
                            ws?.send(JSONObject().put("t", "ping").put("n", n).toString())
                        }
                    }
                }
                val reason = closed.await()
                pinger.cancel()
                if (gen != my) return@launch
                if (reason == "bad_code" || reason == "bad_token") {
                    _state.value = ConnState.Failed(
                        if (reason == "bad_code") S.wrongCode else S.pcForgotPhone,
                        needsPairing = true,
                    )
                    return@launch
                }
                _state.value = ConnState.Failed(reason ?: S.connectionLost)
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(8000)
            }
        }
    }

    private fun onSnapshot(s: Snapshot) {
        _snap.value = s
        _history.value = _history.value.push(
            mapOf(
                "cpu" to s.cpu?.load?.toFloat(),
                "cpuTemp" to s.cpu?.temp?.toFloat(),
                "gpu" to s.gpus.firstOrNull()?.load?.toFloat(),
                "gpuTemp" to s.gpus.firstOrNull()?.temp?.toFloat(),
                "ram" to s.ram?.load?.toFloat(),
                "down" to s.net?.down?.toFloat(),
                "up" to s.net?.up?.toFloat(),
                "ping" to s.net?.ping?.toFloat(),
            ),
        )
    }

    val isDemo get() = target?.id == Demo.ID
    private var demoVol = 0.42
    private var demoMute = false
    private var demoPlaying = true

    /** The demo PC: snapshots and remote state generated on the phone, no network at all. */
    private fun startDemo(my: Int) = scope.launch {
        _state.value = ConnState.Connected(Demo.pc)
        // a short history up front, so the sparklines are not empty on the first screen
        repeat(HISTORY / 3) { onSnapshot(Demo.snapshot(false)) }
        while (isActive && gen == my) {
            onSnapshot(Demo.snapshot(wantSensors))
            _deck.value = if (wantDeck) Demo.deck(demoVol, demoMute, demoPlaying) else null
            _rtt.value = 3.0 + Math.random() * 2
            delay(rateMs.toLong())
        }
    }

    /** The few remote commands the demo can answer: volume, mute, play/pause. The rest do nothing. */
    private fun demoCmd(action: String, args: Map<String, Any>) {
        when (action) {
            "vol" -> (args["v"] as? Number)?.let { demoVol = it.toDouble(); demoMute = false }
            "mute" -> demoMute = !demoMute
            "media" -> if (args["k"] == "play") demoPlaying = !demoPlaying
        }
        if (wantDeck) _deck.value = Demo.deck(demoVol, demoMute, demoPlaying)
    }

    private inner class Listener(
        val my: Int,
        val closed: kotlinx.coroutines.CompletableDeferred<String?>,
    ) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val pc = target ?: return
            val code = pairCode
            val hello = if (code != null) {
                JSONObject().put("t", "pair").put("code", code).put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            } else {
                JSONObject().put("t", "hello").put("token", pc.token)
            }
            webSocket.send(hello.toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (gen != my) return
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return
            when (o.optString("t")) {
                "snap" -> {
                    onSnapshot(parseSnapshot(o))
                }
                "deck" -> _deck.value = parseDeck(o)
                "pong" -> pings.remove(o.optInt("n"))?.let { _rtt.value = (System.nanoTime() - it) / 1e6 }
                "paired", "welcome" -> {
                    val old = target ?: return
                    val pc = old.copy(
                        id = o.optString("id", old.id),
                        name = o.optString("name", old.name),
                        token = o.optString("token", old.token),
                    )
                    target = pc
                    pairCode = null
                    onPaired(pc)
                    _state.value = ConnState.Connected(pc)
                    webSocket.send(JSONObject().put("t", "rate").put("ms", rateMs).toString())
                    if (wantSensors) webSocket.send(JSONObject().put("t", "sensors").put("on", true).toString())
                    if (wantDeck) webSocket.send(JSONObject().put("t", "deck").put("on", true).toString())
                }
                "error" -> {
                    closed.complete(o.optString("code"))
                    webSocket.close(1000, null)
                }
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            closed.complete(null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            closed.complete(S.cannotConnect(t.javaClass.simpleName))
        }
    }
}

private object NoDelaySocketFactory : javax.net.SocketFactory() {
    private val base = javax.net.SocketFactory.getDefault()
    private fun java.net.Socket.fast() = apply { tcpNoDelay = true }
    override fun createSocket() = base.createSocket().fast()
    override fun createSocket(host: String, port: Int) = base.createSocket(host, port).fast()
    override fun createSocket(host: String, port: Int, local: java.net.InetAddress, localPort: Int) =
        base.createSocket(host, port, local, localPort).fast()
    override fun createSocket(host: java.net.InetAddress, port: Int) = base.createSocket(host, port).fast()
    override fun createSocket(host: java.net.InetAddress, port: Int, local: java.net.InetAddress, localPort: Int) =
        base.createSocket(host, port, local, localPort).fast()
}
