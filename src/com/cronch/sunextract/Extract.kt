// Extract.kt — one logical file out of the image, streamed.
//
// Pipeline per group: entry streams (RC6-decrypted when needed)
// concatenated -> add32 tap (V-checksum input) -> sparse peek ->
// unsparse or straight copy -> SHA-256 tap -> output. The add32
// covers the bytes as stored in the package (what the V-file was
// computed over); the SHA-256 covers the bytes actually written
// (raw, after unsparsing). Nothing is loaded whole into RAM.
package com.cronch.sunextract

import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.io.SequenceInputStream
import java.security.MessageDigest
import java.util.Collections

object Extractor {

    data class FileResult(
        val bytesWritten: Long,
        val sha256: String,
        val add32: Long,
        val wasSparse: Boolean,
        val sparseCrcOk: Boolean?, // null = not sparse, or no CRC present
    )

    /** Counts bytes passing through and feeds them to an Add32. */
    private class TapInputStream(inner: InputStream) : FilterInputStream(inner) {
        val add32 = ImageWty.Add32()
        var count = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) {
                add32.update(byteArrayOf(b.toByte()), 0, 1)
                count++
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                add32.update(b, off, n)
                count += n
            }
            return n
        }
    }

    private class ShaOutputStream(inner: OutputStream) : FilterOutputStream(inner) {
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256")
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            digest.update(b.toByte())
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            digest.update(b, off, len)
            count += len
        }
    }

    /**
     * Extract [group] from [source]/[image] into [out].
     * [onProgress] receives input bytes consumed (0..group total).
     * Throws on a bad range / truncated sparse data; the caller
     * reports the failure and moves on to the next file.
     */
    fun extractGroup(
        source: ByteSource,
        image: ImageWty.Image,
        group: ImageWty.Group,
        out: OutputStream,
        onLog: (String) -> Unit,
        onProgress: (Long) -> Unit = {},
    ): FileResult {
        val streams = group.entries.map { ImageWty.openEntryStream(source, image, it) }
        val concat: InputStream = if (streams.size == 1) {
            streams[0]
        } else {
            SequenceInputStream(Collections.enumeration(streams))
        }
        val tap = TapInputStream(concat)
        val pushback = PushbackInputStream(tap, 4)
        val shaOut = ShaOutputStream(out)

        // Peek the first 4 bytes: sparse partitions unsparse to raw.
        val head = ByteArray(4)
        var headGot = 0
        while (headGot < 4) {
            val n = pushback.read(head, headGot, 4 - headGot)
            if (n < 0) break
            headGot += n
        }
        if (headGot > 0) pushback.unread(head, 0, headGot)
        val isSparse = headGot == 4 && Sparse.isSparseHead(head)

        var sparseCrcOk: Boolean? = null
        if (isSparse) {
            onLog("${group.filename}: Android sparse image — unsparsing to raw")
            val res = Sparse.unsparse(pushback, shaOut, onLog) { onProgress(it) }
            sparseCrcOk = res.crcOk
        } else {
            val buf = ByteArray(65536)
            while (true) {
                val n = pushback.read(buf, 0, buf.size)
                if (n < 0) break
                shaOut.write(buf, 0, n)
                onProgress(tap.count)
            }
        }
        shaOut.flush()
        val sha = shaOut.digest.digest().joinToString("") { "%02x".format(it) }
        return FileResult(
            bytesWritten = shaOut.count,
            sha256 = sha,
            add32 = tap.add32.value(),
            wasSparse = isSparse,
            sparseCrcOk = sparseCrcOk,
        )
    }
}
