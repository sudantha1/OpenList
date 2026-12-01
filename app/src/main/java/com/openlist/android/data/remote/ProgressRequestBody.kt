package com.openlist.android.data.remote

import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream

class ProgressRequestBody(
    private val contentLengthBytes: Long,
    private val mimeType: String,
    private val openInputStream: () -> InputStream?,
    private val isCanceled: () -> Boolean,
    private val onProgress: (transferredBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit
) : RequestBody() {

    override fun contentType(): MediaType? =
        mimeType.toMediaTypeOrNull() ?: "application/octet-stream".toMediaTypeOrNull()

    override fun contentLength(): Long = if (contentLengthBytes >= 0L) contentLengthBytes else -1L

    override fun isOneShot(): Boolean = false

    override fun writeTo(sink: BufferedSink) {
        if (isCanceled()) throw IOException("Upload canceled")
        val input = openInputStream() ?: throw IOException("Unable to open local file stream")
        input.use { stream ->
            val buffer = ByteArray(BUFFER_SIZE)
            var totalWritten = 0L
            var windowBytes = 0L
            var lastEmitTimeMs = System.currentTimeMillis()
            var smoothedSpeed = 0L

            while (true) {
                if (isCanceled()) {
                    throw IOException("Upload canceled")
                }
                val readCount = stream.read(buffer)
                if (readCount == -1) break
                sink.write(buffer, 0, readCount)
                totalWritten += readCount
                windowBytes += readCount

                val now = System.currentTimeMillis()
                val elapsedMs = now - lastEmitTimeMs
                if (elapsedMs >= PROGRESS_EMIT_INTERVAL_MS) {
                    val instantSpeed = (windowBytes * 1000L) / elapsedMs.coerceAtLeast(1L)
                    smoothedSpeed = if (smoothedSpeed <= 0L) {
                        instantSpeed
                    } else {
                        (smoothedSpeed * 3L + instantSpeed * 7L) / 10L
                    }
                    onProgress(totalWritten, contentLengthBytes, smoothedSpeed)
                    lastEmitTimeMs = now
                    windowBytes = 0L
                }
            }
            sink.flush()
            onProgress(totalWritten, contentLengthBytes.coerceAtLeast(totalWritten), smoothedSpeed)
        }
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_EMIT_INTERVAL_MS = 500L
    }
}
