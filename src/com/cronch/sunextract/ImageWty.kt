// ImageWty.kt — parser + streaming extractor for Allwinner
// LiveSuit / PhoenixSuit firmware packages (the ".img" files
// PhoenixSuit flashes). Adapted from SunFlasher's ImageWty.kt;
// format facts from the open-source awimage and imagewty-tool
// implementations:
//
//   [global header 1024 bytes][file header x N, 1024 bytes each]
//   [file data ...]
//
// Global header: magic "IMAGEWTY", then u32 LE fields. Two layouts:
//   v1 (header_version 0x100): num_files at offset 56.
//   v3 (header_version 0x300 / 0x400 / 0x403): file_header_length at
//      offset 32, num_files at offset 60.
// File headers start at offset 1024, each file_header_length bytes.
//   v3 file header: filename_length @0, header_size @4,
//      maintype[8] @8, subtype[16] @16, unknown0 @32,
//      filename[256] @36, stored_length @292, pad1 @296,
//      original_length @300, pad2 @304, offset @308.
//   v1 file header: filename_length @0, header_size @4,
//      maintype[8] @8, subtype[16] @16, unknown @32,
//      stored_length @36, original_length @40, offset @44,
//      unknown @48, filename[256] @52.
// File data sits at the absolute `offset`; extraction copies
// original_length bytes (stored_length is the padded slot size).
//
// Old LiveSuit-era images are RC6-encrypted: if the magic is not
// readable, the first 1024 bytes decrypt with a fixed key ending in
// 'i', the file headers with a key ending in 'm', and each file's
// stored bytes with a key ending in 'g' (32-byte keys, the rest of
// the key bytes are 0x00 / 0x01 / 0x02). PhoenixSuit-era images
// (A31+, incl. A133) are plaintext. A second Twofish layer exists on
// some encrypted non-.fex files in the oldest images; it is NOT
// implemented here (the reference awimage ships it disabled too).
//
// Checksums: packages carry "V<name>" files next to data files; a
// V-file holds one u32 LE = the add32 checksum (sum of LE u32 words
// over the original bytes, zero-padded to a multiple of 4) of the
// data file it follows.
//
// Split files: a big file can be stored as several consecutive
// entries with the same filename; extraction concatenates them in
// order into one output file.
package com.cronch.sunextract

import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/** Random-access byte source the parser reads from. Lets the app
 *  parse a 1 GB SAF-picked image in place (no cache copy) while
 *  tests read plain files. */
interface ByteSource {
    val length: Long

    /** Read up to [len] bytes at [offset] into [buf] at [bufOff].
     *  Returns the number of bytes read (short only at EOF). */
    fun readAt(offset: Long, buf: ByteArray, bufOff: Int, len: Int): Int

    fun close()
}

class FileByteSource(file: File) : ByteSource {
    private val raf = RandomAccessFile(file, "r")
    override val length: Long = raf.length()

    override fun readAt(offset: Long, buf: ByteArray, bufOff: Int, len: Int): Int {
        if (offset >= length) return 0
        raf.seek(offset)
        var got = 0
        while (got < len) {
            val n = raf.read(buf, bufOff + got, len - got)
            if (n < 0) break
            got += n
        }
        return got
    }

    override fun close() = raf.close()
}

/** InputStream over a byte range of a [ByteSource]. */
class SourceInputStream(
    private val source: ByteSource,
    private val start: Long,
    private val rangeLength: Long,
) : InputStream() {
    private var pos = 0L
    private val one = ByteArray(1)

    override fun read(): Int {
        val n = read(one, 0, 1)
        return if (n < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val remaining = rangeLength - pos
        if (remaining <= 0) return -1
        val want = minOf(len.toLong(), remaining).toInt()
        val n = source.readAt(start + pos, b, off, want)
        if (n <= 0) return -1
        pos += n
        return n
    }
}

object ImageWty {

    const val MAGIC = "IMAGEWTY"
    private const val GLOBAL_HEADER_SIZE = 1024
    private const val DEFAULT_FILE_HEADER_LEN = 1024
    private const val CHUNK = 65536 // multiple of 16 (RC6 block size)

    data class Entry(
        val index: Int,
        val filename: String,
        val maintype: String,
        val subtype: String,
        val storedLength: Long,
        val originalLength: Long,
        val offset: Long,
    )

    data class Image(
        val headerVersion: Int,
        val headerSize: Long,
        val baseRam: Long,
        val formatVersion: Long,
        val totalImageSize: Long,
        val fileHeaderLength: Int,
        val usbProductId: Long,
        val usbVendorId: Long,
        val hardwareId: Long,
        val firmwareId: Long,
        val encrypted: Boolean,
        val entries: List<Entry>,
    )

    /** A logical file: one entry, or a run of consecutive entries
     *  sharing a filename (a split file, concatenated on extract). */
    data class Group(
        val filename: String,
        val entries: List<Entry>,
    ) {
        val totalOriginal: Long get() = entries.sumOf { it.originalLength }
        val maintype: String get() = entries.first().maintype
        val subtype: String get() = entries.first().subtype
        val isSplit: Boolean get() = entries.size > 1
    }

    private fun u32le(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or
            ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or
            ((b[off + 3].toLong() and 0xFF) shl 24)

    private fun cstr(b: ByteArray, off: Int, len: Int): String {
        var end = off
        val limit = minOf(off + len, b.size)
        while (end < limit && b[end] != 0.toByte()) end++
        return String(b, off, end - off, Charsets.US_ASCII).trim()
    }

    private fun rc6Key(fill: Int, last: Char): ByteArray {
        val key = ByteArray(32) { fill.toByte() }
        key[31] = last.code.toByte()
        return key
    }

    private fun readFullyAt(source: ByteSource, offset: Long, buf: ByteArray, len: Int) {
        var got = 0
        while (got < len) {
            val n = source.readAt(offset + got, buf, got, len - got)
            require(n > 0) { "short read at 0x${(offset + got).toString(16)}: wanted $len bytes, got $got" }
            got += n
        }
    }

    /** True when the source starts with the IMAGEWTY magic (plain or
     *  after RC6-decrypting the first block region). */
    fun looksLikeImageWty(source: ByteSource): Boolean {
        if (source.length < GLOBAL_HEADER_SIZE) return false
        val head = ByteArray(1024)
        if (source.readAt(0, head, 0, 1024) < 1024) return false
        if (String(head, 0, 8, Charsets.US_ASCII) == MAGIC) return true
        val copy = head.copyOf()
        Rc6.decryptInPlace(rc6Key(0x00, 'i'), copy, 0, 1024)
        return String(copy, 0, 8, Charsets.US_ASCII) == MAGIC
    }

    /** True when the bytes at [offset] start an Android sparse image. */
    fun looksLikeSparseAt(source: ByteSource, offset: Long): Boolean {
        val head = ByteArray(4)
        if (source.readAt(offset, head, 0, 4) < 4) return false
        return Sparse.isSparseHead(head)
    }

    /**
     * Parse [source]. Returns the image, or throws
     * IllegalArgumentException with a plain-words reason. Every step
     * is logged through [onLog]. For encrypted images the header
     * regions are decrypted in memory only — the source is never
     * modified; extraction decrypts file contents on the fly.
     */
    fun parse(source: ByteSource, onLog: (String) -> Unit): Image {
        val size = source.length
        require(size >= GLOBAL_HEADER_SIZE) { "file too small ($size bytes) — not an IMAGEWTY package" }
        val global = ByteArray(GLOBAL_HEADER_SIZE)
        readFullyAt(source, 0, global, GLOBAL_HEADER_SIZE)
        var encrypted = false
        if (String(global, 0, 8, Charsets.US_ASCII) != MAGIC) {
            Rc6.decryptInPlace(rc6Key(0x00, 'i'), global, 0, GLOBAL_HEADER_SIZE)
            require(String(global, 0, 8, Charsets.US_ASCII) == MAGIC) {
                "no IMAGEWTY magic (plain or RC6-decrypted) — not a LiveSuit/PhoenixSuit package"
            }
            encrypted = true
            onLog("IMAGEWTY: RC6-encrypted image (LiveSuit-era), decrypting headers in memory")
        }
        val headerVersion = u32le(global, 8).toInt()
        val headerSize = u32le(global, 12)
        val baseRam = u32le(global, 16)
        val formatVersion = u32le(global, 20)
        val totalImageSize = u32le(global, 24)
        val isV1 = headerVersion == 0x100
        val fileHeaderLength: Int
        val usbProductId: Long
        val usbVendorId: Long
        val hardwareId: Long
        val firmwareId: Long
        val numFiles: Int
        if (isV1) {
            fileHeaderLength = DEFAULT_FILE_HEADER_LEN
            usbProductId = u32le(global, 32)
            usbVendorId = u32le(global, 36)
            hardwareId = u32le(global, 40)
            firmwareId = u32le(global, 44)
            numFiles = u32le(global, 56).toInt()
        } else {
            val fhl = u32le(global, 32).toInt()
            fileHeaderLength = if (fhl in 312..65536) fhl else DEFAULT_FILE_HEADER_LEN
            usbProductId = u32le(global, 36)
            usbVendorId = u32le(global, 40)
            hardwareId = u32le(global, 44)
            firmwareId = u32le(global, 48)
            numFiles = u32le(global, 60).toInt()
        }
        onLog(
            "IMAGEWTY: header_version=0x${headerVersion.toString(16)} files=$numFiles " +
                "file_header_len=$fileHeaderLength image_size=$totalImageSize " +
                "usb=${usbVendorId.toString(16)}:${usbProductId.toString(16)} " +
                "hw=0x${hardwareId.toString(16)} fw=0x${firmwareId.toString(16)} encrypted=$encrypted"
        )
        require(numFiles in 1..10000) { "file count $numFiles is not sane — header is corrupt or a newer format" }
        val tableBytes = numFiles.toLong() * fileHeaderLength
        require(GLOBAL_HEADER_SIZE + tableBytes <= size) {
            "file header table ($tableBytes bytes) runs past the end of the file ($size bytes)"
        }
        val table = ByteArray(tableBytes.toInt())
        readFullyAt(source, GLOBAL_HEADER_SIZE.toLong(), table, table.size)
        if (encrypted) {
            Rc6.decryptInPlace(rc6Key(0x01, 'm'), table, 0, table.size)
        }
        val entries = ArrayList<Entry>(numFiles)
        for (i in 0 until numFiles) {
            val base = i * fileHeaderLength
            val maintype = cstr(table, base + 8, 8)
            val subtype = cstr(table, base + 16, 16)
            val filename: String
            val stored: Long
            val original: Long
            val offset: Long
            if (isV1) {
                stored = u32le(table, base + 36)
                original = u32le(table, base + 40)
                offset = u32le(table, base + 44)
                filename = cstr(table, base + 52, 256)
            } else {
                filename = cstr(table, base + 36, 256)
                stored = u32le(table, base + 292)
                original = u32le(table, base + 300)
                offset = u32le(table, base + 308)
            }
            entries += Entry(i, filename, maintype, subtype, stored, original, offset)
            onLog("  [$i] $filename  type=$maintype/$subtype  size=$original stored=$stored @0x${offset.toString(16)}")
        }
        return Image(
            headerVersion = headerVersion,
            headerSize = headerSize,
            baseRam = baseRam,
            formatVersion = formatVersion,
            totalImageSize = totalImageSize,
            fileHeaderLength = fileHeaderLength,
            usbProductId = usbProductId,
            usbVendorId = usbVendorId,
            hardwareId = hardwareId,
            firmwareId = firmwareId,
            encrypted = encrypted,
            entries = entries,
        )
    }

    /** Group entries into logical files: a maximal run of
     *  consecutive entries with the same filename is one split file. */
    fun groupEntries(entries: List<Entry>): List<Group> {
        val groups = ArrayList<Group>()
        for (entry in entries) {
            val last = groups.lastOrNull()
            if (last != null && last.filename == entry.filename) {
                groups[groups.lastIndex] = Group(last.filename, last.entries + entry)
            } else {
                groups += Group(entry.filename, listOf(entry))
            }
        }
        return groups
    }

    /**
     * Pair V-checksum files with the data they verify. A "V<name>"
     * group pairs with the group immediately before it when that
     * group's filename is "<name>". Returns a map from the data
     * group's first entry index to the expected add32 checksum.
     * Unpaired V files are logged, not fatal.
     */
    fun pairChecksums(
        source: ByteSource,
        image: Image,
        groups: List<Group>,
        onLog: (String) -> Unit,
    ): Map<Int, Long> {
        val out = HashMap<Int, Long>()
        for (gi in groups.indices) {
            val g = groups[gi]
            val name = g.filename
            if (name.length < 2 || !name.startsWith("V")) continue
            val base = name.substring(1)
            val prev = groups.getOrNull(gi - 1)
            if (prev == null || prev.filename != base) {
                onLog("checksum file $name has no matching data file before it — ignored")
                continue
            }
            val vEntry = g.entries.first()
            if (vEntry.originalLength < 4) {
                onLog("checksum file $name too short (${vEntry.originalLength} bytes) — ignored")
                continue
            }
            try {
                val bytes = readEntryPrefix(source, image, vEntry, 4)
                out[prev.entries.first().index] = u32le(bytes, 0)
                onLog("checksum: $name -> ${prev.filename} expects add32 0x${u32le(bytes, 0).toString(16)}")
            } catch (e: Exception) {
                onLog("checksum file $name unreadable: ${e.message} — ignored")
            }
        }
        return out
    }

    /** Read the first [count] original bytes of an entry (decrypted
     *  when the image is encrypted). */
    fun readEntryPrefix(source: ByteSource, image: Image, entry: Entry, count: Int): ByteArray {
        val want = minOf(count.toLong(), entry.originalLength).toInt()
        val buf = ByteArray(want)
        openEntryStream(source, image, entry).use { input ->
            var got = 0
            while (got < want) {
                val n = input.read(buf, got, want - got)
                require(n > 0) { "${entry.filename}: short read (${got}/$want)" }
                got += n
            }
        }
        return buf
    }

    /**
     * Stream over an entry's original bytes. For encrypted images
     * the stored slot is decrypted chunkwise (RC6 is blockwise ECB,
     * so chunked decryption matches whole-slot decryption); nothing
     * is loaded whole into RAM.
     */
    fun openEntryStream(source: ByteSource, image: Image, entry: Entry): InputStream {
        val size = source.length
        require(entry.offset >= 0 && entry.offset + entry.storedLength <= size) {
            "${entry.filename}: data range 0x${entry.offset.toString(16)}+${entry.storedLength} " +
                "runs past the end of the image ($size bytes)"
        }
        require(entry.originalLength <= entry.storedLength) {
            "${entry.filename}: original_length ${entry.originalLength} > stored_length ${entry.storedLength}"
        }
        val raw = SourceInputStream(source, entry.offset, entry.storedLength)
        val plain: InputStream = if (!image.encrypted) raw else Rc6DecryptStream(raw, rc6Key(0x02, 'g'))
        return BoundedInputStream(plain, entry.originalLength)
    }

    /** Safe flat file name for a group (no paths, no surprises). */
    fun safeName(group: Group): String {
        var name = group.filename.substringAfterLast('/').substringAfterLast('\\')
        name = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (name.isBlank() || name == "." || name == "..") {
            name = "entry_${group.entries.first().index}.bin"
        }
        return name
    }

    /** Output file names for [groups], disambiguating duplicates
     *  with __2, __3, ... before the extension. */
    fun outputNames(groups: List<Group>): List<String> {
        val used = HashSet<String>()
        return groups.map { g ->
            val base = safeName(g)
            if (used.add(base)) {
                base
            } else {
                val dot = base.lastIndexOf('.')
                var n = 2
                var candidate: String
                do {
                    candidate = if (dot > 0) {
                        base.substring(0, dot) + "__" + n + base.substring(dot)
                    } else {
                        base + "__" + n
                    }
                    n++
                } while (!used.add(candidate))
                candidate
            }
        }
    }

    /** Streaming add32 checksum: sum of LE u32 words, the final
     *  partial word zero-padded. Matches the V-file checksums. */
    class Add32 {
        private var sum = 0L
        private var pending = 0L
        private var pendingBytes = 0

        fun update(buf: ByteArray, off: Int, len: Int) {
            var i = off
            val end = off + len
            while (i < end) {
                pending = pending or ((buf[i].toLong() and 0xFF) shl (8 * pendingBytes))
                pendingBytes++
                i++
                if (pendingBytes == 4) {
                    sum = (sum + pending) and 0xFFFFFFFFL
                    pending = 0
                    pendingBytes = 0
                }
            }
        }

        fun value(): Long = (sum + pending) and 0xFFFFFFFFL
    }
}

/** Serves at most [limit] bytes from [inner]. */
class BoundedInputStream(private val inner: InputStream, private val limit: Long) : InputStream() {
    private var served = 0L
    private val one = ByteArray(1)

    override fun read(): Int {
        val n = read(one, 0, 1)
        return if (n < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val remaining = limit - served
        if (remaining <= 0) return -1
        val n = inner.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (n > 0) served += n
        return n
    }

    override fun close() = inner.close()
}

/** RC6-ECB decrypting stream. Reads [inner] in block-multiple
 *  chunks, decrypts in place, serves the plaintext. A trailing
 *  partial block (< 16 bytes) passes through untouched, matching
 *  Rc6.decryptInPlace semantics. */
class Rc6DecryptStream(private val inner: InputStream, key: ByteArray) : InputStream() {
    private val subkeys = Rc6.expandKey(key)
    private val chunk = ByteArray(65536)
    private var chunkLen = 0
    private var chunkPos = 0
    private var eof = false
    private val one = ByteArray(1)

    private fun fill() {
        if (eof) {
            chunkLen = 0
            chunkPos = 0
            return
        }
        var got = 0
        while (got < chunk.size) {
            val n = inner.read(chunk, got, chunk.size - got)
            if (n < 0) break
            got += n
        }
        if (got == 0) {
            eof = true
            chunkLen = 0
            chunkPos = 0
            return
        }
        val whole = got and 15.inv()
        var off = 0
        while (off < whole) {
            Rc6.decryptBlock(subkeys, chunk, off)
            off += 16
        }
        chunkLen = got
        chunkPos = 0
        if (got < chunk.size) eof = true
    }

    override fun read(): Int {
        val n = read(one, 0, 1)
        return if (n < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (chunkPos >= chunkLen) {
            fill()
            if (chunkLen == 0) return -1
        }
        val n = minOf(len, chunkLen - chunkPos)
        System.arraycopy(chunk, chunkPos, b, off, n)
        chunkPos += n
        return n
    }

    override fun close() = inner.close()
}
