package com.sheepclass.app.asr

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

sealed interface VolcServerFrame {
    data class FullResponse(
        val sequence: Int?,
        val isLastPackage: Boolean,
        val payload: VolcAsrResponsePayload,
        val rawJson: String
    ) : VolcServerFrame

    data class ServerError(
        val errorCode: Int,
        val message: String
    ) : VolcServerFrame

    data class Unknown(
        val messageType: Int,
        val flags: Int
    ) : VolcServerFrame
}

/**
 * Strict implementation of Volcengine V3 Bigmodel SAUC binary frame protocol.
 */
object VolcBinaryProtocol {

    const val HEADER_BYTE0: Byte = 0x11 // version = 0b0001, headerSize = 0b0001 (4 bytes)
    const val HEADER_RESERVED: Byte = 0x00

    const val MSG_TYPE_FULL_CLIENT_REQUEST = 0x01
    const val MSG_TYPE_AUDIO_ONLY_REQUEST = 0x02
    const val MSG_TYPE_FULL_SERVER_RESPONSE = 0x09
    const val MSG_TYPE_SERVER_ERROR = 0x0F

    const val FLAGS_NONE = 0x00
    const val FLAGS_POS_SEQUENCE = 0x01
    const val FLAGS_LAST_PACKAGE = 0x02
    const val FLAGS_LAST_WITH_SEQUENCE = 0x03

    const val SERIALIZATION_NONE = 0x00
    const val SERIALIZATION_JSON = 0x01

    const val COMPRESSION_NONE = 0x00
    const val COMPRESSION_GZIP = 0x01

    // Byte 1 values
    const val BYTE1_FULL_CLIENT_REQUEST: Byte = 0x10 // 0b0001 | 0b0000
    const val BYTE1_AUDIO_ONLY: Byte = 0x20          // 0b0010 | 0b0000
    const val BYTE1_AUDIO_ONLY_LAST: Byte = 0x22     // 0b0010 | 0b0010

    // Byte 2 values
    const val BYTE2_JSON_GZIP: Byte = 0x11           // 0b0001 | 0b0001
    const val BYTE2_RAW_GZIP: Byte = 0x01            // 0b0000 | 0b0001

    fun packFullClientRequest(jsonPayload: String): ByteArray {
        val compressed = gzipCompress(jsonPayload.toByteArray(Charsets.UTF_8))
        return buildFrame(
            byte1 = BYTE1_FULL_CLIENT_REQUEST,
            byte2 = BYTE2_JSON_GZIP,
            payload = compressed
        )
    }

    fun packAudioChunk(pcmBytes: ByteArray, isLast: Boolean = false): ByteArray {
        val compressed = gzipCompress(pcmBytes)
        val byte1 = if (isLast) BYTE1_AUDIO_ONLY_LAST else BYTE1_AUDIO_ONLY
        return buildFrame(
            byte1 = byte1,
            byte2 = BYTE2_RAW_GZIP,
            payload = compressed
        )
    }

    fun parseServerMessage(bytes: ByteArray): VolcServerFrame {
        require(bytes.size >= 4) { "服务端二进制帧长度不足 4 字节: ${bytes.size}" }

        val headerSizeBytes = ((bytes[0].toInt() and 0x0F) * 4).coerceAtLeast(4)
        require(bytes.size >= headerSizeBytes) { "帧数据不足 Header 长度: ${bytes.size} < $headerSizeBytes" }

        val byte1 = bytes[1].toInt() and 0xFF
        val byte2 = bytes[2].toInt() and 0xFF

        val messageType = (byte1 ushr 4) and 0x0F
        val flags = byte1 and 0x0F
        val compression = byte2 and 0x0F

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        buf.position(headerSizeBytes)

        return when (messageType) {
            MSG_TYPE_FULL_SERVER_RESPONSE -> {
                val hasSequence = (flags and FLAGS_POS_SEQUENCE) != 0
                val isLast = (flags and FLAGS_LAST_PACKAGE) != 0
                val sequence = if (hasSequence && buf.remaining() >= 4) {
                    buf.int
                } else {
                    null
                }
                require(buf.remaining() >= 4) { "FullResponse 缺少 Payload 长度字段" }
                val payloadSize = buf.int
                require(payloadSize >= 0 && buf.remaining() >= payloadSize) {
                    "FullResponse Payload 长度非法: payloadSize=$payloadSize, remaining=${buf.remaining()}"
                }
                val rawPayload = ByteArray(payloadSize)
                buf.get(rawPayload)
                val decodedBytes = if (compression == COMPRESSION_GZIP && rawPayload.isNotEmpty()) {
                    gzipDecompress(rawPayload)
                } else {
                    rawPayload
                }
                val jsonText = decodedBytes.toString(Charsets.UTF_8)
                val payload = if (jsonText.isBlank()) {
                    VolcAsrResponsePayload()
                } else {
                    volcJson.decodeFromString<VolcAsrResponsePayload>(jsonText)
                }
                VolcServerFrame.FullResponse(
                    sequence = sequence,
                    isLastPackage = isLast,
                    payload = payload,
                    rawJson = jsonText
                )
            }

            MSG_TYPE_SERVER_ERROR -> {
                require(buf.remaining() >= 4) { "ServerError 缺少错误码字段" }
                val errorCode = buf.int
                val messageBytes = if (buf.remaining() >= 4) {
                    val msgSize = buf.int
                    if (msgSize in 0..buf.remaining()) {
                        ByteArray(msgSize).also { buf.get(it) }
                    } else {
                        ByteArray(buf.remaining()).also { buf.get(it) }
                    }
                } else {
                    ByteArray(buf.remaining()).also { buf.get(it) }
                }
                val decodedBytes = if (
                    compression == COMPRESSION_GZIP &&
                    isGzipStream(messageBytes)
                ) {
                    runCatching { gzipDecompress(messageBytes) }.getOrDefault(messageBytes)
                } else {
                    messageBytes
                }
                val msg = decodedBytes.toString(Charsets.UTF_8).ifBlank { "服务端返回错误码 $errorCode" }
                VolcServerFrame.ServerError(errorCode = errorCode, message = msg)
            }

            else -> VolcServerFrame.Unknown(messageType = messageType, flags = flags)
        }
    }

    private fun buildFrame(byte1: Byte, byte2: Byte, payload: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(4 + 4 + payload.size).order(ByteOrder.BIG_ENDIAN)
        out.put(HEADER_BYTE0)
        out.put(byte1)
        out.put(byte2)
        out.put(HEADER_RESERVED)
        out.putInt(payload.size)
        out.put(payload)
        return out.array()
    }

    fun gzipCompress(input: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gzip ->
            gzip.write(input)
        }
        return baos.toByteArray()
    }

    fun gzipDecompress(input: ByteArray): ByteArray {
        if (input.isEmpty()) return ByteArray(0)
        return GZIPInputStream(ByteArrayInputStream(input)).use { gzip ->
            gzip.readBytes()
        }
    }

    private fun isGzipStream(bytes: ByteArray): Boolean {
        return bytes.size >= 2 &&
            (bytes[0].toInt() and 0xFF) == 0x1F &&
            (bytes[1].toInt() and 0xFF) == 0x8B
    }
}
