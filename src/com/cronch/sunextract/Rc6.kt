// Rc6.kt — RC6-32/20 block cipher (encrypt + decrypt, ECB over byte
// arrays). Written from the RC6 spec (Rivest et al.): 32-bit words,
// 20 rounds, key schedule with P32/Q32. Needed for old LiveSuit
// IMAGEWTY images, whose headers and file contents are RC6-encrypted
// with fixed 256-bit keys (see ImageWty.kt). PhoenixSuit-era images
// (A31 and newer, incl. A133) are plaintext and never touch this.
package com.cronch.sunextract

object Rc6 {

    private const val ROUNDS = 20
    private const val P32 = 0xB7E15163.toInt()
    private const val Q32 = 0x9E3779B9.toInt()

    private fun rotl(x: Int, n: Int): Int {
        val s = n and 31
        return (x shl s) or (x ushr (32 - s))
    }

    private fun rotr(x: Int, n: Int): Int {
        val s = n and 31
        return (x ushr s) or (x shl (32 - s))
    }

    /** Expand [key] into the 44 subkeys. Key is read little-endian. */
    fun expandKey(key: ByteArray): IntArray {
        val c = maxOf(1, (key.size + 3) / 4)
        val l = IntArray(c)
        for (i in key.indices) {
            l[i / 4] = l[i / 4] or ((key[i].toInt() and 0xFF) shl (8 * (i % 4)))
        }
        val t = 2 * ROUNDS + 4
        val s = IntArray(t)
        s[0] = P32
        for (i in 1 until t) s[i] = s[i - 1] + Q32
        var a = 0
        var b = 0
        var i = 0
        var j = 0
        val n = 3 * maxOf(t, c)
        repeat(n) {
            a = rotl(s[i] + a + b, 3)
            s[i] = a
            b = rotl(l[j] + a + b, a + b)
            l[j] = b
            i = (i + 1) % t
            j = (j + 1) % c
        }
        return s
    }

    private fun loadLe(data: ByteArray, off: Int): Int =
        (data[off].toInt() and 0xFF) or
            ((data[off + 1].toInt() and 0xFF) shl 8) or
            ((data[off + 2].toInt() and 0xFF) shl 16) or
            ((data[off + 3].toInt() and 0xFF) shl 24)

    private fun storeLe(data: ByteArray, off: Int, v: Int) {
        data[off] = v.toByte()
        data[off + 1] = (v ushr 8).toByte()
        data[off + 2] = (v ushr 16).toByte()
        data[off + 3] = (v ushr 24).toByte()
    }

    fun encryptBlock(s: IntArray, data: ByteArray, off: Int) {
        var a = loadLe(data, off)
        var b = loadLe(data, off + 4)
        var c = loadLe(data, off + 8)
        var d = loadLe(data, off + 12)
        b += s[0]
        d += s[1]
        for (i in 1..ROUNDS) {
            val t = rotl(b * (2 * b + 1), 5)
            val u = rotl(d * (2 * d + 1), 5)
            a = rotl(a xor t, u) + s[2 * i]
            c = rotl(c xor u, t) + s[2 * i + 1]
            val tmp = a; a = b; b = c; c = d; d = tmp
        }
        a += s[2 * ROUNDS + 2]
        c += s[2 * ROUNDS + 3]
        storeLe(data, off, a)
        storeLe(data, off + 4, b)
        storeLe(data, off + 8, c)
        storeLe(data, off + 12, d)
    }

    fun decryptBlock(s: IntArray, data: ByteArray, off: Int) {
        var a = loadLe(data, off)
        var b = loadLe(data, off + 4)
        var c = loadLe(data, off + 8)
        var d = loadLe(data, off + 12)
        c -= s[2 * ROUNDS + 3]
        a -= s[2 * ROUNDS + 2]
        for (i in ROUNDS downTo 1) {
            val tmp = d; d = c; c = b; b = a; a = tmp
            val u = rotl(d * (2 * d + 1), 5)
            val t = rotl(b * (2 * b + 1), 5)
            c = rotr(c - s[2 * i + 1], t) xor u
            a = rotr(a - s[2 * i], u) xor t
        }
        d -= s[1]
        b -= s[0]
        storeLe(data, off, a)
        storeLe(data, off + 4, b)
        storeLe(data, off + 8, c)
        storeLe(data, off + 12, d)
    }

    /** Encrypt [length] bytes of [data] starting at [offset], in place.
     *  Only whole 16-byte blocks are processed (IMAGEWTY regions are
     *  always block multiples). */
    fun encryptInPlace(key: ByteArray, data: ByteArray, offset: Int, length: Int) {
        val s = expandKey(key)
        var off = offset
        val end = offset + (length and 15.inv())
        while (off < end) {
            encryptBlock(s, data, off)
            off += 16
        }
    }

    /** Decrypt [length] bytes of [data] starting at [offset], in place. */
    fun decryptInPlace(key: ByteArray, data: ByteArray, offset: Int, length: Int) {
        val s = expandKey(key)
        var off = offset
        val end = offset + (length and 15.inv())
        while (off < end) {
            decryptBlock(s, data, off)
            off += 16
        }
    }
}
