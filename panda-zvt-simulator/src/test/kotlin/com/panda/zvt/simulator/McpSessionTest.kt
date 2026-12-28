package com.panda.zvt.simulator

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class McpSessionTest {
    private val simulator = SimulatorServer()
    private val session = McpSession(simulator)

    private fun request(method: String, params: String = "{}") = session.handle(
        """{"jsonrpc":"2.0","id":"test","method":"$method","params":$params}"""
    )!!

    private fun initialize() {
        val reply = request("initialize", """{"protocolVersion":"unknown","capabilities":{},"clientInfo":{"name":"test","version":"1"}}""")
        assertEquals(JsonPrimitive("test"), reply["id"])
        assertEquals(JsonPrimitive("2025-06-18"), reply["result"]!!.jsonObject["protocolVersion"])
        assertNull(session.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
    }

    @Test
    fun malformedRequestsDoNotEndSession() {
        assertEquals(JsonPrimitive(-32700), session.handle("{")!!["error"]!!.jsonObject["code"])
        assertEquals(JsonPrimitive(-32600), session.handle("[]")!!["error"]!!.jsonObject["code"])
        assertNotNull(request("tools/list")["error"])
        initialize()
        assertEquals(JsonPrimitive(-32601), request("unknown")["error"]!!.jsonObject["code"])
        assertEquals(JsonObject(emptyMap()), request("ping")["result"])
    }

    @Test
    fun onlyValidRequestsMayChangeState() {
        initialize()
        val invalid = request("tools/call", """{"name":"decline_next_payment","arguments":{"count":2}}""")
        assertEquals(JsonPrimitive(-32602), invalid["error"]!!.jsonObject["code"])
        assertNull(session.handle("""{"jsonrpc":"2.0","method":"tools/call","params":{"name":"decline_next_payment"}}"""))
        assertFalse(simulator.state.isDeclinePending())
    }

    @Test
    fun repeatedDeclineRequestsDoNotStackOrChangePersistentErrors() {
        initialize()
        val config = simulator.state.config
        repeat(2) { request("tools/call", """{"name":"decline_next_payment"}""") }
        assertTrue(simulator.state.consumeDecline())
        assertFalse(simulator.state.consumeDecline())
        assertEquals(config, simulator.state.config)
    }
}
