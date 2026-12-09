package org.ny.Nynet.network

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.ny.Nynet.model.DEFAULT_PING_TEST_URL
import org.ny.Nynet.model.PingMode
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.xray.XrayConfigBuilder
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object PingTester {

    private val pingSemaphore = Semaphore(4)

    suspend fun measureDelay(
        context: Context,
        config: ServerConfig,
        allowInsecure: Boolean = false,
        enableFragment: Boolean = false,
        pingMode: PingMode = PingMode.PROXY_GET,
        timeoutSec: Int = 5,
        testUrl: String = DEFAULT_PING_TEST_URL
    ): Int = withContext(Dispatchers.IO) {
        val cleanTimeoutSec = timeoutSec.coerceIn(5, 15)
        val timeoutMs = cleanTimeoutSec * 1000
        val url = testUrl.trim().ifBlank { DEFAULT_PING_TEST_URL }
        pingSemaphore.withPermit {
            when (pingMode) {
                PingMode.PROXY_GET -> measureProxyGet(context, config, allowInsecure, enableFragment, timeoutMs, url)
                PingMode.PROXY_HEAD -> measureProxyHead(context, config, allowInsecure, enableFragment, timeoutMs, url)
                PingMode.TCP -> measureTcp(config.address, config.port, timeoutMs)
                PingMode.ICMP -> measureIcmp(config.address, cleanTimeoutSec, timeoutMs)
            }
        }
    }

    private suspend fun measureProxyGet(
        context: Context,
        config: ServerConfig,
        allowInsecure: Boolean,
        enableFragment: Boolean,
        timeoutMs: Int,
        testUrl: String
    ): Int = withTimeoutOrNull(timeoutMs.toLong() + 1500L) {
        runCatching {
            val libClass = Class.forName("libv2ray.Libv2ray")
            runCatching {
                libClass.getMethod("initCoreEnv", String::class.java, String::class.java)
                    .invoke(null, context.filesDir.absolutePath, "")
            }
            val xrayJson = XrayConfigBuilder.build(
                config = config,
                allowInsecure = allowInsecure,
                enableFragment = enableFragment,
                includeInbounds = false
            )
            val m = libClass.getMethod("measureOutboundDelay", String::class.java, String::class.java)
            val ms = (m.invoke(null, xrayJson, testUrl) as? Long) ?: -1L
            if (ms > 0L) ms.toInt() else -1
        }.onFailure { err ->
            Log.w("NyNetPing", "Proxy GET failed for ${config.name}: ${err.cause?.message ?: err.message}")
        }.getOrDefault(-1)
    } ?: -1

    private suspend fun measureProxyHead(
        context: Context,
        config: ServerConfig,
        allowInsecure: Boolean,
        enableFragment: Boolean,
        timeoutMs: Int,
        testUrl: String
    ): Int = withTimeoutOrNull(timeoutMs.toLong() + 2500L) {
        var ctrl: Any? = null
        try {
            val (socksPort, httpPort) = ServerSocket(0).use { s1 ->
                ServerSocket(0).use { s2 -> s1.localPort to s2.localPort }
            }
            val libClass = Class.forName("libv2ray.Libv2ray")
            runCatching {
                libClass.getMethod("initCoreEnv", String::class.java, String::class.java)
                    .invoke(null, context.filesDir.absolutePath, "")
            }
            val cbClass = Class.forName("libv2ray.CoreCallbackHandler")
            val cb = java.lang.reflect.Proxy.newProxyInstance(cbClass.classLoader, arrayOf(cbClass)) { _, m, _ ->
                if (m.returnType == Int::class.javaPrimitiveType) 0 else 0L
            }
            val instance = libClass.methods.first { it.name == "newCoreController" }.invoke(null, cb)
            ctrl = instance
            val xrayJson = XrayConfigBuilder.build(
                config = config,
                socksPort = socksPort,
                httpPort = httpPort,
                lanShareEnabled = false,
                allowInsecure = allowInsecure,
                enableFragment = enableFragment,
                includeInbounds = true
            )
            val twoArg = instance.javaClass.methods.firstOrNull { it.name == "startLoop" && it.parameterCount == 2 }
            if (twoArg != null) twoArg.invoke(instance, xrayJson, 0)
            else instance.javaClass.methods.first { it.name == "startLoop" && it.parameterCount == 1 }.invoke(instance, xrayJson)

            var ready = false
            for (i in 0 until 20) {
                try {
                    Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", httpPort), 100) }
                    ready = true
                    break
                } catch (_: Throwable) {
                    delay(40)
                }
            }
            if (!ready) return@withTimeoutOrNull -1

            val proxy = java.net.Proxy(java.net.Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", httpPort))
            val start = SystemClock.elapsedRealtime()
            val conn = (URL(testUrl).openConnection(proxy) as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = false
                setRequestProperty("Connection", "close")
            }
            try {
                val code = conn.responseCode
                val elapsed = (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
                if (code in 100..499) elapsed else -1
            } finally {
                runCatching { conn.disconnect() }
            }
        } catch (err: Throwable) {
            Log.w("NyNetPing", "Proxy HEAD failed for ${config.name}: ${err.message}")
            -1
        } finally {
            ctrl?.let { inst -> runCatching { inst.javaClass.getMethod("stopLoop").invoke(inst) } }
        }
    } ?: -1

    private fun measureTcp(host: String, port: Int, timeoutMs: Int): Int = runCatching {
        val sock = Socket()
        val start = SystemClock.elapsedRealtime()
        sock.use { it.connect(InetSocketAddress(host.trim(), port), timeoutMs) }
        (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
    }.getOrDefault(-1)

    private suspend fun measureIcmp(host: String, timeoutSec: Int, timeoutMs: Int): Int = withTimeoutOrNull(timeoutMs.toLong() + 1000L) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) return@withTimeoutOrNull -1
        var proc: Process? = null
        try {
            val bin = if (cleanHost.contains(':')) "/system/bin/ping6" else "/system/bin/ping"
            val t0 = SystemClock.elapsedRealtime()
            proc = ProcessBuilder(bin, "-c", "1", "-W", timeoutSec.toString(), cleanHost).start()
            val finished = proc.waitFor(timeoutMs.toLong() + 500L, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@withTimeoutOrNull -1
            }
            val out = proc.inputStream.bufferedReader().readText()
            if (proc.exitValue() == 0) {
                val m = Regex("time=([0-9]+(?:\\.[0-9]+)?)\\s*ms").find(out)
                val parsed = m?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.roundToInt()
                return@withTimeoutOrNull (parsed ?: (SystemClock.elapsedRealtime() - t0).toInt()).coerceAtLeast(1)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { proc?.destroy() }
        }
        runCatching {
            val t0 = SystemClock.elapsedRealtime()
            val ok = InetAddress.getByName(cleanHost).isReachable(timeoutMs)
            if (ok) (SystemClock.elapsedRealtime() - t0).toInt().coerceAtLeast(1) else -1
        }.getOrDefault(-1)
    } ?: -1

    suspend fun pingBatchIncremental(
        context: Context,
        configs: List<ServerConfig>,
        allowInsecure: Boolean = false,
        enableFragment: Boolean = false,
        pingMode: PingMode = PingMode.PROXY_GET,
        timeoutSec: Int = 5,
        testUrl: String = DEFAULT_PING_TEST_URL,
        onResult: suspend (String, Int) -> Unit
    ) = coroutineScope {
        configs.map { cfg ->
            async {
                val ms = measureDelay(context, cfg, allowInsecure, enableFragment, pingMode, timeoutSec, testUrl)
                onResult(cfg.id, ms)
            }
        }.awaitAll()
    }
}
