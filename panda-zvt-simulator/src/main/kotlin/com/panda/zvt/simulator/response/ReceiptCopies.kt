package com.panda.zvt.simulator.response

import com.panda.zvt.simulator.config.ReceiptFormat
import com.panda.zvt.simulator.config.SimulatorConfig
import com.panda.zvt.simulator.protocol.ApduBuilder
import com.panda.zvt.simulator.protocol.PrintLineAttribute
import com.panda.zvt.simulator.protocol.ZvtProtocolConstants
import com.panda.zvt.simulator.state.StoredTransaction

/** Optional two-copy scenarios for successful payments and reversals. */
internal object ReceiptCopies {
    private enum class Copy(val type: Byte) { MERCHANT(1), CUSTOMER(2) }

    fun build(transaction: StoredTransaction, config: SimulatorConfig): List<ByteArray> {
        if (!config.paymentPrintLines || config.receiptFormat == ReceiptFormat.SINGLE) return emptyList()

        val text = ReceiptGenerator.generateTransactionReceipt(transaction, config)
        val copies = if (config.customerFirst) Copy.entries.reversed() else Copy.entries
        return copies.flatMap { copy ->
            if (config.receiptFormat == ReceiptFormat.LINES) {
                val lines = listOf(copy.name + " RECEIPT") + text
                lines.mapIndexed { index, line ->
                    if (index == lines.lastIndex) PrintLineBuilder.buildLastLine(line)
                    else PrintLineBuilder.build(line)
                }
            } else {
                // ZVT 13.13 §3.6: start each copy with its type, then continue without
                // a text heading. Only the final block closes the copy with tag 09.
                val type = byteArrayOf(0x1F, 0x07, 1, copy.type)
                val end = byteArrayOf(0x09, 1, PrintLineAttribute.lastLine(PrintLineAttribute.NORMAL))
                val middle = text.size / 2
                listOf(
                    block(type + printTexts(text.take(middle))),
                    block(printTexts(text.drop(middle), end))
                )
            }
        }
    }

    private fun block(data: ByteArray) = ApduBuilder.buildPacket(
        ZvtProtocolConstants.RESP_PRINT_TEXT_BLOCK, tlv(ZvtProtocolConstants.BMP_TLV_CONTAINER, data)
    )

    private fun printTexts(lines: List<String>, end: ByteArray = byteArrayOf()): ByteArray {
        val fields = lines.fold(byteArrayOf()) { bytes, line -> bytes + tlv(7, line.toByteArray(Charsets.US_ASCII)) }
        return tlv(0x25, fields + end)
    }

    // BER lengths inside the container differ from the enclosing APDU length.
    private fun tlv(tag: Byte, value: ByteArray): ByteArray {
        val n = value.size
        val length = when {
            n < 128 -> byteArrayOf(n.toByte())
            n < 256 -> byteArrayOf(0x81.toByte(), n.toByte())
            else -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
        }
        return byteArrayOf(tag) + length + value
    }
}
