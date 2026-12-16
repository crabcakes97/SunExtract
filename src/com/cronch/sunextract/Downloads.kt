// Downloads.kt — extracted files land in public Downloads.
//
// Rule: every extracted file lands in
// Download/SunExtract/<image-name>/ so it shows in the Files app.
// Android/data is not accessible natively on Android, so the
// app-private external dir is never a delivery location.
//
// Extraction streams straight into the destination (one pass, no
// cache copy): on API 29+ that is a MediaStore Downloads insert
// (RELATIVE_PATH "Download/SunExtract/<image-name>/", IS_PENDING
// while writing, no extra permission). On API 28 it is a direct
// file under public Downloads (WRITE_EXTERNAL_STORAGE, requested
// by the caller). Failures are logged loudly, never swallowed.
package com.cronch.sunextract

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

object ExtractDownloads {

    /** An open destination stream. Call exactly one of [commit] /
     *  [abort] when done writing. */
    class PendingFile(
        val stream: OutputStream,
        val displayPath: String,
        private val onCommit: () -> Unit,
        private val onAbort: () -> Unit,
    ) {
        fun commit() = onCommit()
        fun abort() = onAbort()
    }

    /** Public path the user sees in the Files app. */
    fun publicPath(imageName: String, fileName: String): File =
        File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "SunExtract/$imageName/$fileName",
        )

    /**
     * Open [fileName] under Download/SunExtract/[imageName]/ for
     * writing. Returns null (and logs why) when the destination
     * cannot be created.
     */
    fun openOutput(
        ctx: Context,
        imageName: String,
        fileName: String,
        onLog: (String) -> Unit,
    ): PendingFile? {
        val cleanImage = imageName.trim('/').replace("..", "").ifBlank { "image" }
        return if (Build.VERSION.SDK_INT >= 29) {
            openViaMediaStore(ctx, cleanImage, fileName, onLog)
        } else {
            openDirectFile(cleanImage, fileName, onLog)
        }
    }

    private fun openViaMediaStore(
        ctx: Context,
        imageName: String,
        fileName: String,
        onLog: (String) -> Unit,
    ): PendingFile? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/SunExtract/$imageName/")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri: Uri = ctx.contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
            ) ?: run {
                onLog("DOWNLOADS FAILED: MediaStore insert returned null for $fileName")
                return null
            }
            val stream = ctx.contentResolver.openOutputStream(uri) ?: run {
                onLog("DOWNLOADS FAILED: MediaStore output stream null for $fileName")
                ctx.contentResolver.delete(uri, null, null)
                return null
            }
            val dest = publicPath(imageName, fileName)
            PendingFile(
                stream = stream,
                displayPath = dest.absolutePath,
                onCommit = {
                    try {
                        val done = ContentValues().apply {
                            put(MediaStore.Downloads.IS_PENDING, 0)
                        }
                        ctx.contentResolver.update(uri, done, null, null)
                    } catch (e: Exception) {
                        onLog("DOWNLOADS: could not clear pending flag for $fileName: ${e.message}")
                    }
                },
                onAbort = {
                    try {
                        ctx.contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                },
            )
        } catch (e: Exception) {
            onLog("DOWNLOADS FAILED: MediaStore open of $fileName failed: ${e.message}")
            null
        }
    }

    private fun openDirectFile(
        imageName: String,
        fileName: String,
        onLog: (String) -> Unit,
    ): PendingFile? {
        return try {
            val dest = publicPath(imageName, fileName)
            dest.parentFile?.mkdirs()
            val stream = dest.outputStream()
            PendingFile(
                stream = stream,
                displayPath = dest.absolutePath,
                onCommit = {},
                onAbort = {
                    try {
                        dest.delete()
                    } catch (_: Exception) {
                    }
                },
            )
        } catch (e: Exception) {
            onLog("DOWNLOADS FAILED: cannot open ${publicPath(imageName, fileName)}: ${e.message}")
            null
        }
    }
}
