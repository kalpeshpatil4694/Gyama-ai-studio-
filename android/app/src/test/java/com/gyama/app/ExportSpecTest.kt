package com.gyama.app

import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.export.MarkdownSpecBuilder
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ExportSpecTest {

    @Test
    fun buildSpecMarkdown_includesProjectDetailsAndAllTaskStatuses() {
        val project = ProjectEntity(
            id = 7L,
            name = "GYAMA Control Center",
            description = "Offline-first Android hub",
            requirements = "- Room database\n- Marathi default",
            status = ProjectStatus.IN_PROGRESS,
            priority = ProjectPriority.HIGH
        )
        val tasks = listOf(
            TaskEntity(id = 1L, projectId = 7L, title = "Create Room schema", status = TaskStatus.DONE),
            TaskEntity(id = 2L, projectId = 7L, title = "Wire Export Spec", notes = "Support Android 10+", status = TaskStatus.IN_PROGRESS),
            TaskEntity(id = 3L, projectId = 7L, title = "Write release notes", status = TaskStatus.TODO)
        )

        val md = MarkdownSpecBuilder.buildSpecMarkdown(project, tasks, exportedAtMillis = 1_700_000_000_000L)

        assertTrue(md.contains("# GYAMA Control Center"))
        assertTrue(md.contains("- **Status:** IN_PROGRESS"))
        assertTrue(md.contains("- **Priority:** HIGH"))
        assertTrue(md.contains("33% (1/3 tasks completed)"))
        assertTrue(md.contains("Offline-first Android hub"))
        assertTrue(md.contains("- Room database"))
        assertTrue(md.contains("- [x] Create Room schema (DONE)"))
        assertTrue(md.contains("- [-] Wire Export Spec (IN_PROGRESS)"))
        assertTrue(md.contains("  - Notes: Support Android 10+"))
        assertTrue(md.contains("- [ ] Write release notes (TODO)"))
    }

    @Test
    fun buildSpecMarkdown_handlesEmptyDescriptionRequirementsAndTasksSafely() {
        val project = ProjectEntity(
            id = 12L,
            name = "   ",
            description = "",
            requirements = "   ",
            status = ProjectStatus.PLANNING,
            priority = ProjectPriority.LOW
        )

        val md = MarkdownSpecBuilder.buildSpecMarkdown(project, emptyList(), exportedAtMillis = 1_700_000_000_000L)

        assertTrue(md.contains("# Untitled Project"))
        assertTrue(md.contains("0% (0/0 tasks completed)"))
        assertTrue(md.contains("_No description provided._"))
        assertTrue(md.contains("_No requirements listed._"))
        assertTrue(md.contains("## Tasks (0)"))
        assertTrue(md.contains("_No tasks added yet._"))
    }

    @Test
    fun buildUniqueSafeFileName_sanitizesUnsafeCharsAndAvoidsCollisions() {
        val timestamp = 1_700_000_000_000L
        val unsafeName = "../GYAMA: App *? <v1>/test"
        val first = MarkdownSpecBuilder.buildUniqueSafeFileName(
            projectName = unsafeName,
            projectId = 3L,
            timestampMillis = timestamp
        )
        assertFalse(first.contains("/"))
        assertFalse(first.contains(".."))
        assertFalse(first.contains(":"))
        assertTrue(first.endsWith(".md"))

        val second = MarkdownSpecBuilder.buildUniqueSafeFileName(
            projectName = unsafeName,
            projectId = 3L,
            timestampMillis = timestamp,
            existingNames = setOf(first)
        )
        assertNotEquals(first, second)
        assertTrue(second.endsWith("_2.md"))

        // Non-ASCII Marathi-only title falls back cleanly to project_<id>
        val marathiFile = MarkdownSpecBuilder.buildUniqueSafeFileName(
            projectName = "नवीन प्रकल्प",
            projectId = 99L,
            timestampMillis = timestamp
        )
        assertTrue(marathiFile.startsWith("project_99_spec_"))
        assertTrue(marathiFile.endsWith(".md"))
    }

    @Test
    fun writeTextFileSafely_createsUniqueFilesWithoutOverwriting() {
        val tempDir = Files.createTempDirectory("gyama_export_test").toFile()
        try {
            val file1 = MarkdownSpecBuilder.writeTextFileSafely(tempDir, "demo_spec.md", "# Version 1").getOrThrow()
            val file2 = MarkdownSpecBuilder.writeTextFileSafely(tempDir, "demo_spec.md", "# Version 2").getOrThrow()

            assertTrue(file1.exists())
            assertTrue(file2.exists())
            assertNotEquals(file1.name, file2.name)
            assertEquals("demo_spec.md", file1.name)
            assertEquals("demo_spec_2.md", file2.name)
            assertEquals("# Version 1", file1.readText(Charsets.UTF_8))
            assertEquals("# Version 2", file2.readText(Charsets.UTF_8))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun writeTextFileSafely_returnsFailureWhenTargetDirectoryIsAFile() {
        val tempFile = Files.createTempFile("gyama_not_a_dir", ".tmp").toFile()
        try {
            val result = MarkdownSpecBuilder.writeTextFileSafely(
                directory = File(tempFile.absolutePath),
                desiredFileName = "broken_spec.md",
                content = "# Test"
            )
            assertTrue(result.isFailure)
        } finally {
            tempFile.delete()
        }
    }
}
