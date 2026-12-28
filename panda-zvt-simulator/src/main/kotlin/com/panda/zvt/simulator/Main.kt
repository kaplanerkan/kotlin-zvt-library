package com.panda.zvt.simulator

import com.panda.zvt.simulator.config.SimulatorConfig
import kotlinx.coroutines.runBlocking

fun main(args: Array<String>) {
    val config = parseArgs(args)
    val mcp = "--mcp" in args
    if (mcp) System.setProperty("panda.log.target", "System.err")
    val server = SimulatorServer(config)

    Runtime.getRuntime().addShutdownHook(Thread {
        server.stop()
    })

    runBlocking {
        server.start()
    }

    if (mcp) {
        McpSession(server).run()
        return // EOF triggers the same shutdown hook as normal termination.
    }

    // Keep main thread alive
    Thread.currentThread().join()
}

private fun parseArgs(args: Array<String>): SimulatorConfig {
    var config = SimulatorConfig()

    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "--mcp" -> Unit
            "--zvt-port" -> {
                config = config.copy(zvtPort = args[++i].toInt())
            }
            "--api-port" -> {
                config = config.copy(apiPort = args[++i].toInt())
            }
            "--terminal-id" -> {
                config = config.copy(terminalId = args[++i])
            }
            "--help", "-h" -> {
                println("""
                    ZVT Terminal Simulator

                    Usage: panda-zvt-simulator [options]

                    Options:
                      --mcp                  Enable MCP control over stdin/stdout
                      --zvt-port <port>      ZVT TCP port (default: 20007)
                      --api-port <port>      HTTP API port (default: 8080)
                      --terminal-id <id>     Terminal ID (default: 29001234)
                      --help, -h             Show this help
                """.trimIndent())
                System.exit(0)
            }
            else -> {
                System.err.println("Unknown argument: ${args[i]}")
                System.exit(1)
            }
        }
        i++
    }

    return config
}
