package com.wmt.app.data.remote

import okhttp3.MediaType
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer

/**
 * Wraps a request body and reports the bytes as they are written, for the upload
 * progress on a pending chat message. Keeps the wrapped body's one-shot flag, so a
 * streamed file is still never buffered whole.
 */
class ProgressRequestBody(
    private val delegate: RequestBody,
    private val onBytesWritten: (Long) -> Unit,
) : RequestBody() {
    override fun contentType(): MediaType? = delegate.contentType()
    override fun contentLength(): Long = delegate.contentLength()
    override fun isOneShot(): Boolean = delegate.isOneShot()

    override fun writeTo(sink: BufferedSink) {
        val counting = object : ForwardingSink(sink) {
            override fun write(source: Buffer, byteCount: Long) {
                super.write(source, byteCount)
                onBytesWritten(byteCount)
            }
        }.buffer()
        delegate.writeTo(counting)
        counting.flush()
    }
}
