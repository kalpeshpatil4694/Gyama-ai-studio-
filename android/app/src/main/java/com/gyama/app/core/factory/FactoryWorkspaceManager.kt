package com.gyama.app.core.factory

import com.gyama.app.core.security.ApiKeyManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Sandboxed project workspace manager with strict path-traversal canonicalization,
 * secret redaction verification before write/ZIP, and deterministic file inventory.
 */
class FactoryWorkspaceManager(
    private val rootDir: File
) {
    fun workspaceDirForProject(projectId: Long, projectName: String = "project"): File {
        if (!rootDir.exists()) rootDir.mkdirs()
        val slug = projectName.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifBlank { "project" }
        val dir = File(rootDir, "${slug}_$projectId")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun deleteWorkspaceForProject(projectId: Long) {
        if (!rootDir.exists()) return
        rootDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name.endsWith("_$projectId")) {
                child.deleteRecursively()
            }
        }
    }

    /**
     * Resolves a relative path strictly inside [projectDir], blocking "..", absolute paths,
     * backslashes escaping root, or symlink escapes outside [projectDir].
     */
    fun resolveSafePath(projectDir: File, relativePath: String): Result<File> = runCatching {
        val rawTrimmed = relativePath.replace('\\', '/').trim()
        if (rawTrimmed.isBlank() ||
            rawTrimmed.contains('\u0000') ||
            rawTrimmed.startsWith("/") ||
            rawTrimmed.startsWith("\\")
        ) {
            throw SecurityException("Blocked invalid workspace path: $relativePath")
        }
        val normalized = rawTrimmed
        val segments = normalized.split('/')
        if (segments.any { it.isBlank() || it == "." || it == ".." || it.contains(':') }) {
            throw SecurityException("Blocked path traversal attempt: $relativePath")
        }

        val rootCanonical = projectDir.canonicalFile
        val target = File(rootCanonical, normalized)
        val targetCanonical = target.canonicalFile
        val prefix = rootCanonical.path + File.separator
        if (!targetCanonical.path.startsWith(prefix)) {
            throw SecurityException("Path escaped workspace sandbox: $relativePath")
        }
        targetCanonical
    }

    fun writeWorkspaceFile(
        projectDir: File,
        relativePath: String,
        content: String,
        rejectSecrets: Boolean = true
    ): Result<GeneratedWorkspaceFile> = runCatching {
        val target = resolveSafePath(projectDir, relativePath).getOrThrow()
        if (rejectSecrets) {
            val redacted = ApiKeyManager.redactSecrets(content)
            if (redacted != content) {
                throw SecurityException("Secret leak detected and blocked in $relativePath")
            }
        }
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        target.writeBytes(bytes)
        if (relativePath.replace('\\', '/').trim() == "gradlew") {
            runCatching { target.setExecutable(true, false) }
        }
        GeneratedWorkspaceFile(
            relativePath = relativePath.replace('\\', '/').trim().trimStart('/'),
            category = categorizeFile(relativePath),
            sizeBytes = bytes.size.toLong(),
            lineCount = if (content.isEmpty()) 0 else content.lines().size,
            sha256 = sha256Hex(bytes),
            verified = false
        )
    }

    fun writeWorkspaceBytes(
        projectDir: File,
        relativePath: String,
        bytes: ByteArray
    ): Result<GeneratedWorkspaceFile> = runCatching {
        val target = resolveSafePath(projectDir, relativePath).getOrThrow()
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        target.writeBytes(bytes)
        GeneratedWorkspaceFile(
            relativePath = relativePath.replace('\\', '/').trim().trimStart('/'),
            category = categorizeFile(relativePath),
            sizeBytes = bytes.size.toLong(),
            lineCount = 0,
            sha256 = sha256Hex(bytes),
            verified = false
        )
    }

    fun readWorkspaceFile(projectDir: File, relativePath: String): Result<String> = runCatching {
        val target = resolveSafePath(projectDir, relativePath).getOrThrow()
        if (!target.exists() || !target.isFile) {
            throw IllegalStateException("Workspace file not found: $relativePath")
        }
        target.readText(StandardCharsets.UTF_8)
    }

    fun listWorkspaceFiles(projectDir: File): List<GeneratedWorkspaceFile> {
        if (!projectDir.exists() || !projectDir.isDirectory) return emptyList()
        val rootCanonical = projectDir.canonicalFile
        return rootCanonical.walkTopDown()
            .onEnter { dir ->
                val relDir = dir.relativeTo(rootCanonical).path.replace('\\', '/')
                relDir != ".gradle" && relDir != "build" && relDir != "app/build" && !relDir.startsWith(".gradle/")
            }
            .filter { it.isFile }
            .sortedBy { it.relativeTo(rootCanonical).path }
            .map { file ->
                val rel = file.relativeTo(rootCanonical).path.replace('\\', '/')
                val bytes = file.readBytes()
                val isBinary = isBinaryAssetPath(rel)
                val lineCount = if (isBinary) 0 else runCatching {
                    val text = bytes.toString(StandardCharsets.UTF_8)
                    if (text.isEmpty()) 0 else text.lines().size
                }.getOrDefault(0)
                GeneratedWorkspaceFile(
                    relativePath = rel,
                    category = categorizeFile(rel),
                    sizeBytes = bytes.size.toLong(),
                    lineCount = lineCount,
                    sha256 = sha256Hex(bytes),
                    verified = true
                )
            }
            .toList()
    }

    /**
     * Packages the verified workspace tree into an in-memory ZIP byte array after scanning
     * every entry for accidentally embedded API tokens or traversal paths.
     */
    fun createVerifiedZipBytes(projectDir: File): Result<ByteArray> = runCatching {
        if (!projectDir.exists() || !projectDir.isDirectory) {
            throw IllegalStateException("Workspace directory does not exist.")
        }
        val rootCanonical = projectDir.canonicalFile
        val files = rootCanonical.walkTopDown()
            .onEnter { dir ->
                val relDir = dir.relativeTo(rootCanonical).path.replace('\\', '/')
                relDir != ".gradle" && relDir != "build" && relDir != "app/build" && !relDir.startsWith(".gradle/")
            }
            .filter { it.isFile }
            .sortedBy { it.relativeTo(rootCanonical).path }
            .toList()
        if (files.isEmpty()) {
            throw IllegalStateException("Workspace is empty; refusing to build empty ZIP.")
        }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for (file in files) {
                val rel = file.relativeTo(rootCanonical).path.replace('\\', '/')
                resolveSafePath(rootCanonical, rel).getOrThrow()
                val rawBytes = file.readBytes()
                if (!isBinaryAssetPath(rel)) {
                    val text = rawBytes.toString(StandardCharsets.UTF_8)
                    val redacted = ApiKeyManager.redactSecrets(text)
                    if (redacted != text) {
                        throw SecurityException("Refusing ZIP creation: secret token pattern detected in $rel")
                    }
                }
                val entry = ZipEntry(rel)
                zos.putNextEntry(entry)
                zos.write(rawBytes)
                zos.closeEntry()
            }
        }
        baos.toByteArray()
    }

    fun validatePhysicalZipFile(
        zipFile: File,
        requiredEntries: Set<String> = emptySet()
    ): Result<Set<String>> = validateZipFile(zipFile, requiredEntries)

    companion object {
        fun validateZipFile(
            zipFile: File,
            requiredEntries: Set<String> = emptySet()
        ): Result<Set<String>> = runCatching {
            if (!zipFile.exists() || !zipFile.isFile) {
                throw IllegalStateException("ZIP deliverable file does not exist at ${zipFile.absolutePath}")
            }
            if (zipFile.length() <= 0L) {
                throw IllegalStateException("ZIP deliverable file is empty (0 bytes): ${zipFile.absolutePath}")
            }

            val foundEntries = linkedSetOf<String>()
            val buffer = ByteArray(8192)
            java.util.zip.ZipInputStream(java.io.BufferedInputStream(java.io.FileInputStream(zipFile))).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    if (name.isBlank() ||
                        name.contains('\u0000') ||
                        name.startsWith("/") ||
                        name.split('/').any { it == ".." || it.contains(':') }
                    ) {
                        throw SecurityException("Unsafe ZIP entry path detected: ${entry.name}")
                    }
                    if (!entry.isDirectory) {
                        while (zis.read(buffer) != -1) {
                            // Stream entry completely to catch truncated/corrupt compressed data
                        }
                        foundEntries += name
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            if (foundEntries.isEmpty()) {
                throw IllegalStateException("ZIP archive is empty or corrupt (no valid entries): ${zipFile.absolutePath}")
            }

            val missing = requiredEntries.filter { it !in foundEntries }
            if (missing.isNotEmpty()) {
                throw IllegalStateException("ZIP archive missing required deliverable entries: ${missing.joinToString(", ")}")
            }
            foundEntries
        }

        fun isBinaryAssetPath(path: String): Boolean {
            val lower = path.lowercase()
            return lower.endsWith(".apk") ||
                lower.endsWith(".jar") ||
                lower.endsWith(".png") ||
                lower.endsWith(".webp") ||
                lower.endsWith(".jpg") ||
                lower.endsWith(".jpeg") ||
                lower.endsWith(".dex") ||
                lower.endsWith(".so")
        }

        fun categorizeFile(path: String): String {
            val lower = path.lowercase()
            return when {
                lower.endsWith(".apk") -> "APK_DELIVERABLE"
                lower.startsWith("tests/") || lower.contains("/src/test/") -> "TEST"
                lower.startsWith("docs/") || lower.endsWith(".md") -> "DOCS"
                lower.endsWith(".html") || lower.endsWith(".css") -> "FRONTEND"
                lower.endsWith("storage.js") || lower.contains("storage") -> "DATABASE"
                lower.endsWith(".js") || lower.endsWith(".json") -> "LOGIC"
                lower.endsWith(".kt") || lower.endsWith(".kts") || lower.endsWith(".xml") ||
                    lower.endsWith(".jar") || lower.endsWith(".properties") ||
                    lower == "gradlew" || lower == "gradlew.bat" -> "ANDROID_NATIVE"
                else -> "OTHER"
            }
        }

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
