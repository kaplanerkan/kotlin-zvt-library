package com.panda.zvt.simulator

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*

/** A single stdio session implementing the tools subset of MCP 2025-06-18. */
internal class McpSession(private val server: SimulatorServer) {
    private enum class Phase { NEW, INITIALIZING, READY }
    private var phase = Phase.NEW

    private class Tool(val description: String, val execute: () -> JsonObject)

    private val tools = linkedMapOf(
        "terminal_status" to Tool("Inspect terminal state and pending decline.") {
            buildJsonObject {
                put("registered", server.state.isRegistered())
                put("busy", server.state.isBusy())
                put("activeSessions", server.tcpServer.activeSessionCount)
                put("declinePending", server.state.isDeclinePending())
                put("transactionCount", server.store.getTransactionCount())
            }
        },
        "decline_next_payment" to Tool("Decline the next ZVT authorization once. Repeating does not queue declines.") {
            server.state.declineNextPayment()
            buildJsonObject { put("declinePending", true) }
        },
        "transaction_summary" to Tool("Inspect the current batch and the last 20 transactions, oldest first.") {
            val batch = server.store.getAllTransactions()
            buildJsonObject {
                put("count", batch.size)
                put("approvedPayments", batch.count { it.type == "Payment" && it.resultCode.toInt() == 0 })
                putJsonArray("transactions") {
                    for (txn in batch.takeLast(20)) addJsonObject {
                        put("type", txn.type)
                        put("amountCents", txn.amount)
                        put("trace", txn.trace)
                        put("receipt", txn.receipt)
                        put("success", txn.resultCode.toInt() == 0)
                    }
                }
            }
        },
        "reset_simulator" to Tool("Clear transaction history, counters, registration and pending decline. Keep configuration.") {
            server.state.reset()
            server.store.clearAll()
            buildJsonObject { put("reset", true) }
        }
    )

    fun run() {
        val input = System.`in`.bufferedReader(Charsets.UTF_8)
        val output = System.out.bufferedWriter(Charsets.UTF_8)
        for (line in input.lineSequence()) {
            val response = handle(line) ?: continue
            output.write(response.toString())
            output.newLine()
            output.flush()
        }
    }

    internal fun handle(line: String): JsonObject? {
        val message = try {
            Json.parseToJsonElement(line) as? JsonObject
        } catch (_: SerializationException) {
            return errorResponse(JsonNull, -32700, "Parse error")
        }
        val id = message?.get("id") as? JsonPrimitive
        val method = message?.string("method")
        if (message == null || message.string("jsonrpc") != "2.0" || method == null ||
            ("id" in message && (id == null || (!id.isString && id.longOrNull == null)))) {
            return errorResponse(JsonNull, -32600, "Invalid request")
        }
        if (id == null) {
            if (method == "notifications/initialized" && phase == Phase.INITIALIZING) phase = Phase.READY
            return null
        }
        val params = (message["params"] ?: JsonObject(emptyMap())) as? JsonObject
            ?: return errorResponse(id, -32602, "Expected object parameters")

        val result = when {
            method == "ping" -> buildJsonObject {}
            method == "initialize" && phase == Phase.NEW -> {
                if (params.string("protocolVersion") == null) return errorResponse(id, -32602, "Missing protocolVersion")
                phase = Phase.INITIALIZING
                buildJsonObject {
                    put("protocolVersion", "2025-06-18")
                    putJsonObject("capabilities") { putJsonObject("tools") {} }
                    putJsonObject("serverInfo") {
                        put("name", "panda-zvt-simulator")
                        put("version", "1.0")
                    }
                }
            }
            phase != Phase.READY -> return errorResponse(id, -32002, "Initialize the session first")
            method == "tools/list" -> buildJsonObject {
                putJsonArray("tools") {
                    for ((name, tool) in tools) addJsonObject {
                        put("name", name)
                        put("description", tool.description)
                        putJsonObject("inputSchema") {
                            put("type", "object")
                            putJsonObject("properties") {}
                            put("additionalProperties", false)
                        }
                    }
                }
            }
            method == "tools/call" -> {
                val tool = tools[params.string("name")] ?: return errorResponse(id, -32602, "Unknown tool")
                if ("arguments" in params && params["arguments"] != JsonObject(emptyMap())) {
                    return errorResponse(id, -32602, "This tool accepts no arguments")
                }
                val data = tool.execute()
                buildJsonObject {
                    put("structuredContent", data)
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "text")
                            put("text", data.toString())
                        }
                    }
                }
            }
            else -> return errorResponse(id, -32601, "Method not found")
        }
        return buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }
    }

    private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun errorResponse(id: JsonPrimitive, code: Int, message: String) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }
}
