package com.gyama.app.core.export

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.gyama.app.data.local.entity.DeliverableFileEntity
import java.io.File

/**
 * Opens or shares exported GYAMA files via Android Sharesheet and ACTION_VIEW.
 * Supports both Android 10+ MediaStore content:// URIs and FileProvider-backed local files.
 */
object FileShareHelper {

    fun mimeTypeForFormat(format: String): String = when (format.uppercase()) {
        "MARKDOWN", "MD" -> "text/markdown"
        "JSON" -> "application/json"
        "ZIP" -> "application/zip"
        else -> "text/plain"
    }

    fun resolveUri(context: Context, deliverable: DeliverableFileEntity): Result<Uri> = runCatching {
        val rawPath = deliverable.filePath.trim()
        if (rawPath.isEmpty()) {
            throw IllegalStateException("file_missing_error")
        }
        if (rawPath.startsWith("content://")) {
            val uri = Uri.parse(rawPath)
            // Verify content URI is still readable
            context.contentResolver.openInputStream(uri)?.close()
                ?: throw IllegalStateException("file_missing_error")
            uri
        } else {
            val file = File(rawPath)
            if (!file.exists() || !file.isFile) {
                throw IllegalStateException("file_missing_error")
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
        }
    }

    fun shareFile(
        context: Context,
        deliverable: DeliverableFileEntity,
        chooserTitle: String
    ): Result<Unit> {
        val uriResult = resolveUri(context, deliverable)
        val uri = uriResult.getOrElse { return Result.failure(it) }
        val mimeType = mimeTypeForFormat(deliverable.format)

        return runCatching {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, deliverable.fileName)
                clipData = ClipData.newRawUri(deliverable.fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    fun openFile(
        context: Context,
        deliverable: DeliverableFileEntity,
        chooserTitle: String
    ): Result<Unit> {
        val uriResult = resolveUri(context, deliverable)
        val uri = uriResult.getOrElse { return Result.failure(it) }
        val primaryMime = mimeTypeForFormat(deliverable.format)

        fun tryLaunch(mime: String): Result<Unit> = runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(viewIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (viewIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(chooser)
            } else {
                // Direct launch attempt in case package visibility restricted resolveActivity
                context.startActivity(viewIntent)
            }
        }

        val firstAttempt = tryLaunch(primaryMime)
        if (firstAttempt.isSuccess) return firstAttempt

        // Fallback to text/plain when no dedicated text/markdown viewer is installed
        if (primaryMime != "text/plain") {
            val fallbackAttempt = tryLaunch("text/plain")
            if (fallbackAttempt.isSuccess) return fallbackAttempt
        }

        return Result.failure(ActivityNotFoundException("open_failed_no_app"))
    }
}
