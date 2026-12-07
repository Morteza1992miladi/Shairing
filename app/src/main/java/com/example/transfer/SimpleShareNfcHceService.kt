package com.example.transfer

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import java.io.ByteArrayOutputStream

class SimpleShareNfcHceService : HostApduService() {

    companion object {
        // AID: F053484554414231 ("F0 S H E T A B 1")
        private val SELECT_APDU_HEADER = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00)
        private val AID_BYTES = byteArrayOf(
            0xF0.toByte(), 0x53, 0x48, 0x45, 0x54, 0x41, 0x42, 0x31
        )

        private const val CLA_SIMPLESHARE: Byte = 0x80.toByte()
        private const val INS_GET_RECEIVER_PAIR: Byte = 0x10
        private const val INS_PUSH_DATA: Byte = 0x20

        private val SW_OK = byteArrayOf(0x90.toByte(), 0x00)
        private val SW_NOT_READY = byteArrayOf(0x6A, 0x82.toByte())
        private val SW_UNKNOWN = byteArrayOf(0x6F, 0x00)

        @Volatile
        var receiverPairJsonBytes: ByteArray? = null

        @Volatile
        var onIncomingJsonReceived: ((String) -> Unit)? = null
    }

    private val incomingBuffer = ByteArrayOutputStream()

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        if (commandApdu == null || commandApdu.size < 4) return SW_UNKNOWN

        if (isSelectAidApdu(commandApdu)) {
            incomingBuffer.reset()
            return SW_OK
        }

        if (commandApdu[0] == CLA_SIMPLESHARE && commandApdu[1] == INS_GET_RECEIVER_PAIR) {
            val payload = receiverPairJsonBytes ?: return SW_NOT_READY
            return payload + SW_OK
        }

        if (commandApdu[0] == CLA_SIMPLESHARE && commandApdu[1] == INS_PUSH_DATA && commandApdu.size >= 5) {
            val isFinal = commandApdu[2] == 0x01.toByte()
            val len = commandApdu[4].toInt() and 0xFF
            if (5 + len > commandApdu.size) return SW_UNKNOWN
            if (len > 0) {
                incomingBuffer.write(commandApdu, 5, len)
            }
            if (isFinal) {
                val rawJson = incomingBuffer.toByteArray().toString(Charsets.UTF_8)
                incomingBuffer.reset()
                onIncomingJsonReceived?.invoke(rawJson)
            }
            return SW_OK
        }

        return SW_UNKNOWN
    }

    override fun onDeactivated(reason: Int) {
        incomingBuffer.reset()
    }

    private fun isSelectAidApdu(apdu: ByteArray): Boolean {
        if (apdu.size < 5 + AID_BYTES.size) return false
        for (i in SELECT_APDU_HEADER.indices) {
            if (apdu[i] != SELECT_APDU_HEADER[i]) return false
        }
        val lc = apdu[4].toInt() and 0xFF
        if (lc != AID_BYTES.size || apdu.size < 5 + lc) return false
        for (i in AID_BYTES.indices) {
            if (apdu[5 + i] != AID_BYTES[i]) return false
        }
        return true
    }
}
