// Sparse.kt — Android sparse image reader (simg2img equivalent).
// Format (AOSP sparse_format.h):
//
//   header (28 bytes): magic u32 0xED26FF3A, major u16, minor u16,
//     file_hdr_sz u16, chunk_hdr_sz u16, blk_sz u32, total_blks u32,
//     total_chunks u32, image_checksum u32.
//   chunk header (12 bytes): chunk_type u16, reserved u16,
//     chunk_sz u32 (in blocks), total_sz u32 (bytes, incl. header).
//   chunk types: RAW 0xCAC1 (chunk_sz*blk_sz data bytes),
//     FILL 0xCAC2 (one u32 fill value), DONT_CARE 0xCAC3 (no data,
//     expands to zeros), CRC32 0xCAC4 (one u32, CRC of the expanded
//     data with DONT_CARE counted as zeros).
//
// Everything streams; a multi-GB sparse partition never sits in RAM.
package com.cronch.sunextract

import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32

object Sparse {

    const val MAGIC = 0xED26FF3AL

    private const val CHUNK_RAW = 0xCAC1
    private const val CHUNK_FILL = 0xCAC2
    private const val CHUNK_DONT_CARE = 0xCAC3
    private const val CHUNK_CRC32 = 0xCAC4

    class SparseException(message: String) : Exception(message)

    data class Result(
        val bytesWritten: Long,
        val crcOk: Boolean?, // null = no checksum present to check
    )

    fun isSparseHead(first4: ByteArray): Boolean =
        first4.size >= 4 &&
            first4[0] == 0x3a.toByte() && first4[1] == 0xff.toByte() &&
            first4[2] == 0x26.toByte() && first4[3] == 0xed.toByte()

    private fun u16le(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun u32le(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or
            ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or
            ((b[off + 3].toLong() and 0xFF) shl 24)

    private fun readExact(input: InputStream, buf: ByteArray, len: Int, what: String) {
        var got = 0
        while (got < len) {
            val n = input.read(buf, got, len - got)
            if (n < 0) throw SparseException("sparse image truncated reading $what ($got/$len bytes)")
            got += n
        }
    }

    /**
     * Expand the sparse image on [input] into [out]. [onProgress]
     * receives input bytes consumed so far. CRC mismatches are
     * reported in the result, not thrown — the data is still written
     * (same call simg2img makes without -v).
     */
    fun unsparse(
        input: InputStream,
        out: OutputStream,
        onLog: (String) -> Unit,
        onProgress: (Long) -> Unit = {},
    ): Result {
        val header = ByteArray(28)
        readExact(input, header, 28, "header")
        var consumed = 28L
        if (u32le(header, 0) != MAGIC) {
            throw SparseException("not a sparse image (bad magic 0x${u32le(header, 0).toString(16)})")
        }
        val major = u16le(header, 4)
        val minor = u16le(header, 6)
        val fileHdrSz = u16le(header, 8)
        val chunkHdrSz = u16le(header, 10)
        val blkSz = u32le(header, 12)
        val totalBlks = u32le(header, 16)
        val totalChunks = u32le(header, 20)
        val imageChecksum = u32le(header, 24)
        if (major != 1) throw SparseException("unsupported sparse version $major.$minor")
        if (blkSz == 0L || blkSz > 1024 * 1024) throw SparseException("sparse block size $blkSz is not sane")
        if (fileHdrSz < 28 || chunkHdrSz < 12) {
            throw SparseException("sparse header sizes not sane (file=$fileHdrSz chunk=$chunkHdrSz)")
        }
        onLog(
            "sparse: v$major.$minor blk=$blkSz blocks=$totalBlks chunks=$totalChunks " +
                "raw size=${blkSz * totalBlks} bytes"
        )
        // Skip any extra header bytes beyond the 28 we know.
        if (fileHdrSz > 28) {
            skipExact(input, (fileHdrSz - 28).toLong(), "extra header")
            consumed += fileHdrSz - 28
        }

        val crc = CRC32()
        val buf = ByteArray(65536)
        var written = 0L
        var crcChecked: Boolean? = null

        fun writeZeros(count: Long) {
            var remaining = count
            val zeros = ByteArray(65536)
            while (remaining > 0) {
                val n = minOf(zeros.size.toLong(), remaining).toInt()
                out.write(zeros, 0, n)
                crc.update(zeros, 0, n)
                written += n
                remaining -= n
            }
        }

        fun writeFill(value: Long, count: Long) {
            val fill = ByteArray(65536)
            var i = 0
            while (i < fill.size) {
                fill[i] = value.toByte()
                fill[i + 1] = (value ushr 8).toByte()
                fill[i + 2] = (value ushr 16).toByte()
                fill[i + 3] = (value ushr 24).toByte()
                i += 4
            }
            var remaining = count
            while (remaining > 0) {
                val n = minOf(fill.size.toLong(), remaining).toInt()
                out.write(fill, 0, n)
                crc.update(fill, 0, n)
                written += n
                remaining -= n
            }
        }

        var chunkIdx = 0L
        while (chunkIdx < totalChunks) {
            val ch = ByteArray(chunkHdrSz)
            readExact(input, ch, chunkHdrSz, "chunk header $chunkIdx")
            consumed += chunkHdrSz
            val type = u16le(ch, 0)
            val chunkSz = u32le(ch, 4)   // blocks
            val totalSz = u32le(ch, 8)   // bytes incl. header
            if (totalSz < chunkHdrSz) {
                throw SparseException("sparse chunk $chunkIdx total_sz $totalSz smaller than header")
            }
            val dataBytes = totalSz - chunkHdrSz
            when (type) {
                CHUNK_RAW -> {
                    val expect = chunkSz * blkSz
                    if (dataBytes != expect) {
                        throw SparseException(
                            "sparse RAW chunk $chunkIdx: data $dataBytes bytes, expected $expect"
                        )
                    }
                    var remaining = expect
                    while (remaining > 0) {
                        val want = minOf(buf.size.toLong(), remaining).toInt()
                        readExact(input, buf, want, "RAW chunk $chunkIdx data")
                        out.write(buf, 0, want)
                        crc.update(buf, 0, want)
                        written += want
                        consumed += want
                        remaining -= want
                        onProgress(consumed)
                    }
                }
                CHUNK_FILL -> {
                    if (dataBytes < 4) throw SparseException("sparse FILL chunk $chunkIdx too short")
                    val fb = ByteArray(4)
                    readExact(input, fb, 4, "FILL chunk $chunkIdx value")
                    consumed += 4
                    if (dataBytes > 4) {
                        skipExact(input, dataBytes - 4, "FILL chunk padding")
                        consumed += dataBytes - 4
                    }
                    writeFill(u32le(fb, 0), chunkSz * blkSz)
                    onProgress(consumed)
                }
                CHUNK_DONT_CARE -> {
                    if (dataBytes > 0) {
                        skipExact(input, dataBytes, "DONT_CARE chunk data")
                        consumed += dataBytes
                    }
                    writeZeros(chunkSz * blkSz)
                    onProgress(consumed)
                }
                CHUNK_CRC32 -> {
                    if (dataBytes < 4) throw SparseException("sparse CRC32 chunk $chunkIdx too short")
                    val cb = ByteArray(4)
                    readExact(input, cb, 4, "CRC32 chunk $chunkIdx value")
                    consumed += 4
                    if (dataBytes > 4) {
                        skipExact(input, dataBytes - 4, "CRC32 chunk padding")
                        consumed += dataBytes - 4
                    }
                    val expected = u32le(cb, 0)
                    val actual = crc.value
                    crcChecked = expected == actual
                    onLog(
                        "sparse CRC32 chunk: expected 0x${expected.toString(16)} " +
                            "got 0x${actual.toString(16)} ${if (crcChecked == true) "OK" else "MISMATCH"}"
                    )
                    onProgress(consumed)
                }
                else -> throw SparseException(
                    "sparse chunk $chunkIdx: unknown type 0x${type.toString(16)}"
                )
            }
            chunkIdx++
        }

        if (imageChecksum != 0L) {
            val actual = crc.value
            val ok = imageChecksum == actual
            if (crcChecked == null) crcChecked = ok
            onLog(
                "sparse image checksum: expected 0x${imageChecksum.toString(16)} " +
                    "got 0x${actual.toString(16)} ${if (ok) "OK" else "MISMATCH"}"
            )
        }
        val expectedTotal = blkSz * totalBlks
        if (written != expectedTotal) {
            onLog("sparse: wrote $written bytes, header promised $expectedTotal — image may be short")
        }
        return Result(written, crcChecked)
    }

    private fun skipExact(input: InputStream, count: Long, what: String) {
        var remaining = count
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) throw SparseException("sparse image truncated skipping $what")
            remaining -= n
        }
    }
}
