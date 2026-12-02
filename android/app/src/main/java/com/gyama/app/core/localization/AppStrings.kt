package com.gyama.app.core.localization

import com.gyama.app.core.domain.AppLanguage
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus

/**
 * Reactive bilingual string catalog (Marathi default + English).
 * Ensures instant language switching across all 12 GYAMA screens.
 */
object AppStrings {
    fun get(lang: AppLanguage, key: String): String = when (lang) {
        AppLanguage.MARATHI -> mr[key] ?: en[key] ?: key
        AppLanguage.ENGLISH -> en[key] ?: key
    }

    fun statusLabel(lang: AppLanguage, status: ProjectStatus): String = when (status) {
        ProjectStatus.PLANNING -> get(lang, "status_planning")
        ProjectStatus.IN_PROGRESS -> get(lang, "status_in_progress")
        ProjectStatus.COMPLETED -> get(lang, "status_completed")
        ProjectStatus.ON_HOLD -> get(lang, "status_on_hold")
    }

    fun taskStatusLabel(lang: AppLanguage, status: TaskStatus): String = when (status) {
        TaskStatus.TODO -> get(lang, "task_todo")
        TaskStatus.IN_PROGRESS -> get(lang, "task_in_progress")
        TaskStatus.DONE -> get(lang, "task_done")
    }

    fun priorityLabel(lang: AppLanguage, priority: ProjectPriority): String = when (priority) {
        ProjectPriority.LOW -> get(lang, "priority_low")
        ProjectPriority.MEDIUM -> get(lang, "priority_medium")
        ProjectPriority.HIGH -> get(lang, "priority_high")
    }

    private val mr = mapOf(
        "app_name" to "GYAMA",
        "tagline" to "सार्वत्रिक AI सॉफ्टवेअर व उत्पादन नियंत्रण केंद्र",
        "founder_label" to "संस्थापक: KALPESH PATIL",
        "version_label" to "आवृत्ती 1.0 · लोकल-ओन्ली",
        "enter_dashboard" to "नियंत्रण केंद्र उघडा",

        // Navigation & Screen Titles
        "nav_dashboard" to "डॅशबोर्ड",
        "nav_projects" to "प्रोजेक्ट्स",
        "nav_new_project" to "नवीन प्रोजेक्ट",
        "nav_assistant" to "AI सहाय्यक",
        "nav_agents" to "एजंट मॉनिटर",
        "nav_resources" to "मोफत संसाधने",
        "nav_quota" to "कोटा मॉनिटर",
        "nav_files" to "फाईल्स व वितरण",
        "nav_notifications" to "सूचना",
        "nav_settings" to "सेटिंग्ज",
        "nav_project_details" to "प्रोजेक्ट तपशील",
        "nav_more" to "अधिक",

        // Honest Labels
        "label_local_only" to "फक्त लोकल (LOCAL ONLY)",
        "label_not_connected" to "कनेक्ट नाही (NOT CONNECTED)",
        "label_included" to "प्रोजेक्टमध्ये समाविष्ट",

        // Dashboard
        "dashboard_welcome" to "नमस्कार, KALPESH PATIL",
        "dashboard_sub" to "तुमचे सर्व प्रोजेक्ट्स आणि कार्ये डिव्हाइसवर सुरक्षित आहेत.",
        "metric_projects" to "एकूण प्रोजेक्ट्स",
        "metric_tasks" to "एकूण कार्ये",
        "metric_completed" to "पूर्ण कार्ये",
        "metric_progress" to "एकूण प्रगती",
        "quick_actions" to "त्वरित कृती",
        "recent_projects" to "अलीकडील प्रोजेक्ट्स",
        "no_projects_title" to "अद्याप कोणताही प्रोजेक्ट नाही",
        "no_projects_desc" to "तुमचा पहिला सॉफ्टवेअर किंवा उत्पादन प्रोजेक्ट तयार करा. सर्व माहिती स्थानिक Room डेटाबेसमध्ये सुरक्षित राहील.",
        "create_first_project" to "पहिला प्रोजेक्ट तयार करा",

        // New & Edit Project
        "project_name" to "प्रोजेक्टचे नाव *",
        "project_desc" to "सविस्तर वर्णन",
        "project_req" to "आवश्यकता (Requirements)",
        "project_priority" to "प्राधान्य",
        "save_project" to "प्रोजेक्ट जतन करा",
        "update_project" to "बदल जतन करा",
        "cancel" to "रद्द करा",
        "delete" to "काढून टाका",
        "edit" to "संपादित करा",
        "confirm_delete_title" to "प्रोजेक्ट काढून टाकायचा का?",
        "confirm_delete_body" to "हा प्रोजेक्ट आणि त्यातील सर्व कार्ये कायमची काढली जातील.",

        // Tasks
        "tasks_heading" to "प्रोजेक्ट कार्ये (Tasks)",
        "add_task_hint" to "नवीन कार्य लिहा...",
        "add_task" to "कार्य जोडा",
        "no_tasks" to "या प्रोजेक्टमध्ये अद्याप कार्ये नाहीत. प्रगती मोजण्यासाठी कार्य जोडा.",
        "export_markdown" to "स्पेक (.md) एक्सपोर्ट करा",
        "exporting_spec" to "स्पेक तयार होत आहे...",
        "export_success_downloads" to "Downloads/GYAMA मध्ये यशस्वीरित्या जतन झाले:",
        "export_success_local" to "स्थानिक अ‍ॅप स्टोरेजमध्ये जतन झाले:",
        "export_failed" to "फाईल एक्सपोर्ट करताना त्रुटी आली. कृपया पुन्हा प्रयत्न करा.",
        "open_file" to "उघडा",
        "share_file" to "शेअर करा",
        "share_chooser_title" to "GYAMA फाईल शेअर करा",
        "open_chooser_title" to "GYAMA फाईल उघडा",
        "open_failed_no_app" to "ही फाईल उघडण्यासाठी कोणतेही योग्य अ‍ॅप आढळले नाही. तुम्ही फाईल शेअर करू शकता.",
        "file_missing_error" to "ही एक्सपोर्ट फाईल डिव्हाइसवर आढळली नाही.",
        "saved_in_downloads" to "Downloads/GYAMA",
        "dismiss" to "बंद करा",

        // Search & Filter
        "search_hint" to "प्रोजेक्ट शोधा...",
        "filter_all" to "सर्व",

        // Statuses
        "status_planning" to "नियोजन",
        "status_in_progress" to "सुरू आहे",
        "status_completed" to "पूर्ण",
        "status_on_hold" to "थांबवलेले",
        "task_todo" to "करायचे आहे",
        "task_in_progress" to "सुरू",
        "task_done" to "पूर्ण",
        "priority_low" to "कमी",
        "priority_medium" to "मध्यम",
        "priority_high" to "उच्च",

        // AI Assistant
        "ai_offline_title" to "AI प्रदाता कनेक्ट केलेला नाही (NOT CONNECTED)",
        "ai_offline_desc" to "GYAMA आवृत्ती 1.0 मध्ये कोणतीही सशुल्क API किंवा बाह्य AI सेवा जोडलेली नाही. GYAMA कधीही बनावट AI उत्तरे दाखवत नाही. तुम्ही येथे तुमच्या कल्पना लोकल नोट्स म्हणून जतन करू शकता.",
        "ai_input_hint" to "लोकल प्रॉम्प्ट किंवा कल्पना नोट लिहा...",
        "ai_save_note" to "नोट जतन करा",
        "ai_note_saved_notice" to "फक्त लोकल नोंद जतन झाली — कोणताही AI प्रदाता कनेक्ट नाही.",

        // Agent Monitor
        "agents_honest_banner" to "कोणताही स्वयंचलित एजंट सध्या चालू नाही. सर्व एजंट इंटरफेस भविष्यातील आवृत्तीसाठी तयार आहेत (NOT CONNECTED).",

        // Free Resources
        "resources_desc" to "शून्य-खर्च धोरण: फक्त मोफत आणि ओपन-सोर्स साधने वापरली जातात. कोणतेही बिलिंग किंवा क्रेडिट कार्ड आवश्यक नाही.",

        // Quota Monitor
        "quota_empty_title" to "कोणताही बाह्य प्रदाता कनेक्ट नाही",
        "quota_empty_desc" to "GYAMA बनावट कोटा आकडेवारी दाखवत नाही. भविष्यात मोफत AI प्रदाता जोडल्यावरच वास्तविक वापर आणि मर्यादा येथे दिसतील.",

        // Files & Deliverables
        "export_json_backup" to "संपूर्ण JSON बॅकअप तयार करा",
        "no_files_title" to "अद्याप कोणत्याही एक्सपोर्ट फाईल्स नाहीत",
        "no_files_desc" to "तुमच्या प्रोजेक्ट्सचा JSON बॅकअप किंवा Markdown स्पेक तयार करण्यासाठी वरील बटण वापरा.",

        // Notifications
        "mark_all_read" to "सर्व वाचलेले करा",
        "clear_all" to "सर्व साफ करा",
        "no_notifications" to "अद्याप कोणत्याही सूचना नाहीत.",

        // Settings
        "settings_language" to "अ‍ॅपची भाषा",
        "settings_theme" to "डार्क थीम",
        "settings_privacy" to "गोपनीयता आणि शून्य-खर्च धोरण",
        "settings_privacy_desc" to "सर्व डेटा फक्त तुमच्या फोनवर Room डेटाबेस आणि सुरक्षित प्राधान्यांमध्ये राहतो. कोणताही वैयक्तिक डेटा गोळा केला जात नाही किंवा सर्व्हरवर पाठवला जात नाही.",
        "settings_about" to "GYAMA विषयी माहिती",

        // Validation Errors
        "error_name_required" to "कृपया प्रोजेक्टचे नाव लिहा.",
        "error_name_short" to "प्रोजेक्टचे नाव किमान २ अक्षरांचे असावे.",
        "error_name_long" to "प्रोजेक्टचे नाव १२० अक्षरांपेक्षा कमी असावे.",
        "error_desc_long" to "वर्णन २००० अक्षरांपेक्षा कमी असावे.",
        "error_req_long" to "आवश्यकता ५००० अक्षरांपेक्षा कमी असाव्यात.",
        "error_task_required" to "कृपया कार्याचे नाव लिहा.",
        "error_task_long" to "कार्याचे नाव १२० अक्षरांपेक्षा कमी असावे."
    )

    private val en = mapOf(
        "app_name" to "GYAMA",
        "tagline" to "Universal AI Software & Product Development Control Center",
        "founder_label" to "Founder: KALPESH PATIL",
        "version_label" to "Version 1.0 · Local-Only",
        "enter_dashboard" to "Open Control Center",

        // Navigation & Screen Titles
        "nav_dashboard" to "Dashboard",
        "nav_projects" to "Projects",
        "nav_new_project" to "New Project",
        "nav_assistant" to "AI Assistant",
        "nav_agents" to "Agent Monitor",
        "nav_resources" to "Free Resources",
        "nav_quota" to "Quota Monitor",
        "nav_files" to "Files & Deliverables",
        "nav_notifications" to "Notifications",
        "nav_settings" to "Settings",
        "nav_project_details" to "Project Details",
        "nav_more" to "More",

        // Honest Labels
        "label_local_only" to "LOCAL ONLY",
        "label_not_connected" to "NOT CONNECTED",
        "label_included" to "INCLUDED IN PROJECT",

        // Dashboard
        "dashboard_welcome" to "Welcome, KALPESH PATIL",
        "dashboard_sub" to "All projects and tasks are stored safely on your device.",
        "metric_projects" to "Total Projects",
        "metric_tasks" to "Total Tasks",
        "metric_completed" to "Completed Tasks",
        "metric_progress" to "Overall Progress",
        "quick_actions" to "Quick Actions",
        "recent_projects" to "Recent Projects",
        "no_projects_title" to "No projects yet",
        "no_projects_desc" to "Create your first software or product project. Everything persists locally in Room SQLite.",
        "create_first_project" to "Create First Project",

        // New & Edit Project
        "project_name" to "Project Name *",
        "project_desc" to "Description",
        "project_req" to "Requirements",
        "project_priority" to "Priority",
        "save_project" to "Save Project",
        "update_project" to "Save Changes",
        "cancel" to "Cancel",
        "delete" to "Delete",
        "edit" to "Edit",
        "confirm_delete_title" to "Delete this project?",
        "confirm_delete_body" to "This project and all of its tasks will be permanently removed.",

        // Tasks
        "tasks_heading" to "Project Tasks",
        "add_task_hint" to "Add a new task...",
        "add_task" to "Add Task",
        "no_tasks" to "No tasks in this project yet. Add tasks to track real completion progress.",
        "export_markdown" to "Export Spec (.md)",
        "exporting_spec" to "Exporting spec...",
        "export_success_downloads" to "Saved to Downloads/GYAMA:",
        "export_success_local" to "Saved to local app storage:",
        "export_failed" to "Failed to export file. Please try again.",
        "open_file" to "Open",
        "share_file" to "Share",
        "share_chooser_title" to "Share GYAMA File",
        "open_chooser_title" to "Open GYAMA File",
        "open_failed_no_app" to "No app found to open this file. Try using Share instead.",
        "file_missing_error" to "This exported file could not be found on the device.",
        "saved_in_downloads" to "Downloads/GYAMA",
        "dismiss" to "Dismiss",

        // Search & Filter
        "search_hint" to "Search projects...",
        "filter_all" to "All",

        // Statuses
        "status_planning" to "Planning",
        "status_in_progress" to "In Progress",
        "status_completed" to "Completed",
        "status_on_hold" to "On Hold",
        "task_todo" to "To Do",
        "task_in_progress" to "In Progress",
        "task_done" to "Done",
        "priority_low" to "Low",
        "priority_medium" to "Medium",
        "priority_high" to "High",

        // AI Assistant
        "ai_offline_title" to "AI Provider Not Connected (NOT CONNECTED)",
        "ai_offline_desc" to "Version 1.0 includes zero paid APIs or external backends. GYAMA never fabricates AI replies. You can save local prompt notes here for future planning.",
        "ai_input_hint" to "Write a local prompt or idea note...",
        "ai_save_note" to "Save Note",
        "ai_note_saved_notice" to "Saved as local draft note — no external AI provider is connected.",

        // Agent Monitor
        "agents_honest_banner" to "No autonomous agents are running. All agent interfaces are prepared cleanly for future versions (NOT CONNECTED).",

        // Free Resources
        "resources_desc" to "Strict Zero-Cost Policy: Only free and open-source tools are used. No billing or credit card required.",

        // Quota Monitor
        "quota_empty_title" to "No external providers connected",
        "quota_empty_desc" to "GYAMA never shows fabricated quota numbers. Real usage limits will appear only after you connect a free provider in a future version.",

        // Files & Deliverables
        "export_json_backup" to "Export Full JSON Backup",
        "no_files_title" to "No exported files yet",
        "no_files_desc" to "Use the action above to generate a local JSON backup or export a project Markdown specification.",

        // Notifications
        "mark_all_read" to "Mark All Read",
        "clear_all" to "Clear All",
        "no_notifications" to "No local notifications yet.",

        // Settings
        "settings_language" to "App Language",
        "settings_theme" to "Dark Theme",
        "settings_privacy" to "Privacy & Zero-Cost Policy",
        "settings_privacy_desc" to "All data stays strictly on your device inside Room SQLite and encrypted local preferences. No telemetry or personal data is transmitted.",
        "settings_about" to "About GYAMA",

        // Validation Errors
        "error_name_required" to "Please enter a project name.",
        "error_name_short" to "Project name must be at least 2 characters.",
        "error_name_long" to "Project name must be under 120 characters.",
        "error_desc_long" to "Description must be under 2000 characters.",
        "error_req_long" to "Requirements must be under 5000 characters.",
        "error_task_required" to "Please enter a task title.",
        "error_task_long" to "Task title must be under 120 characters."
    )
}
