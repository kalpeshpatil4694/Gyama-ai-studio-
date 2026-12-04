package com.gyama.app.core.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.TaskEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportedFileResult(
    val fileName: String,
    val absolutePath: String,
    val format: String,
    val sizeBytes: Long,
    val savedToDownloads: Boolean = false
)

/**
 * Pure Kotlin JSON builder for GYAMA Projects & Tasks backups.
 * Explicitly declares backup scope so users are never misled into assuming AI configs,
 * chat history, or encrypted API keys are included.
 */
object BackupJsonBuilder {
    const val APP_VERSION = "2.1.0"
    const val BACKUP_SCOPE = "PROJECTS_AND_TASKS_ONLY"

    fun buildProjectsAndTasksBackupJson(
        projects: List<ProjectEntity>,
        tasks: List<TaskEntity>,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String {
        val root = JSONObject().apply {
            put("app", "GYAMA")
            put("version", APP_VERSION)
            put("founder", "KALPESH PATIL")
            put("backupScope", BACKUP_SCOPE)
            put("includesProjects", true)
            put("includesTasks", true)
            put("includesAiProviderConfig", false)
            put("includesChatHistory", false)
            put("includesApiKeys", false)
            put("exportedAt", exportedAtMillis)
            put("projects", JSONArray().apply {
                projects.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("description", p.description)
                        put("requirements", p.requirements)
                        put("status", p.status.name)
                        put("priority", p.priority.name)
                        put("createdAt", p.createdAt)
                        put("updatedAt", p.updatedAt)
                    })
                }
            })
            put("tasks", JSONArray().apply {
                tasks.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("projectId", t.projectId)
                        put("title", t.title)
                        put("notes", t.notes)
                        put("status", t.status.name)
                        put("createdAt", t.createdAt)
                        put("updatedAt", t.updatedAt)
                    })
                }
            })
        }
        return root.toString(2)
    }
}

/**
 * Exports real local Room records safely to user Downloads/GYAMA on Android 10+ (API 29+)
 * via MediaStore with zero storage permissions required, falling back cleanly to
 * FileProvider-backed app-private storage on API 26-28 or if MediaStore is unavailable.
 */
class BackupExporter(private val context: Context) {

    private fun exportsDir(): File {
        val dir = File(context.filesDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun exportProjectsAndTasksBackupJson(
        projects: List<ProjectEntity>,
        tasks: List<TaskEntity>
    ): ExportedFileResult {
        val now = System.currentTimeMillis()
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val desiredFileName = "gyama_projects_tasks_backup_$timestamp.json"
        val jsonText = BackupJsonBuilder.buildProjectsAndTasksBackupJson(
            projects = projects,
            tasks = tasks,
            exportedAtMillis = now
        )
        return writeToDownloadsOrAppStorage(
            desiredFileName = desiredFileName,
            mimeType = "application/json",
            format = "JSON",
            content = jsonText
        )
    }

    fun exportFullBackupJson(
        projects: List<ProjectEntity>,
        tasks: List<TaskEntity>
    ): ExportedFileResult = exportProjectsAndTasksBackupJson(projects, tasks)

    fun exportProjectMarkdown(
        project: ProjectEntity,
        tasks: List<TaskEntity>
    ): ExportedFileResult {
        val now = System.currentTimeMillis()
        val existingPrivateNames = exportsDir().list()?.toSet().orEmpty()
        val desiredFileName = MarkdownSpecBuilder.buildUniqueSafeFileName(
            projectName = project.name,
            projectId = project.id,
            suffix = "spec",
            extension = "md",
            timestampMillis = now,
            existingNames = existingPrivateNames
        )
        val markdown = MarkdownSpecBuilder.buildSpecMarkdown(
            project = project,
            tasks = tasks,
            exportedAtMillis = now
        )

        return writeToDownloadsOrAppStorage(
            desiredFileName = desiredFileName,
            mimeType = "text/markdown",
            format = "MARKDOWN",
            content = markdown
        )
    }

    fun exportZipBytes(
        desiredFileName: String,
        zipBytes: ByteArray
    ): ExportedFileResult {
        val safeName = desiredFileName
            .replace(Regex("[^A-Za-z0-9._\\-]"), "_")
            .let { if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip" }
        return writeBytesToDownloadsOrAppStorage(
            desiredFileName = safeName,
            mimeType = "application/zip",
            format = "ZIP",
            bytes = zipBytes
        )
    }

    fun deleteExportedFile(pathOrUri: String) {
        if (pathOrUri.startsWith("content://")) {
            runCatching {
                context.contentResolver.delete(Uri.parse(pathOrUri), null, null)
            }
        } else {
            runCatching { File(pathOrUri).delete() }
        }
    }

    private fun writeToDownloadsOrAppStorage(
        desiredFileName: String,
        mimeType: String,
        format: String,
        content: String
    ): ExportedFileResult = writeBytesToDownloadsOrAppStorage(
        desiredFileName = desiredFileName,
        mimeType = mimeType,
        format = format,
        bytes = content.toByteArray(Charsets.UTF_8)
    )

    private fun writeBytesToDownloadsOrAppStorage(
        desiredFileName: String,
        mimeType: String,
        format: String,
        bytes: ByteArray
    ): ExportedFileResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val downloadsResult = saveToMediaStoreDownloads(desiredFileName, mimeType, format, bytes)
            if (downloadsResult != null) {
                return downloadsResult
            }
        }

        val dir = exportsDir()
        val safeTarget = uniqueFile(dir, desiredFileName)
        safeTarget.writeBytes(bytes)

        return ExportedFileResult(
            fileName = safeTarget.name,
            absolutePath = safeTarget.absolutePath,
            format = format,
            sizeBytes = safeTarget.length(),
            savedToDownloads = false
        )
    }

    private fun uniqueFile(dir: File, desiredFileName: String): File {
        var candidate = File(dir, desiredFileName)
        if (!candidate.exists()) return candidate
        val dot = desiredFileName.lastIndexOf('.')
        val stem = if (dot > 0) desiredFileName.substring(0, dot) else desiredFileName
        val ext = if (dot > 0) desiredFileName.substring(dot) else ""
        var counter = 2
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$counter$ext")
            counter++
        }
        return candidate
    }

    private fun saveToMediaStoreDownloads(
        desiredFileName: String,
        mimeType: String,
        format: String,
        bytes: ByteArray
    ): ExportedFileResult? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null

        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GYAMA"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, desiredFileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        var insertedUri: Uri? = null
        return try {
            insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null

            resolver.openOutputStream(insertedUri)?.use { stream ->
                stream.write(bytes)
                stream.flush()
            } ?: throw IllegalStateException("Could not open Downloads output stream")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(insertedUri, publishValues, null, null)

            val resolvedDisplayName = queryDisplayName(insertedUri) ?: desiredFileName

            ExportedFileResult(
                fileName = resolvedDisplayName,
                absolutePath = insertedUri.toString(),
                format = format,
                sizeBytes = bytes.size.toLong(),
                savedToDownloads = true
            )
        } catch (_: Exception) {
            insertedUri?.let { uri ->
                runCatching { resolver.delete(uri, null, null) }
            }
            null
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }
}
