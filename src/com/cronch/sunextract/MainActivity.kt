package com.cronch.sunextract

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * SunExtract 1.0.0 — Allwinner PhoenixSuit / LiveSuit .img
 * extractor. Pick a firmware .img, tick the files inside, extract
 * them to Download/SunExtract/<image-name>/. Sparse partitions
 * unsparse to raw on the way out. No root needed; the picked file
 * is read in place through the Storage Access Framework, so a
 * 1 GB image never gets copied or loaded into RAM.
 */
class MainActivity : Activity() {

    companion object {
        const val APP_VERSION = "1.0.0"
        private const val REQ_PICK_IMG = 201
        private const val REQ_STORAGE = 202
        private const val LOG_MAX_LINES = 2000
    }

    /** ByteSource over a SAF ParcelFileDescriptor (positioned reads). */
    private class PfdByteSource(private val pfd: ParcelFileDescriptor, sizeHint: Long) : ByteSource {
        private val channel: FileChannel = FileInputStream(pfd.fileDescriptor).channel
        override val length: Long = when {
            pfd.statSize >= 0 -> pfd.statSize
            sizeHint >= 0 -> sizeHint
            else -> try {
                channel.size()
            } catch (_: Exception) {
                -1L
            }
        }

        override fun readAt(offset: Long, buf: ByteArray, bufOff: Int, len: Int): Int {
            val bb = ByteBuffer.wrap(buf, bufOff, len)
            var got = 0
            while (got < len) {
                val n = channel.read(bb, offset + got)
                if (n < 0) break
                got += n
            }
            return got
        }

        override fun close() {
            try {
                channel.close()
            } catch (_: Exception) {
            }
            try {
                pfd.close()
            } catch (_: Exception) {
            }
        }
    }

    private class CancelException : Exception("cancelled")

    // ---- shell state ----
    private lateinit var progress: UiStyle.ProgressStrip
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var logPanel: LinearLayout
    private val logLines = ArrayDeque<String>()
    @Volatile private var busyCount = 0

    // ---- image state ----
    @Volatile private var source: ByteSource? = null
    @Volatile private var image: ImageWty.Image? = null
    @Volatile private var groups: List<ImageWty.Group> = emptyList()
    @Volatile private var checksums: Map<Int, Long> = emptyMap()
    private var imageBaseName: String = "image"
    private lateinit var fileInfoText: TextView
    private lateinit var imageInfoText: TextView
    private lateinit var filesBox: LinearLayout
    private lateinit var resultsBox: LinearLayout
    private lateinit var extractButton: Button
    private lateinit var cancelButton: Button
    private lateinit var overallBar: ProgressBar
    private lateinit var overallText: TextView
    private val rowChecks = ArrayList<CheckBox>()
    private val rowStatus = ArrayList<TextView>()
    @Volatile private var extracting = false
    @Volatile private var cancelExtract = false

    private fun prefs() = getSharedPreferences("sunextract", Context.MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val theme = prefs().getString("theme", "graphite") ?: "graphite"
        UiStyle.applyTheme(theme)
        UiStyle.animationsEnabled = prefs().getBoolean("animations", true)
        if (prefs().getBoolean("keepScreenOn", false)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        buildShell()
        logLine("SunExtract $APP_VERSION")
        // Restore the last picked image (persistable SAF grant).
        val savedUri = prefs().getString("lastUri", null)
        if (savedUri != null) {
            val uri = Uri.parse(savedUri)
            val name = prefs().getString("lastName", "image.img") ?: "image.img"
            Thread { openImage(uri, name, restored = true) }.start()
        }
    }

    // ---------- shell ----------

    private fun buildShell() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.background = UiStyle.pageBackground()

        // Header: sun + name + version
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(UiStyle.dp(this, 16f), UiStyle.dp(this, 12f), UiStyle.dp(this, 16f), UiStyle.dp(this, 8f))
        val sun = UiStyle.SunView(this)
        val sunSize = UiStyle.dp(this, 46f)
        sun.layoutParams = LinearLayout.LayoutParams(sunSize, sunSize)
        header.addView(sun)
        val titleBox = LinearLayout(this)
        titleBox.orientation = LinearLayout.VERTICAL
        titleBox.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = UiStyle.dp(this@MainActivity, 10f)
        }
        val title = TextView(this)
        title.text = "SunExtract"
        title.typeface = UiStyle.font(this)
        title.textSize = 20f
        title.setTextColor(UiStyle.TEXT)
        titleBox.addView(title)
        val sub = TextView(this)
        sub.text = "PhoenixSuit .img extractor  •  v$APP_VERSION"
        sub.typeface = UiStyle.font(this)
        sub.textSize = 12f
        sub.setTextColor(UiStyle.TEXT_DIM)
        titleBox.addView(sub)
        header.addView(titleBox)
        root.addView(header)

        progress = UiStyle.ProgressStrip(this)
        progress.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(this, 3f),
        )
        progress.active = false
        root.addView(progress)

        // Page
        val scroll = ScrollView(this)
        scroll.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        )
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(UiStyle.dp(this, 16f), UiStyle.dp(this, 12f), UiStyle.dp(this, 16f), UiStyle.dp(this, 20f))
        scroll.addView(box)
        root.addView(scroll)

        // Pick card
        val pick = UiStyle.card(this)
        pick.addView(UiStyle.sectionTitle(this, "Firmware .img"))
        pick.addView(UiStyle.actionButton(this, "Pick .img file") { pickFile() })
        fileInfoText = UiStyle.bodyText(this, "No file picked.", dim = true)
        pick.addView(fileInfoText)
        box.addView(pick)
        UiStyle.enter(pick)

        // Image info card
        val info = UiStyle.card(this)
        info.addView(UiStyle.sectionTitle(this, "Image"))
        imageInfoText = UiStyle.bodyText(this, "—", dim = true)
        info.addView(imageInfoText)
        box.addView(info)
        UiStyle.enter(info, 60)

        // Files card
        val files = UiStyle.card(this)
        files.addView(UiStyle.sectionTitle(this, "Files inside"))
        val selRow = LinearLayout(this)
        selRow.orientation = LinearLayout.HORIZONTAL
        val allBtn = UiStyle.queryButton(this, "Select all") { setAllChecked(true) }
        allBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = UiStyle.dp(this@MainActivity, 4f)
        }
        val noneBtn = UiStyle.queryButton(this, "Select none") { setAllChecked(false) }
        noneBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = UiStyle.dp(this@MainActivity, 4f)
        }
        selRow.addView(allBtn)
        selRow.addView(noneBtn)
        files.addView(selRow)
        filesBox = LinearLayout(this)
        filesBox.orientation = LinearLayout.VERTICAL
        files.addView(filesBox)
        extractButton = UiStyle.actionButton(this, "Extract") { startExtract() }
        files.addView(extractButton)
        cancelButton = UiStyle.dangerButton(this, "Cancel") {
            cancelExtract = true
            logLine("cancel requested")
        }
        cancelButton.visibility = View.GONE
        files.addView(cancelButton)
        overallBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        overallBar.max = 1000
        overallBar.progress = 0
        overallBar.progressTintList = android.content.res.ColorStateList.valueOf(UiStyle.ACCENT)
        overallBar.progressBackgroundTintList =
            android.content.res.ColorStateList.valueOf(UiStyle.GHOST)
        overallBar.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(this, 10f),
        ).apply {
            topMargin = UiStyle.dp(this@MainActivity, 8f)
        }
        overallBar.visibility = View.GONE
        files.addView(overallBar)
        overallText = UiStyle.bodyText(this, "", dim = true)
        overallText.visibility = View.GONE
        files.addView(overallText)
        box.addView(files)
        UiStyle.enter(files, 120)

        // Results card
        val results = UiStyle.card(this)
        results.addView(UiStyle.sectionTitle(this, "Results"))
        resultsBox = LinearLayout(this)
        resultsBox.orientation = LinearLayout.VERTICAL
        results.addView(resultsBox)
        resultsBox.addView(UiStyle.bodyText(this, "Nothing extracted yet.", dim = true))
        box.addView(results)
        UiStyle.enter(results, 180)

        // Settings card
        val settings = UiStyle.card(this)
        settings.addView(UiStyle.sectionTitle(this, "Settings"))
        val animCheck = CheckBox(this)
        animCheck.text = "Animations"
        animCheck.typeface = UiStyle.font(this)
        animCheck.textSize = 14f
        animCheck.setTextColor(UiStyle.TEXT)
        animCheck.minHeight = UiStyle.dp(this, 48f)
        animCheck.isChecked = UiStyle.animationsEnabled
        animCheck.setOnCheckedChangeListener { _, checked ->
            UiStyle.animationsEnabled = checked
            prefs().edit().putBoolean("animations", checked).apply()
            UiStyle.refreshBgAnim()
            logLine("animations ${if (checked) "on" else "off"}")
        }
        settings.addView(animCheck)
        val screenCheck = CheckBox(this)
        screenCheck.text = "Keep screen on"
        screenCheck.typeface = UiStyle.font(this)
        screenCheck.textSize = 14f
        screenCheck.setTextColor(UiStyle.TEXT)
        screenCheck.minHeight = UiStyle.dp(this, 48f)
        screenCheck.isChecked = prefs().getBoolean("keepScreenOn", false)
        screenCheck.setOnCheckedChangeListener { _, checked ->
            prefs().edit().putBoolean("keepScreenOn", checked).apply()
            if (checked) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        settings.addView(screenCheck)
        val curTheme = prefs().getString("theme", "graphite") ?: "graphite"
        settings.addView(UiStyle.ghostButton(this, "Theme: ${UiStyle.themeLabel(curTheme)}") {
            val labels = UiStyle.THEMES.map { UiStyle.themeLabel(it) }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Theme")
                .setItems(labels) { _, which ->
                    val next = UiStyle.THEMES[which]
                    prefs().edit().putString("theme", next).apply()
                    logLine("theme -> $next (restarting UI)")
                    recreate()
                }
                .show()
        })
        box.addView(settings)
        UiStyle.enter(settings, 240)

        // Credits card
        val credits = UiStyle.card(this)
        credits.addView(UiStyle.sectionTitle(this, "Credits"))
        val link = TextView(this)
        link.text = "github.com/crabcakes97"
        link.typeface = UiStyle.font(this)
        link.textSize = 14f
        link.setTextColor(UiStyle.CYAN)
        link.minHeight = UiStyle.dp(this, 48f)
        link.gravity = Gravity.CENTER_VERTICAL
        link.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/crabcakes97")))
        }
        credits.addView(link)
        credits.addView(UiStyle.bodyText(this, "Made with love by crabcakes97"))
        credits.addView(UiStyle.bodyText(
            this,
            "IMAGEWTY format: awimage, imagewty-tool. Sparse format: AOSP.",
            dim = true,
        ))
        box.addView(credits)
        UiStyle.enter(credits, 300)

        // Log panel (collapsible, Copy + Clear in the header row)
        logPanel = LinearLayout(this)
        logPanel.orientation = LinearLayout.VERTICAL
        val logHead = LinearLayout(this)
        logHead.orientation = LinearLayout.HORIZONTAL
        logHead.gravity = Gravity.CENTER_VERTICAL
        logHead.setPadding(UiStyle.dp(this, 16f), UiStyle.dp(this, 4f), UiStyle.dp(this, 16f), UiStyle.dp(this, 4f))
        val logTitle = TextView(this)
        logTitle.text = "Log"
        logTitle.typeface = UiStyle.font(this)
        logTitle.textSize = 12f
        logTitle.setTextColor(UiStyle.TEXT_DIM)
        logTitle.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        logHead.addView(logTitle)
        fun logAction(label: String, action: () -> Unit): TextView {
            val t = TextView(this)
            t.text = label
            t.typeface = UiStyle.font(this)
            t.textSize = 12f
            t.setTextColor(UiStyle.TEXT_DIM)
            t.setPadding(UiStyle.dp(this, 12f), UiStyle.dp(this, 8f), UiStyle.dp(this, 12f), UiStyle.dp(this, 8f))
            t.minHeight = UiStyle.dp(this, 40f)
            t.gravity = Gravity.CENTER_VERTICAL
            t.setOnClickListener { action() }
            return t
        }
        logHead.addView(logAction("Copy") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("SunExtract log", logLines.joinToString("\n")))
            toast("Log copied")
        })
        logHead.addView(logAction("Clear") {
            logLines.clear()
            logText.text = ""
        })
        lateinit var toggle: TextView
        toggle = logAction("Hide") {
            val show = logScroll.visibility != View.VISIBLE
            logScroll.visibility = if (show) View.VISIBLE else View.GONE
            toggle.text = if (show) "Hide" else "Show"
        }
        logHead.addView(toggle)
        logPanel.addView(logHead)
        logScroll = ScrollView(this)
        logScroll.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(this, 170f),
        )
        logScroll.setBackgroundColor(UiStyle.LOG_BG)
        logText = TextView(this)
        logText.typeface = UiStyle.monoFont()
        logText.textSize = 11f
        logText.setTextColor(UiStyle.LOG_TEXT)
        logText.setLineSpacing(0f, 1.25f)
        logText.movementMethod = ScrollingMovementMethod()
        logText.setPadding(UiStyle.dp(this, 12f), UiStyle.dp(this, 8f), UiStyle.dp(this, 12f), UiStyle.dp(this, 8f))
        logScroll.addView(logText)
        logPanel.addView(logScroll)
        root.addView(logPanel)

        setContentView(root)
    }

    // ---------- log / busy / misc ----------

    fun logLine(s: String) {
        runOnUiThread {
            logLines.addLast(s)
            while (logLines.size > LOG_MAX_LINES) logLines.removeFirst()
            logText.text = logLines.joinToString("\n")
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun toast(s: String) {
        runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    }

    private fun opStarted() {
        busyCount++
        runOnUiThread { progress.active = true }
    }

    private fun opFinished() {
        busyCount = maxOf(0, busyCount - 1)
        if (busyCount == 0) runOnUiThread { progress.active = false }
    }

    private fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = bytes.toDouble()
        var u = -1
        while (v >= 1024 && u < units.lastIndex) {
            v /= 1024
            u++
        }
        return if (v >= 100) "%.0f %s".format(v, units[u]) else "%.1f %s".format(v, units[u])
    }

    // ---------- picking + parsing ----------

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(i, REQ_PICK_IMG)
    }

    private fun displayName(uri: Uri): String {
        var name = "image.img"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) name = c.getString(idx) ?: name
            }
        }
        return name
    }

    private fun displaySize(uri: Uri): Long {
        var size = -1L
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !c.isNull(idx)) size = c.getLong(idx)
            }
        }
        return size
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_IMG || resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data!!
        val name = displayName(uri)
        // Persist the grant so the pick survives theme restarts.
        try {
            val old = prefs().getString("lastUri", null)
            if (old != null && old != uri.toString()) {
                contentResolver.releasePersistableUriPermission(
                    Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs().edit().putString("lastUri", uri.toString()).putString("lastName", name).apply()
        } catch (e: Exception) {
            logLine("could not persist file grant: ${e.message}")
        }
        Thread { openImage(uri, name, restored = false) }.start()
    }

    private fun openImage(uri: Uri, name: String, restored: Boolean) {
        opStarted()
        try {
            logLine("picked: $name")
            val pfd = contentResolver.openFileDescriptor(uri, "r")
            if (pfd == null) {
                logLine("could not open $name")
                toast("Could not open that file")
                return
            }
            val src = PfdByteSource(pfd, displaySize(uri))
            if (src.length < 0) {
                logLine("could not get the size of $name")
                toast("Could not read that file")
                src.close()
                return
            }
            // A lone sparse image is one partition, not a package.
            if (ImageWty.looksLikeSparseAt(src, 0)) {
                logLine("This is an Android sparse image (single partition), not a PhoenixSuit package.")
                runOnUiThread {
                    fileInfoText.text = "$name  •  ${humanSize(src.length)}"
                    imageInfoText.text = "Android sparse image — not a PhoenixSuit package. Flash it with fastboot."
                    filesBox.removeAllViews()
                    rowChecks.clear()
                    rowStatus.clear()
                }
                src.close()
                image = null
                groups = emptyList()
                return
            }
            if (!ImageWty.looksLikeImageWty(src)) {
                logLine("No IMAGEWTY magic — not a LiveSuit/PhoenixSuit package.")
                runOnUiThread {
                    fileInfoText.text = "$name  •  ${humanSize(src.length)}"
                    imageInfoText.text = "Not a LiveSuit/PhoenixSuit .img (no IMAGEWTY header)."
                    filesBox.removeAllViews()
                    rowChecks.clear()
                    rowStatus.clear()
                }
                src.close()
                image = null
                groups = emptyList()
                return
            }
            val img = ImageWty.parse(src) { logLine(it) }
            val grps = ImageWty.groupEntries(img.entries)
            val sums = ImageWty.pairChecksums(src, img, grps) { logLine(it) }
            // Swap in the new image only after a clean parse.
            source?.close()
            source = src
            image = img
            groups = grps
            checksums = sums
            imageBaseName = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "image" }
            val splitCount = grps.count { it.isSplit }
            if (splitCount > 0) logLine("$splitCount split file(s) will be joined on extract")
            runOnUiThread {
                fileInfoText.text = "$name  •  ${humanSize(src.length)}"
                imageInfoText.text =
                    "Header 0x${img.headerVersion.toString(16)}  •  ${img.entries.size} entries  •  " +
                        "${grps.size} files  •  USB ${img.usbVendorId.toString(16)}:${img.usbProductId.toString(16)}  •  " +
                        "hw 0x${img.hardwareId.toString(16)}  •  fw 0x${img.firmwareId.toString(16)}" +
                        if (img.encrypted) "  •  RC6 encrypted" else ""
                buildFileRows(grps)
            }
            if (!restored) toast("Parsed ${grps.size} files")
        } catch (e: Exception) {
            logLine("parse failed: ${e.message}")
            runOnUiThread { imageInfoText.text = "Parse failed: ${e.message}" }
            image = null
            groups = emptyList()
        } finally {
            opFinished()
        }
    }

    private fun buildFileRows(grps: List<ImageWty.Group>) {
        filesBox.removeAllViews()
        rowChecks.clear()
        rowStatus.clear()
        val sorted = grps.sortedBy { it.filename.lowercase() }
        // Keep groups list order for extraction; rows show sorted,
        // each row carries its group index in the checkbox tag.
        for (g in sorted) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(0, UiStyle.dp(this, 4f), 0, UiStyle.dp(this, 4f))
            val top = LinearLayout(this)
            top.orientation = LinearLayout.HORIZONTAL
            top.gravity = Gravity.CENTER_VERTICAL
            val check = CheckBox(this)
            check.isChecked = true
            check.tag = grps.indexOf(g)
            check.minHeight = UiStyle.dp(this, 48f)
            top.addView(check)
            val label = TextView(this)
            label.typeface = UiStyle.font(this)
            label.textSize = 14f
            label.setTextColor(UiStyle.TEXT)
            label.text = buildString {
                append(g.filename)
                append("  •  ")
                append(humanSize(g.totalOriginal))
                append("  •  ")
                append(g.maintype)
                if (g.subtype.isNotBlank()) append("/").append(g.subtype)
                if (g.isSplit) append("  •  ").append(g.entries.size).append(" parts")
            }
            label.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            top.addView(label)
            row.addView(top)
            val status = TextView(this)
            status.typeface = UiStyle.monoFont()
            status.textSize = 11f
            status.setTextColor(UiStyle.TEXT_DIM)
            status.setPadding(UiStyle.dp(this, 48f), 0, 0, 0)
            row.addView(status)
            filesBox.addView(row)
            rowChecks += check
            rowStatus += status
        }
    }

    private fun setAllChecked(value: Boolean) {
        for (c in rowChecks) c.isChecked = value
    }

    // ---------- extraction ----------

    private fun startExtract() {
        val src = source
        val img = image
        if (src == null || img == null) {
            toast("Pick an .img first")
            return
        }
        if (extracting) return
        // API 28 writes direct files and needs the storage grant.
        if (Build.VERSION.SDK_INT < 29 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_STORAGE)
            toast("Storage permission needed on this Android version")
            return
        }
        val selected = ArrayList<Pair<Int, ImageWty.Group>>()
        for ((rowIdx, check) in rowChecks.withIndex()) {
            if (check.isChecked) {
                val gi = check.tag as Int
                selected += rowIdx to groups[gi]
            }
        }
        if (selected.isEmpty()) {
            toast("Nothing selected")
            return
        }
        extracting = true
        cancelExtract = false
        runOnUiThread {
            extractButton.visibility = View.GONE
            cancelButton.visibility = View.VISIBLE
            overallBar.visibility = View.VISIBLE
            overallText.visibility = View.VISIBLE
            overallBar.progress = 0
            overallText.text = "Starting…"
            resultsBox.removeAllViews()
        }
        opStarted()
        Thread {
            var ok = 0
            var failed = 0
            val totalBytes = selected.sumOf { it.second.totalOriginal }.coerceAtLeast(1)
            var doneBytes = 0L
            val outNames = ImageWty.outputNames(groups)
            try {
                for ((rowIdx, group) in selected) {
                    if (cancelExtract) {
                        logLine("extraction cancelled")
                        break
                    }
                    val outName = outNames[groups.indexOf(group)]
                    val statusView = rowStatus.getOrNull(rowIdx)
                    runOnUiThread { statusView?.text = "extracting…" }
                    val pending = ExtractDownloads.openOutput(this, imageBaseName, outName) { logLine(it) }
                    if (pending == null) {
                        failed++
                        runOnUiThread { statusView?.text = "FAILED — see log" }
                        addResult(outName, "FAILED — could not open output (see log)")
                        doneBytes += group.totalOriginal
                        continue
                    }
                    var lastUi = 0L
                    try {
                        val res = Extractor.extractGroup(src, img, group, pending.stream, { logLine(it) }) { inBytes ->
                            if (cancelExtract) throw CancelException()
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 150) {
                                lastUi = now
                                val pct = if (group.totalOriginal > 0) {
                                    (inBytes * 100 / group.totalOriginal).toInt()
                                } else 100
                                runOnUiThread {
                                    statusView?.text = "extracting… $pct%"
                                    overallBar.progress =
                                        (((doneBytes + inBytes) * 1000) / totalBytes).toInt()
                                    overallText.text =
                                        "${group.filename}  •  ${humanSize(doneBytes + inBytes)} / ${humanSize(totalBytes)}"
                                }
                            }
                        }
                        pending.stream.close()
                        pending.commit()
                        doneBytes += group.totalOriginal
                        ok++
                        // V-checksum verdict
                        val expected = checksums[group.entries.first().index]
                        val verdict = when {
                            expected == null -> "no checksum"
                            expected == res.add32 -> "checksum OK"
                            else -> "CHECKSUM MISMATCH (expected 0x${expected.toString(16)}, got 0x${res.add32.toString(16)})"
                        }
                        logLine(
                            "$outName -> ${pending.displayPath} (${res.bytesWritten} bytes) " +
                                "sha256=${res.sha256} $verdict" +
                                if (res.wasSparse) " [unsparsed]" else ""
                        )
                        if (res.sparseCrcOk == false) logLine("$outName: sparse CRC mismatch — data written anyway")
                        runOnUiThread {
                            statusView?.text = "done  •  ${humanSize(res.bytesWritten)}  •  $verdict"
                            overallBar.progress = ((doneBytes * 1000) / totalBytes).toInt()
                        }
                        addResult(
                            outName,
                            "${humanSize(res.bytesWritten)}  •  $verdict\nsha256 ${res.sha256}",
                        )
                    } catch (e: CancelException) {
                        try {
                            pending.stream.close()
                        } catch (_: Exception) {
                        }
                        pending.abort()
                        runOnUiThread { statusView?.text = "cancelled" }
                        logLine("extraction cancelled during ${group.filename}")
                        break
                    } catch (e: Exception) {
                        try {
                            pending.stream.close()
                        } catch (_: Exception) {
                        }
                        pending.abort()
                        failed++
                        doneBytes += group.totalOriginal
                        logLine("extract ${group.filename} failed: ${e.message} — skipped")
                        runOnUiThread { statusView?.text = "FAILED — ${e.message}" }
                        addResult(outName, "FAILED — ${e.message}")
                    }
                }
            } finally {
                extracting = false
                opFinished()
                runOnUiThread {
                    extractButton.visibility = View.VISIBLE
                    cancelButton.visibility = View.GONE
                    overallText.text = "Done: $ok ok, $failed failed. Files in Download/SunExtract/$imageBaseName/"
                }
                logLine("extract: $ok ok, $failed failed -> Download/SunExtract/$imageBaseName/")
                toast("Extracted $ok, failed $failed")
            }
        }.start()
    }

    private fun addResult(name: String, detail: String) {
        runOnUiThread {
            val t = TextView(this)
            t.typeface = UiStyle.monoFont()
            t.textSize = 11f
            t.setTextColor(UiStyle.TEXT)
            t.setTextIsSelectable(true)
            t.text = "$name\n$detail"
            t.setPadding(0, UiStyle.dp(this, 6f), 0, UiStyle.dp(this, 6f))
            resultsBox.addView(t)
        }
    }

    override fun onDestroy() {
        cancelExtract = true
        UiStyle.stopBgAnim()
        try {
            source?.close()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
