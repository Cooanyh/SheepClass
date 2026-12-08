package com.sheepclass.app.asr

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VolcBinaryProtocolTest {

    @Test
    fun packFullClientRequestMatchesV3HeaderAndGzipHotwordPayload() {
        val manyHotwords = (1..120).map { "专业术语$it" } + listOf("专业术语1", "  ")
        val json = VolcRequestFactory.buildFullClientRequestJson(
            uid = "test-user",
            enableNonstream = true,
            endpoint = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async",
            hotwords = manyHotwords
        )

        val parsedRoot = volcJson.parseToJsonElement(json).jsonObject
        val reqObj = parsedRoot["request"]!!.jsonObject
        assertEquals("bigmodel", reqObj["model_name"]!!.jsonPrimitive.content)
        assertEquals("true", reqObj["enable_itn"]!!.jsonPrimitive.content)
        assertEquals("true", reqObj["enable_punc"]!!.jsonPrimitive.content)
        assertEquals("true", reqObj["enable_ddc"]!!.jsonPrimitive.content)
        assertEquals("true", reqObj["show_utterances"]!!.jsonPrimitive.content)
        assertEquals("550", reqObj["end_window_size"]!!.jsonPrimitive.content)
        assertEquals("1000", reqObj["force_to_speech_time"]!!.jsonPrimitive.content)
        assertEquals("5000", reqObj["vad_segment_duration"]!!.jsonPrimitive.content)

        val contextStr = reqObj["corpus"]!!.jsonObject["context"]!!.jsonPrimitive.content
        val hotwordsArr = volcJson.parseToJsonElement(contextStr).jsonObject["hotwords"]!!.jsonArray
        assertEquals(100, hotwordsArr.size)
        assertEquals("专业术语1", hotwordsArr[0].jsonObject["word"]!!.jsonPrimitive.content)

        val frame = VolcBinaryProtocol.packFullClientRequest(json)
        assertEquals(0x11.toByte(), frame[0])
        assertEquals(0x10.toByte(), frame[1])
        assertEquals(0x11.toByte(), frame[2])
        assertEquals(0x00.toByte(), frame[3])

        val payloadLen = ByteBuffer.wrap(frame, 4, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals(frame.size - 8, payloadLen)

        val compressed = frame.copyOfRange(8, frame.size)
        val decompressedJson = VolcBinaryProtocol.gzipDecompress(compressed).toString(Charsets.UTF_8)
        assertEquals(json, decompressedJson)
    }

    @Test
    fun packAudioChunkProducesIntermediateAndLastFrames() {
        val pcm = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val midFrame = VolcBinaryProtocol.packAudioChunk(pcm, isLast = false)
        assertEquals(0x11.toByte(), midFrame[0])
        assertEquals(0x20.toByte(), midFrame[1])
        assertEquals(0x01.toByte(), midFrame[2])
        assertEquals(0x00.toByte(), midFrame[3])
        val midLen = ByteBuffer.wrap(midFrame, 4, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals(midFrame.size - 8, midLen)
        assertArrayEquals(pcm, VolcBinaryProtocol.gzipDecompress(midFrame.copyOfRange(8, midFrame.size)))

        val lastFrame = VolcBinaryProtocol.packAudioChunk(ByteArray(0), isLast = true)
        assertEquals(0x11.toByte(), lastFrame[0])
        assertEquals(0x22.toByte(), lastFrame[1])
        assertEquals(0x01.toByte(), lastFrame[2])
        assertEquals(0x00.toByte(), lastFrame[3])
        assertEquals(0, VolcBinaryProtocol.gzipDecompress(lastFrame.copyOfRange(8, lastFrame.size)).size)
    }

    @Test
    fun parseServerFullResponseDecodesSequenceAndUtterances() {
        val json = """
            {
              "audio_info": {"duration": 2400},
              "result": {
                "text": "梯度下降算法大家要掌握",
                "utterances": [
                  {"text": "梯度下降算法", "start_time": 100, "end_time": 1200, "definite": true},
                  {"text": "大家要掌握", "start_time": 1250, "end_time": 2300, "definite": false}
                ]
              }
            }
        """.trimIndent()
        val gzipPayload = VolcBinaryProtocol.gzipCompress(json.toByteArray(Charsets.UTF_8))

        val buf = ByteBuffer.allocate(4 + 4 + 4 + gzipPayload.size).order(ByteOrder.BIG_ENDIAN)
        buf.put(0x11.toByte())
        buf.put(0x91.toByte()) // msgType = 0x09 | flags = 0x01 (pos sequence)
        buf.put(0x11.toByte()) // JSON + Gzip
        buf.put(0x00.toByte())
        buf.putInt(12)         // sequence = 12
        buf.putInt(gzipPayload.size)
        buf.put(gzipPayload)

        val parsed = VolcBinaryProtocol.parseServerMessage(buf.array()) as VolcServerFrame.FullResponse
        assertEquals(12, parsed.sequence)
        assertFalse(parsed.isLastPackage)
        val utts = parsed.payload.result!!.utterances
        assertEquals(2, utts.size)
        assertTrue(utts[0].definite)
        assertEquals("梯度下降算法", utts[0].text)
        assertFalse(utts[1].definite)
        assertEquals("大家要掌握", utts[1].text)
    }

    @Test
    fun parseServerErrorDecodesErrorCodeAndMessage() {
        val msgBytes = "Invalid X-Api-Key".toByteArray(Charsets.UTF_8)
        val buf = ByteBuffer.allocate(4 + 4 + 4 + msgBytes.size).order(ByteOrder.BIG_ENDIAN)
        buf.put(0x11.toByte())
        buf.put(0xF0.toByte()) // Server Error
        buf.put(0x10.toByte()) // JSON/plain + no gzip
        buf.put(0x00.toByte())
        buf.putInt(45000010)
        buf.putInt(msgBytes.size)
        buf.put(msgBytes)

        val parsed = VolcBinaryProtocol.parseServerMessage(buf.array()) as VolcServerFrame.ServerError
        assertEquals(45000010, parsed.errorCode)
        assertEquals("Invalid X-Api-Key", parsed.message)
    }
}
