package com.example.transfer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.IntentCompat
import com.example.model.NfcExchangePayload
import com.example.model.SimpleShareQrPayload
import kotlinx.serialization.encodeToString
import java.nio.charset.Charset

data class NfcHardwareStatus(
    val isSupported: Boolean = false,
    val isEnabled: Boolean = false
)

object NfcTransferManager {

    private val SELECT_AID_COMMAND = byteArrayOf(
        0x00, 0xA4.toByte(), 0x04, 0x00, 0x08,
        0xF0.toByte(), 0x53, 0x48, 0x45, 0x54, 0x41, 0x42, 0x31
    )
    private val GET_PAIR_COMMAND = byteArrayOf(0x80.toByte(), 0x10, 0x00, 0x00, 0x00)
    private val SW_OK = byteArrayOf(0x90.toByte(), 0x00)

    fun inspectStatus(context: Context): NfcHardwareStatus {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(context) }.getOrNull()
        return NfcHardwareStatus(
            isSupported = adapter != null,
            isEnabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        )
    }

    fun openNfcSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_NFC)
        } else {
            Intent(Settings.ACTION_NFC_SETTINGS)
        }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (runCatching { context.startActivity(intent) }.isFailure) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_NFC_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                )
            }
        }
    }

    fun enableSenderReaderMode(
        activity: Activity,
        outgoingPayload: () -> NfcExchangePayload,
        onExchanged: (remotePair: SimpleShareQrPayload?, sentPayload: NfcExchangePayload) -> Unit,
        onError: () -> Unit
    ) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V
        val extras = Bundle().apply {
            putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250)
        }
        runCatching {
            adapter.enableReaderMode(activity, { tag ->
                handleDetectedTagOnSender(tag, outgoingPayload(), onExchanged, onError)
            }, flags, extras)
        }
    }

    fun enableReceiverTagReaderMode(
        activity: Activity,
        onPayloadReceived: (NfcExchangePayload) -> Unit
    ) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V
        runCatching {
            adapter.enableReaderMode(activity, { tag ->
                readNdefFromTag(tag)?.let(onPayloadReceived)
            }, flags, null)
        }
    }

    fun disableReaderMode(activity: Activity) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching { adapter.disableReaderMode(activity) }
    }

    fun extractPayloadFromNdefIntent(intent: Intent?): NfcExchangePayload? {
        if (intent == null) return null
        val action = intent.action ?: return null
        if (action != NfcAdapter.ACTION_NDEF_DISCOVERED &&
            action != NfcAdapter.ACTION_TECH_DISCOVERED &&
            action != NfcAdapter.ACTION_TAG_DISCOVERED
        ) {
            return null
        }

        val rawMsgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
                ?.mapNotNull { it as? NdefMessage }
                ?.toTypedArray()
        }
        val firstMsg = rawMsgs?.firstOrNull() as? NdefMessage
        if (firstMsg != null) {
            return parseNdefMessage(firstMsg)
        }

        val tag = IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java)
        return tag?.let { readNdefFromTag(it) }
    }

    private fun handleDetectedTagOnSender(
        tag: Tag,
        payload: NfcExchangePayload,
        onExchanged: (remotePair: SimpleShareQrPayload?, sentPayload: NfcExchangePayload) -> Unit,
        onError: () -> Unit
    ) {
        val isoDep = IsoDep.get(tag)
        if (isoDep != null) {
            val handled = runCatching {
                isoDep.connect()
                isoDep.timeout = 4000
                val selResp = isoDep.transceive(SELECT_AID_COMMAND)
                if (!endsWithSwOk(selResp)) {
                    isoDep.close()
                    return@runCatching false
                }

                // Optionally read receiver's SimpleShareQrPayload first
                var remotePair: SimpleShareQrPayload? = null
                val getResp = isoDep.transceive(GET_PAIR_COMMAND)
                if (endsWithSwOk(getResp) && getResp.size > 2) {
                    val jsonStr = getResp.copyOfRange(0, getResp.size - 2).toString(Charsets.UTF_8)
                    remotePair = runCatching {
                        TransferProtocol.json.decodeFromString<SimpleShareQrPayload>(jsonStr)
                    }.getOrNull()
                }

                // Push payload (text or sender pair info) in 200-byte chunks
                val encoded = TransferProtocol.json.encodeToString(payload).toByteArray(Charsets.UTF_8)
                val chunkSize = 200
                var offset = 0
                while (offset < encoded.size) {
                    val end = minOf(offset + chunkSize, encoded.size)
                    val isFinal = (end == encoded.size)
                    val sliceLen = end - offset
                    val apdu = ByteArray(5 + sliceLen)
                    apdu[0] = 0x80.toByte()
                    apdu[1] = 0x20
                    apdu[2] = if (isFinal) 0x01 else 0x00
                    apdu[3] = 0x00
                    apdu[4] = sliceLen.toByte()
                    System.arraycopy(encoded, offset, apdu, 5, sliceLen)
                    val pushResp = isoDep.transceive(apdu)
                    if (!endsWithSwOk(pushResp)) {
                        isoDep.close()
                        return@runCatching false
                    }
                    offset = end
                }
                isoDep.close()
                onExchanged(remotePair, payload)
                true
            }.getOrDefault(false)

            if (handled) return
        }

        // Fallback: writable NDEF tag (e.g. NFC sticker/card)
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            val wrote = runCatching {
                ndef.connect()
                if (!ndef.isWritable) {
                    ndef.close()
                    return@runCatching false
                }
                val record = if (payload.kind == "TEXT" && payload.text.isNotBlank()) {
                    NdefRecord.createTextRecord("fa", payload.text)
                } else {
                    val uriData = UriEscaper.buildSimpleSharePairUri(payload)
                    NdefRecord.createUri(uriData)
                }
                val msg = NdefMessage(arrayOf(record))
                if (ndef.maxSize >= msg.toByteArray().size) {
                    ndef.writeNdefMessage(msg)
                    ndef.close()
                    onExchanged(null, payload)
                    true
                } else {
                    ndef.close()
                    false
                }
            }.getOrDefault(false)
            if (wrote) return
        }

        onError()
    }

    private fun readNdefFromTag(tag: Tag): NfcExchangePayload? {
        val ndef = Ndef.get(tag) ?: return null
        return runCatching {
            ndef.connect()
            val msg = ndef.ndefMessage ?: ndef.cachedNdefMessage
            ndef.close()
            msg?.let { parseNdefMessage(it) }
        }.getOrNull()
    }

    private fun parseNdefMessage(msg: NdefMessage): NfcExchangePayload? {
        for (record in msg.records) {
            val uri = record.toUri()
            if (uri != null && uri.scheme.equals("simpleshare", ignoreCase = true)) {
                val payloadParam = uri.getQueryParameter("payload")
                if (!payloadParam.isNullOrBlank()) {
                    QrConnectionHelper.decodePayload(payloadParam)?.let { pair ->
                        return NfcExchangePayload(kind = "PAIR", pair = pair)
                    }
                }
            }

            if (record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_TEXT)) {
                val raw = record.payload
                if (raw.isNotEmpty()) {
                    val status = raw[0].toInt()
                    val encoding = if ((status and 0x80) == 0) Charsets.UTF_8 else Charsets.UTF_16
                    val langLen = status and 0x3F
                    if (1 + langLen <= raw.size) {
                        val text = String(raw, 1 + langLen, raw.size - 1 - langLen, encoding)
                        if (text.isNotBlank()) {
                            return NfcExchangePayload(kind = "TEXT", text = text)
                        }
                    }
                }
            }
        }
        return null
    }

    private fun endsWithSwOk(resp: ByteArray): Boolean {
        return resp.size >= 2 &&
            resp[resp.size - 2] == SW_OK[0] &&
            resp[resp.size - 1] == SW_OK[1]
    }

    private object UriEscaper {
        fun buildSimpleSharePairUri(payload: NfcExchangePayload): String {
            val encodedPair = payload.pair?.let { QrConnectionHelper.encodePayload(it) } ?: ""
            return "simpleshare://pair?payload=${java.net.URLEncoder.encode(encodedPair, Charset.forName("UTF-8").name())}"
        }
    }
}
