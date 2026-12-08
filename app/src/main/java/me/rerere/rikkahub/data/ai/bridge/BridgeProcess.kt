package me.rerere.rikkahub.data.ai.bridge

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Bounded LF framing; invalid UTF-8 and truncated frames fail the session. */
internal class BridgeFraming(private val input: InputStream, private val output: OutputStream) {
    fun read(): JsonObject? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next == -1) {
                check(bytes.size() == 0) { "Bridge frame ended before its newline" }
                return null
            }
            check(bytes.size() < BRIDGE_FRAME_BYTES - 1) { "Bridge frame exceeds 16 MiB" }
            if (next == 10) break
            bytes.write(next)
        }
        val text = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        return BridgeJson.parseToJsonElement(text) as? JsonObject ?: error("Bridge frame must be an object")
    }

    @Synchronized
    fun write(frame: JsonObject) {
        val bytes = frame.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size < BRIDGE_FRAME_BYTES) { "Bridge frame exceeds 16 MiB" }
        output.write(bytes)
        output.write(10)
        output.flush()
    }
}

/**
 * The two directions a session needs.
 *
 * The bridge process is one implementation and a scripted fake is the other, which is how
 * the turn-correlation rules are tested without a native binary in the test runtime.
 */
internal interface BridgeTransport : Closeable {
    suspend fun read(): JsonObject?
    suspend fun write(frame: JsonObject)
}

internal class BridgeProcess private constructor(private val process: Process) : BridgeTransport {
    private val framing = BridgeFraming(process.inputStream.buffered(), process.outputStream.buffered())

    override suspend fun read(): JsonObject? = withContext(Dispatchers.IO) { framing.read() }
    override suspend fun write(frame: JsonObject) = withContext(Dispatchers.IO) { framing.write(frame) }

    override fun close() {
        runCatching { process.outputStream.close() }
        process.destroy()
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        if (process.isAlive) process.destroyForcibly()
    }

    companion object {
        suspend fun start(context: Context): BridgeProcess = withContext(Dispatchers.IO) {
            val binary = File(context.applicationInfo.nativeLibraryDir, "liblll_agent_bridge.so")
            check(binary.isFile && binary.canExecute()) { "LLL-Agent bridge is missing from this APK" }
            val builder = ProcessBuilder(binary.absolutePath, "bridge")
                .directory(context.filesDir)
                // Stderr must never share the framed stdout or retain arbitrary tool data.
                .redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
            // The bridge uses reverse RPC and receives no provider credentials.
            builder.environment().keys.toList().filter {
                val key = it.uppercase()
                key.contains("TOKEN") || key.contains("SECRET") || key.contains("PASSWORD") ||
                    key.endsWith("API_KEY") || key.endsWith("PROXY")
            }.forEach { builder.environment().remove(it) }
            BridgeProcess(builder.start())
        }
    }
}
