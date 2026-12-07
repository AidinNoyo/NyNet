package org.ny.Nynet.network

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.ny.Nynet.model.ServerConfig
import org.ny.Nynet.xray.XrayConfigBuilder

object PingTester {

    private val pingSemaphore = Semaphore(4)

    suspend fun measureDelay(
        context: Context,
        config: ServerConfig,
        allowInsecure: Boolean = false,
        enableFragment: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        pingSemaphore.withPermit {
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
                val ms = (m.invoke(null, xrayJson, "https://www.gstatic.com/generate_204") as? Long) ?: -1L
                if (ms > 0L) ms.toInt() else -1
            }.onFailure { err ->
                Log.w("NyNetPing", "Real ping failed for ${config.name}: ${err.cause?.message ?: err.message}")
            }.getOrDefault(-1)
        }
    }

    suspend fun pingBatchIncremental(
        context: Context,
        configs: List<ServerConfig>,
        allowInsecure: Boolean = false,
        enableFragment: Boolean = false,
        onResult: suspend (String, Int) -> Unit
    ) = coroutineScope {
        configs.map { cfg ->
            async {
                val ms = measureDelay(context, cfg, allowInsecure, enableFragment)
                onResult(cfg.id, ms)
            }
        }.awaitAll()
    }
}
