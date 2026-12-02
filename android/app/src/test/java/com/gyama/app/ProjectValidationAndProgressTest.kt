package com.gyama.app

import com.gyama.app.core.domain.InputValidator
import com.gyama.app.core.domain.ProjectProgressCalculator
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.future.ModuleConnectionState
import com.gyama.app.core.future.OfflineExpansionRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectValidationAndProgressTest {

    @Test
    fun validateProject_rejectsBlankName() {
        val result = InputValidator.validateProject("   ", "desc", "req")
        assertFalse(result.isValid)
        assertEquals("error_name_required", result.errorKey)
    }

    @Test
    fun validateProject_acceptsValidProject() {
        val result = InputValidator.validateProject("GYAMA Core", "Control Center", "Offline Room DB")
        assertTrue(result.isValid)
        assertNull(result.errorKey)
    }

    @Test
    fun validateTaskTitle_rejectsEmptyTitle() {
        val result = InputValidator.validateTaskTitle("")
        assertFalse(result.isValid)
        assertEquals("error_task_required", result.errorKey)
    }

    @Test
    fun progressCalculator_returnsZeroWhenNoTasksExist() {
        assertEquals(0, ProjectProgressCalculator.calculateCompletionPercent(emptyList()))
    }

    @Test
    fun progressCalculator_computesExactRatioFromActualTasks() {
        val statuses = listOf(TaskStatus.DONE, TaskStatus.DONE, TaskStatus.IN_PROGRESS, TaskStatus.TODO)
        assertEquals(50, ProjectProgressCalculator.calculateCompletionPercent(statuses))
    }

    @Test
    fun deriveProjectStatus_marksCompletedOnlyWhenAllTasksAreDone() {
        val allDone = listOf(TaskStatus.DONE, TaskStatus.DONE)
        assertEquals(
            ProjectStatus.COMPLETED,
            ProjectProgressCalculator.deriveProjectStatus(ProjectStatus.IN_PROGRESS, allDone)
        )

        val partial = listOf(TaskStatus.DONE, TaskStatus.TODO)
        assertEquals(
            ProjectStatus.IN_PROGRESS,
            ProjectProgressCalculator.deriveProjectStatus(ProjectStatus.PLANNING, partial)
        )
    }

    @Test
    fun offlineExpansionRegistry_neverFabricatesConnectedProvider() {
        val registry = OfflineExpansionRegistry()
        assertEquals(ModuleConnectionState.NOT_CONNECTED, registry.state)
        assertNull(registry.selectAvailableProvider())
        assertTrue(registry.listPlannedAgents().isNotEmpty())
    }
}
