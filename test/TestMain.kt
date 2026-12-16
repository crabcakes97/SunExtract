// TestMain.kt — JVM tests for SunExtract's pure-logic layers:
// RC6 (standard vector + roundtrips), ImageWty (imagewty-tool
// fixtures + synthesized plain-v3 / RC6-encrypted-v1 / split /
// corrupt images), V-checksum pairing + add32 verify, Sparse
// unsparse, and the Extractor pipeline end to end.
// Run: see test/run_tests.sh
package com.cronch.sunextract

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

private var failures = 0

private fun check(cond: Boolean, what: String) {
    if (cond) println("ok: $what") else {
        println("FAIL: $what")
        failures++
    }
}

private fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

// ---------- RC6 ----------

private fun testRc6() {
    // Standard vector: RC6-32/20/16, zero key, zero plaintext.
    val key = ByteArray(16)
    val block = ByteArray(16)
    val s = Rc6.expandKey(key)
    Rc6.encryptBlock(s, block, 0)
    check(hex(block) == "8fc3a53656b1f778c129df4e9848a41e", "RC6 zero vector encrypt")
    Rc6.decryptBlock(s, block, 0)
    check(block.all { it == 0.toByte() }, "RC6 zero vector decrypt")

    // Roundtrips with the three IMAGEWTY keys (256-bit).
    for ((fill, last) in listOf(0x00 to 'i', 0x01 to 'm', 0x02 to 'g')) {
        val k = ByteArray(32) { fill.toByte() }
        k[31] = last.code.toByte()
        val data = Random(42).nextBytes(4096)
        val copy = data.copyOf()
        Rc6.encryptInPlace(k, copy, 0, copy.size)
        check(!copy.contentEquals(data), "RC6 encrypt changes data (key '$last')")
        Rc6.decryptInPlace(k, copy, 0, copy.size)
        check(copy.contentEquals(data), "RC6 roundtrip (key '$last')")
    }
}

// ---------- helpers ----------

private fun extractGroupBytes(
    source: ByteSource,
    image: ImageWty.Image,
    group: ImageWty.Group,
): Pair<ByteArray, Extractor.FileResult> {
    val out = ByteArrayOutputStream()
    val res = Extractor.extractGroup(source, image, group, out, {})
    return out.toByteArray() to res
}

// ---------- ImageWty fixtures (imagewty-tool demos) ----------

private fun testFixtures(dir: File) {
    val expectedReadme = "IMAGEWTY synthetic demo. Not bootable; do not flash to a device.\n" +
        "Contains two editable demo.fex entries, their checksums, and an empty file.\n" +
        "All payloads were created for this project; no vendor firmware is included.\n"
    val payloadA = "IMAGEWTY demo payload A.\nEdit this text, then repack the dump.\n"
    val payloadB = "IMAGEWTY demo payload B.\nSame archive name, different content.\n"
    for (name in listOf("demo-v3.img", "demo-v4.img")) {
        val f = File(dir, name)
        val src = FileByteSource(f)
        check(ImageWty.looksLikeImageWty(src), "$name: looksLikeImageWty")
        val img = ImageWty.parse(src) {}
        check(img.entries.size == 6, "$name: 6 entries (got ${img.entries.size})")
        check(!img.encrypted, "$name: plaintext")
        val names = img.entries.map { it.filename }
        check(
            names == listOf("README.txt", "demo.fex", "Vdemo.fex", "demo.fex", "Vdemo.fex", "empty.fex"),
            "$name: entry names ($names)",
        )
        val groups = ImageWty.groupEntries(img.entries)
        check(groups.size == 6, "$name: 6 groups (same-name non-consecutive stay separate)")
        val outNames = ImageWty.outputNames(groups)
        check(
            outNames == listOf("README.txt", "demo.fex", "Vdemo.fex", "demo__2.fex", "Vdemo__2.fex", "empty.fex"),
            "$name: output names disambiguated ($outNames)",
        )
        val (readme, _) = extractGroupBytes(src, img, groups[0])
        check(String(readme, Charsets.US_ASCII) == expectedReadme, "$name: README payload")
        val (a, resA) = extractGroupBytes(src, img, groups[1])
        check(String(a, Charsets.US_ASCII) == payloadA, "$name: demo.fex A payload")
        val (b, resB) = extractGroupBytes(src, img, groups[3])
        check(String(b, Charsets.US_ASCII) == payloadB, "$name: demo.fex B payload")
        val (empty, _) = extractGroupBytes(src, img, groups[5])
        check(empty.isEmpty(), "$name: empty.fex is empty")
        // V-checksum pairing + verify.
        val sums = ImageWty.pairChecksums(src, img, groups) {}
        check(sums.size == 2, "$name: 2 paired checksums (got ${sums.size})")
        check(sums[groups[1].entries.first().index] == resA.add32, "$name: Vdemo A add32 verifies")
        check(sums[groups[3].entries.first().index] == resB.add32, "$name: Vdemo B add32 verifies")
        check(resA.sha256.length == 64, "$name: sha256 present")
        src.close()
    }
}

// ---------- synthesized plain-v3 / enc-v1 ----------

private fun testSynthetic(dir: File) {
    for ((name, expectEncrypted) in listOf("plain-v3.img" to false, "enc-v1.img" to true)) {
        val f = File(dir, name)
        val src = FileByteSource(f)
        check(ImageWty.looksLikeImageWty(src), "$name: looksLikeImageWty")
        val img = ImageWty.parse(src) {}
        check(img.encrypted == expectEncrypted, "$name: encrypted=$expectEncrypted")
        check(img.entries.size == 4, "$name: 4 entries")
        check(img.hardwareId == 0x1855L, "$name: hardware id 0x1855")
        check(img.usbVendorId == 0x1F3AL && img.usbProductId == 0xEFE8L, "$name: usb ids")
        val groups = ImageWty.groupEntries(img.entries)
        for (g in groups) {
            val expected = File(dir, "expected-${g.filename}").readBytes()
            val (got, _) = extractGroupBytes(src, img, g)
            check(got.contentEquals(expected), "$name: ${g.filename} bytes match (${got.size} vs ${expected.size})")
        }
        src.close()
    }
    // Garbage rejection.
    val junk = File.createTempFile("junk", ".img")
    junk.writeBytes(Random(7).nextBytes(4096))
    val jsrc = FileByteSource(junk)
    check(!ImageWty.looksLikeImageWty(jsrc), "junk is not IMAGEWTY")
    var threw = false
    try {
        ImageWty.parse(jsrc) {}
    } catch (_: IllegalArgumentException) {
        threw = true
    }
    check(threw, "junk parse throws plainly")
    jsrc.close()
}

// ---------- split + sparse + checksum-fail ----------

private fun testSplitAndSparse(dir: File) {
    val f = File(dir, "split-v3.img")
    val src = FileByteSource(f)
    val img = ImageWty.parse(src) {}
    val groups = ImageWty.groupEntries(img.entries)
    check(groups.size == 4, "split-v3: 4 groups (got ${groups.size})")
    check(groups[0].filename == "big.fex" && groups[0].entries.size == 3, "split-v3: big.fex has 3 parts")
    check(groups[0].isSplit, "split-v3: big.fex marked split")

    val (big, bigRes) = extractGroupBytes(src, img, groups[0])
    val expectedBig = File(dir, "expected-big.fex").readBytes()
    check(big.contentEquals(expectedBig), "split-v3: big.fex concatenation matches (${big.size} vs ${expectedBig.size})")

    val sums = ImageWty.pairChecksums(src, img, groups) {}
    check(sums.size == 1, "split-v3: 1 paired checksum (got ${sums.size})")
    check(sums[groups[0].entries.first().index] == bigRes.add32, "split-v3: Vbig add32 verifies over concatenation")

    // Sparse partition inside the package unsparses on extract.
    val (sys, sysRes) = extractGroupBytes(src, img, groups[2])
    val expectedRaw = File(dir, "expected-system.raw").readBytes()
    check(sysRes.wasSparse, "split-v3: system.fex detected sparse")
    check(sys.contentEquals(expectedRaw), "split-v3: system.fex unsparsed bytes match")
    check(sysRes.sparseCrcOk == true, "split-v3: sparse CRC ok")

    val (boot, _) = extractGroupBytes(src, img, groups[3])
    check(boot.contentEquals(File(dir, "expected-boot2.fex").readBytes()), "split-v3: boot.fex bytes match")
    src.close()

    // Standalone sparse image.
    val sparseFile = File(dir, "sparse.img")
    val out = ByteArrayOutputStream()
    val res = Sparse.unsparse(sparseFile.inputStream(), out, {})
    check(out.toByteArray().contentEquals(expectedRaw), "sparse.img: unsparse matches")
    check(res.bytesWritten == expectedRaw.size.toLong(), "sparse.img: byte count")
    check(res.crcOk == true, "sparse.img: CRC ok")

    // Checksum FAIL: flip one byte inside big.fex part 1 data.
    val flipped = File.createTempFile("flipped", ".img")
    val bytes = f.readBytes()
    val firstEntry = img.entries[0]
    bytes[(firstEntry.offset + 20).toInt()] =
        (bytes[(firstEntry.offset + 20).toInt()].toInt() xor 0xFF).toByte()
    flipped.writeBytes(bytes)
    val fsrc = FileByteSource(flipped)
    val fimg = ImageWty.parse(fsrc) {}
    val fgroups = ImageWty.groupEntries(fimg.entries)
    val fsums = ImageWty.pairChecksums(fsrc, fimg, fgroups) {}
    val (_, fres) = extractGroupBytes(fsrc, fimg, fgroups[0])
    check(
        fsums[fgroups[0].entries.first().index] != fres.add32,
        "flipped byte: add32 mismatch detected",
    )
    fsrc.close()
}

// ---------- corrupt entry: skip + keep going ----------

private fun testCorrupt(dir: File) {
    val f = File(dir, "corrupt-v3.img")
    val src = FileByteSource(f)
    val img = ImageWty.parse(src) {}
    val groups = ImageWty.groupEntries(img.entries)
    check(groups.size == 2, "corrupt-v3: 2 groups")
    val (good, _) = extractGroupBytes(src, img, groups[0])
    check(String(good, Charsets.US_ASCII) == "good-data".repeat(10), "corrupt-v3: good entry extracts")
    var threw = false
    try {
        extractGroupBytes(src, img, groups[1])
    } catch (_: IllegalArgumentException) {
        threw = true
    }
    check(threw, "corrupt-v3: bad entry throws plainly (caller skips it)")
    src.close()
}

fun main(args: Array<String>) {
    val dir = File(args.getOrElse(0) { "test/testdata" })
    println("== RC6 ==")
    testRc6()
    println("== ImageWty fixtures ==")
    testFixtures(dir)
    println("== ImageWty synthetic ==")
    testSynthetic(dir)
    println("== Split + sparse ==")
    testSplitAndSparse(dir)
    println("== Corrupt entry ==")
    testCorrupt(dir)
    if (failures == 0) {
        println("ALL TESTS PASSED")
    } else {
        println("$failures TEST(S) FAILED")
        kotlin.system.exitProcess(1)
    }
}
