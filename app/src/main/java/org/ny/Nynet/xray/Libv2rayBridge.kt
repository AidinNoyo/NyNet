package org.ny.Nynet.xray

import android.content.Context
import android.util.Log
import java.io.File
import java.lang.reflect.Proxy

class Libv2rayBridge(private val context: Context) {
    private var controller: Any? = null

    fun isCoreAvailable(): Boolean = runCatching { Class.forName("libv2ray.Libv2ray"); true }.getOrDefault(false)

    fun startCore(xrayJsonConfig: String, tunFd: Int, socksPort: Int): Result<Unit> = runCatching {
        val libClass = Class.forName("libv2ray.Libv2ray")
        runCatching {
            libClass.getMethod("initCoreEnv", String::class.java, String::class.java)
                .invoke(null, context.filesDir.absolutePath, "")
        }

        val cbClass = Class.forName("libv2ray.CoreCallbackHandler")
        val callback = Proxy.newProxyInstance(cbClass.classLoader, arrayOf(cbClass)) { _, method, args ->
            if (method.name == "onEmitStatus" && args != null && args.size >= 2) {
                Log.d("NyNetXray", "Status(${args[0]}): ${args[1]}")
            }
            if (method.returnType == Int::class.javaPrimitiveType) 0 else 0L
        }

        val instance = libClass.methods.first { it.name == "newCoreController" }.invoke(null, callback)
        controller = instance

        // Always pass 0 to startLoop so Xray binds socks/http cleanly and hev-socks5-tunnel owns tunFd
        val twoArg = instance.javaClass.methods.firstOrNull { it.name == "startLoop" && it.parameterCount == 2 }
        if (twoArg != null) {
            twoArg.invoke(instance, xrayJsonConfig, 0)
        } else {
            instance.javaClass.methods.first { it.name == "startLoop" && it.parameterCount == 1 }.invoke(instance, xrayJsonConfig)
        }

        startTProxy(tunFd, socksPort)
    }

    private fun startTProxy(tunFd: Int, socksPort: Int) {
        val tpClass = Class.forName("hev.htproxy.TProxyService")
        val cfgFile = File(context.filesDir, "tproxy.yml")
        cfgFile.writeText(
            """
            tunnel:
              mtu: 1500
              ipv4: 10.0.0.2
            socks5:
              port: $socksPort
              address: 127.0.0.1
              udp: 'udp'
            misc:
              task-stack-size: 81920
            """.trimIndent()
        )
        val ok = tpClass.getMethod("TProxyStartService", String::class.java, Int::class.javaPrimitiveType)
            .invoke(null, cfgFile.absolutePath, tunFd) as? Boolean ?: false
        Log.d("NyNetXray", "TProxyStartService(fd=$tunFd, socks=$socksPort) -> $ok")
        if (!ok) error("TProxyStartService failed")
    }

    fun queryStats(tag: String, link: String): Long = 0L

    fun getTProxyBytes(): Pair<Long, Long>? = runCatching {
        val tpClass = Class.forName("hev.htproxy.TProxyService")
        val stats = tpClass.getMethod("TProxyGetStats").invoke(null) as? LongArray ?: return@runCatching null
        if (stats.size >= 4) stats[1] to stats[3] else null
    }.getOrNull()

    fun stopCore() {
        runCatching {
            val tpClass = Class.forName("hev.htproxy.TProxyService")
            tpClass.getMethod("TProxyStopService").invoke(null)
        }
        controller?.let { inst ->
            runCatching { inst.javaClass.getMethod("stopLoop").invoke(inst) }
        }
        controller = null
    }
}
