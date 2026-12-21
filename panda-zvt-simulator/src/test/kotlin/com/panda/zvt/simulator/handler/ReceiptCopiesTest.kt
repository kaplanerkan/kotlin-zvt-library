package com.panda.zvt.simulator.handler

import com.panda.zvt.simulator.config.ErrorSimulation
import com.panda.zvt.simulator.config.ReceiptFormat
import com.panda.zvt.simulator.config.SimulatorConfig
import com.panda.zvt.simulator.protocol.ApduParser
import com.panda.zvt.simulator.protocol.BmpFieldBuilder
import com.panda.zvt.simulator.protocol.PrintLineAttribute
import com.panda.zvt.simulator.protocol.ZvtProtocolConstants
import com.panda.zvt.simulator.state.SimulatorState
import com.panda.zvt.simulator.state.TransactionStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ReceiptCopiesTest {
    private val purchase = ApduParser.ParsedApdu(ZvtProtocolConstants.CMD_AUTHORIZATION, BmpFieldBuilder.amount(1250), 10)
    private val reversal = ApduParser.ParsedApdu(ZvtProtocolConstants.CMD_REVERSAL, BmpFieldBuilder.receiptNumber(1), 6)

    @Test
    fun legacyPrintLinesStillOnlyPrintOnePurchaseSlip() = runTest {
        val router = CommandRouter(SimulatorState(SimulatorConfig(paymentPrintLines = true)), TransactionStore())
        val lines = printed(router.route(purchase))
        assertEquals(8, lines.size)
        assertEquals("Terminal-Beleg", line(lines[1]))
        assertTrue(printed(router.route(reversal)).isEmpty())
    }

    @Test
    fun printLinesMarkBothEndsAndUseTheReversalTrace() = runTest {
        val config = SimulatorConfig(paymentPrintLines = true, receiptFormat = ReceiptFormat.LINES, currencyCode = 756)
        val store = TransactionStore()
        val router = CommandRouter(SimulatorState(config), store)
        for ((request, type) in listOf(purchase to "PAYMENT", reversal to "REVERSAL")) {
            val lines = printed(router.route(request))
            val ends = lines.indices.filter { PrintLineAttribute.isLastLine(lines[it][3]) }
            assertEquals(2, ends.size)
            assertEquals(lines.lastIndex, ends.last())
            assertEquals("MERCHANT RECEIPT", line(lines.first()))
            assertEquals("CUSTOMER RECEIPT", line(lines[ends.first() + 1]))
            val copies = lines.map(::line)
            for (field in listOf(type, "12,50 CHF", "Trace:    " + store.getTransactionCount(), "Beleg:    1")) {
                assertEquals(2, copies.count { field in it })
            }
            assertFalse(copies.any { config.cardData.pan in it })
        }
        assertEquals(2, store.getTransactionCount())
    }

    @Test
    fun customerFirstBlocksContinueWithoutClosingTheFirstPacket() = runTest {
        val config = SimulatorConfig(paymentPrintLines = true, receiptFormat = ReceiptFormat.BLOCKS, customerFirst = true)
        val router = CommandRouter(SimulatorState(config), TransactionStore())
        for (request in listOf(purchase, reversal)) {
            val packets = printed(router.route(request))
            assertEquals(4, packets.size)
            for ((role, copy) in listOf(2, 1).zip(packets.chunked(2))) {
                val first = payload(copy.first())
                assertArrayEquals(byteArrayOf(0x1F, 7, 1, role.toByte()), first.copyOf(4))
                val start = tlv(first.copyOfRange(4, first.size), 0x25)
                val end = tlv(payload(copy.last()), 0x25)
                val marker = byteArrayOf(9, 1, 0xC0.toByte())
                assertFalse(start.takeLast(3).toByteArray().contentEquals(marker))
                assertArrayEquals(marker, end.takeLast(3).toByteArray())
                assertTrue(String(start).contains(if (request == purchase) "PAYMENT" else "REVERSAL"))
                assertTrue(String(end).contains("12,50 EUR"))
            }
        }
    }

    @Test
    fun disabledAndFailedTransactionsDoNotPrint() = runTest {
        val config = SimulatorConfig(receiptFormat = ReceiptFormat.BLOCKS)
        val state = SimulatorState(config)
        val router = CommandRouter(state, TransactionStore())
        for (request in listOf(purchase, reversal)) assertTrue(printed(router.route(request)).isEmpty())
        state.config = config.copy(paymentPrintLines = true, errorSimulation = ErrorSimulation(true, forcedErrorCode = 108))
        for (request in listOf(purchase, reversal)) assertTrue(printed(router.route(request)).isEmpty())
    }

    private fun printed(responses: List<ByteArray>): List<ByteArray> {
        val status = responses.indexOfFirst { it.copyOf(2).contentEquals(ZvtProtocolConstants.RESP_STATUS_INFO) }
        assertTrue(status > 0)
        assertArrayEquals(byteArrayOf(6, 15, 0), responses.last())
        return responses.subList(status + 1, responses.lastIndex)
    }

    private fun line(packet: ByteArray): String {
        assertArrayEquals(byteArrayOf(6, 0xD1.toByte()), packet.copyOf(2))
        return String(packet, 4, packet.size - 4, Charsets.US_ASCII)
    }

    private fun payload(packet: ByteArray): ByteArray {
        assertArrayEquals(byteArrayOf(6, 0xD3.toByte()), packet.copyOf(2))
        assertEquals(packet.size - 3, packet[2].toInt() and 0xFF)
        return tlv(packet.copyOfRange(3, packet.size), 6)
    }

    private fun tlv(bytes: ByteArray, tag: Int): ByteArray {
        assertEquals(tag, bytes[0].toInt())
        val offset = if (bytes[1] == 0x81.toByte()) 3 else 2
        val length = bytes[offset - 1].toInt() and 0xFF
        assertEquals(bytes.size, offset + length)
        return bytes.copyOfRange(offset, bytes.size)
    }
}
