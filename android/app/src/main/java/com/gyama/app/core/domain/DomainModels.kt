package com.gyama.app.core.domain

enum class ProjectStatus {
    PLANNING,
    IN_PROGRESS,
    COMPLETED,
    ON_HOLD
}

enum class TaskStatus {
    TODO,
    IN_PROGRESS,
    DONE
}

enum class ProjectPriority {
    LOW,
    MEDIUM,
    HIGH
}

enum class AppLanguage(val code: String) {
    MARATHI("mr"),
    ENGLISH("en")
}

data class ValidationResult(
    val isValid: Boolean,
    val errorKey: String? = null
)

/**
 * Pure domain validator for user inputs.
 * Prevents empty titles, excessive lengths, and unsafe control characters.
 */
object InputValidator {
    const val MAX_TITLE_LENGTH = 120
    const val MAX_DESCRIPTION_LENGTH = 2000
    const val MAX_REQUIREMENTS_LENGTH = 5000

    fun validateProject(name: String, description: String, requirements: String): ValidationResult {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return ValidationResult(false, "error_name_required")
        if (cleanName.length < 2) return ValidationResult(false, "error_name_short")
        if (cleanName.length > MAX_TITLE_LENGTH) return ValidationResult(false, "error_name_long")
        if (description.trim().length > MAX_DESCRIPTION_LENGTH) {
            return ValidationResult(false, "error_desc_long")
        }
        if (requirements.trim().length > MAX_REQUIREMENTS_LENGTH) {
            return ValidationResult(false, "error_req_long")
        }
        return ValidationResult(true)
    }

    fun validateTaskTitle(title: String): ValidationResult {
        val clean = title.trim()
        if (clean.isEmpty()) return ValidationResult(false, "error_task_required")
        if (clean.length > MAX_TITLE_LENGTH) return ValidationResult(false, "error_task_long")
        return ValidationResult(true)
    }

    fun sanitizeText(raw: String): String =
        raw.replace(Regex("[\\p{Cc}&&[^\\n\\t]]"), "").trim()
}

/**
 * Computes honest project progress strictly from actual saved task records.
 * Never fabricates or estimates completion percentages.
 */
object ProjectProgressCalculator {
    fun calculateCompletionPercent(taskStatuses: List<TaskStatus>): Int {
        if (taskStatuses.isEmpty()) return 0
        val doneCount = taskStatuses.count { it == TaskStatus.DONE }
        return (doneCount * 100) / taskStatuses.size
    }

    fun deriveProjectStatus(currentStatus: ProjectStatus, taskStatuses: List<TaskStatus>): ProjectStatus {
        if (currentStatus == ProjectStatus.ON_HOLD) return ProjectStatus.ON_HOLD
        if (taskStatuses.isEmpty()) return ProjectStatus.PLANNING
        val allDone = taskStatuses.all { it == TaskStatus.DONE }
        if (allDone) return ProjectStatus.COMPLETED
        val anyStarted = taskStatuses.any { it == TaskStatus.IN_PROGRESS || it == TaskStatus.DONE }
        return if (anyStarted) ProjectStatus.IN_PROGRESS else ProjectStatus.PLANNING
    }
}
