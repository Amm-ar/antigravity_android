package com.antigravity.android.core.vnc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Socket

/**
 * Decoded framebuffer snapshot from an RFB/VNC server.
 */
data class RfbFramebuffer(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
)

/**
 * Minimal pure-Kotlin RFB 3.8 (VNC) client supporting:
 * - No-authentication (`SecurityType = 1`, matching `Xvnc -SecurityTypes None`)
 * - Raw encoding (`Encoding = 0`) 32-bpp RGBX framebuffer updates
 * - Pointer and key events
 */
class RfbClient(
    private val host: String = "127.0.0.1",
    private val port: Int = 5901,
) {
    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    var width: Int = 0
        private set
    var height: Int = 0
        private set
    var desktopName: String = ""
        private set

    private var framebuffer: IntArray = IntArray(0)

    val isConnected: Boolean
        get() = socket?.isConnected == true && socket?.isClosed == false

    suspend fun connect(shared: Boolean = true): Result<RfbFramebuffer> = withContext(Dispatchers.IO) {
        runCatching {
            val s = Socket(host, port).apply { tcpNoDelay = true }
            socket = s
            val inp = DataInputStream(s.getInputStream())
            val out = DataOutputStream(s.getOutputStream())
            input = inp
            output = out

            // 1. ProtocolVersion handshake
            val serverVersion = ByteArray(12)
            inp.readFully(serverVersion)
            out.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
            out.flush()

            // 2. Security negotiation (expect None = 1)
            val numTypes = inp.readUnsignedByte()
            if (numTypes == 0) {
                val reasonLen = inp.readInt()
                val reasonBytes = ByteArray(reasonLen)
                inp.readFully(reasonBytes)
                throw IOException("VNC server rejected connection: ${String(reasonBytes, Charsets.UTF_8)}")
            }
            val secTypes = ByteArray(numTypes)
            inp.readFully(secTypes)
            if (!secTypes.contains(1.toByte())) {
                throw IOException("VNC server does not allow SecurityType None (1)")
            }
            out.writeByte(1) // Select None
            out.flush()

            // 3. SecurityResult
            val secResult = inp.readInt()
            if (secResult != 0) {
                throw IOException("VNC security handshake failed with code $secResult")
            }

            // 4. ClientInit
            out.writeByte(if (shared) 1 else 0)
            out.flush()

            // 5. ServerInit
            width = inp.readUnsignedShort()
            height = inp.readUnsignedShort()
            inp.skipBytes(16) // Server pixel format (we override with SetPixelFormat below)
            val nameLen = inp.readInt()
            val nameBytes = ByteArray(nameLen)
            inp.readFully(nameBytes)
            desktopName = String(nameBytes, Charsets.UTF_8)

            framebuffer = IntArray(width * height)

            // 6. SetPixelFormat: 32bpp, depth 24, little-endian, true-color, RGB888
            out.writeByte(0) // message-type = SetPixelFormat
            out.write(ByteArray(3)) // padding
            out.writeByte(32) // bits-per-pixel
            out.writeByte(24) // depth
            out.writeByte(0) // big-endian-flag = false
            out.writeByte(1) // true-colour-flag = true
            out.writeShort(255) // red-max
            out.writeShort(255) // green-max
            out.writeShort(255) // blue-max
            out.writeByte(16) // red-shift
            out.writeByte(8) // green-shift
            out.writeByte(0) // blue-shift
            out.write(ByteArray(3)) // padding
            out.flush()

            // 7. SetEncodings: Raw (0)
            out.writeByte(2) // message-type = SetEncodings
            out.writeByte(0) // padding
            out.writeShort(1) // number-of-encodings
            out.writeInt(0) // Raw encoding
            out.flush()

            requestUpdate(incremental = false)
            RfbFramebuffer(width, height, framebuffer.copyOf())
        }
    }

    suspend fun requestUpdate(incremental: Boolean = true) = withContext(Dispatchers.IO) {
        val out = output ?: return@withContext
        out.writeByte(3) // FramebufferUpdateRequest
        out.writeByte(if (incremental) 1 else 0)
        out.writeShort(0) // x
        out.writeShort(0) // y
        out.writeShort(width)
        out.writeShort(height)
        out.flush()
    }

    /**
     * Reads the next server message. Returns an updated [RfbFramebuffer] on FramebufferUpdate (type 0).
     */
    suspend fun readNextFramebufferUpdate(): RfbFramebuffer? = withContext(Dispatchers.IO) {
        val inp = input ?: return@withContext null
        when (val msgType = inp.readUnsignedByte()) {
            0 -> { // FramebufferUpdate
                inp.readUnsignedByte() // padding
                val numRects = inp.readUnsignedShort()
                for (i in 0 until numRects) {
                    val x = inp.readUnsignedShort()
                    val y = inp.readUnsignedShort()
                    val w = inp.readUnsignedShort()
                    val h = inp.readUnsignedShort()
                    val encoding = inp.readInt()
                    if (encoding != 0) {
                        throw IOException("Unsupported RFB encoding: $encoding")
                    }
                    decodeRawRect(inp, x, y, w, h)
                }
                RfbFramebuffer(width, height, framebuffer.copyOf())
            }
            1 -> { // SetColourMapEntries
                inp.skipBytes(1)
                val count = inp.readUnsignedShort()
                inp.skipBytes(count * 6)
                null
            }
            2 -> null // Bell
            3 -> { // ServerCutText
                inp.skipBytes(3)
                val len = inp.readInt()
                inp.skipBytes(len)
                null
            }
            else -> throw IOException("Unknown RFB server message type: $msgType")
        }
    }

    internal fun decodeRawRect(inp: DataInputStream, x: Int, y: Int, w: Int, h: Int) {
        val rowBytes = ByteArray(w * 4)
        for (row in 0 until h) {
            inp.readFully(rowBytes)
            val dstY = y + row
            if (dstY !in 0 until height) continue
            for (col in 0 until w) {
                val dstX = x + col
                if (dstX !in 0 until width) continue
                val idx = col * 4
                val b = rowBytes[idx].toInt() and 0xFF
                val g = rowBytes[idx + 1].toInt() and 0xFF
                val r = rowBytes[idx + 2].toInt() and 0xFF
                framebuffer[dstY * width + dstX] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    suspend fun sendPointerEvent(x: Int, y: Int, buttonMask: Int = 0) = withContext(Dispatchers.IO) {
        val out = output ?: return@withContext
        out.writeByte(5) // PointerEvent
        out.writeByte(buttonMask)
        out.writeShort(x.coerceIn(0, (width - 1).coerceAtLeast(0)))
        out.writeShort(y.coerceIn(0, (height - 1).coerceAtLeast(0)))
        out.flush()
    }

    suspend fun sendKeyEvent(keysym: Int, pressed: Boolean) = withContext(Dispatchers.IO) {
        val out = output ?: return@withContext
        out.writeByte(4) // KeyEvent
        out.writeByte(if (pressed) 1 else 0)
        out.writeShort(0) // padding
        out.writeInt(keysym)
        out.flush()
    }

    fun disconnect() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
    }
}
