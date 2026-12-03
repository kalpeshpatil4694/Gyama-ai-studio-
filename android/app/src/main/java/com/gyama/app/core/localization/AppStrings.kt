package com.gyama.app.core.localization

import com.gyama.app.core.ai.AiTaskType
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

    fun taskTypeLabel(lang: AppLanguage, taskType: AiTaskType): String = when (taskType) {
        AiTaskType.GENERAL_CHAT -> get(lang, "task_general_chat")
        AiTaskType.PROJECT_PLANNING -> get(lang, "task_planning")
        AiTaskType.REQUIREMENTS_DRAFTING -> get(lang, "task_requirements")
        AiTaskType.SUMMARIZATION -> get(lang, "task_summary")
        AiTaskType.MARATHI_ASSISTANCE -> get(lang, "task_marathi")
    }

    private val mr = mapOf(
        "app_name" to "GYAMA",
        "tagline" to "सार्वत्रिक AI सॉफ्टवेअर व उत्पादन नियंत्रण केंद्र",
        "founder_label" to "संस्थापक: KALPESH PATIL",
        "version_label" to "आवृत्ती 2.1 · मल्टी-AI शून्य-खर्च",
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
        "ai_offline_title" to "अद्याप कोणताही मोफत AI प्रदाता जोडलेला नाही",
        "ai_offline_desc" to "Settings -> AI प्रदाते मध्ये Google Gemini, Groq, Cerebras, OpenRouter, Mistral, GitHub Models किंवा कस्टम HTTPS प्रदाता जोडा. GYAMA कधीही बनावट AI उत्तरे दाखवत नाही.",
        "ai_input_hint" to "लोकल प्रॉम्प्ट किंवा कल्पना नोट लिहा...",
        "ai_save_note" to "नोट जतन करा",
        "ai_note_saved_notice" to "फक्त लोकल नोंद जतन झाली — कोणताही AI प्रदाता कनेक्ट नाही.",

        // Agent Monitor
        "agents_honest_banner" to "कोणताही स्वयंचलित एजंट सध्या चालू नाही. सर्व एजंट इंटरफेस भविष्यातील आवृत्तीसाठी तयार आहेत (NOT CONNECTED).",

        // Free Resources
        "resources_desc" to "शून्य-खर्च धोरण: फक्त मोफत ओपन-सोर्स साधने आणि पडताळलेले मोफत-टियर AI APIs वापरले जातात. बिलिंग किंवा क्रेडिट कार्ड आवश्यक नाही.",

        // Quota Monitor
        "quota_empty_title" to "अद्याप कोणताही AI वापर नोंदवलेला नाही",
        "quota_empty_desc" to "GYAMA बनावट कोटा आकडेवारी दाखवत नाही. Settings मध्ये मोफत AI प्रदाता जोडल्यावर प्रत्यक्ष विनंत्या, टोकन्स आणि रेट-लिमिट येथे दिसतील.",

        // Files & Deliverables
        "export_json_backup" to "प्रोजेक्ट्स व कार्ये बॅकअप (JSON) एक्सपोर्ट करा",
        "backup_scope_notice" to "हा बॅकअप फक्त प्रोजेक्ट्स आणि कार्ये समाविष्ट करतो. AI प्रदाता सेटिंग्ज, चॅट इतिहास आणि एन्क्रिप्टेड API Keys यात कधीही निर्यात केल्या जात नाहीत.",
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
        "settings_privacy_desc" to "तुमचे सर्व प्रोजेक्ट्स फोनवर Room डेटाबेसमध्ये राहतात. API Keys Android EncryptedSharedPreferences मध्ये एन्क्रिप्ट होऊन फक्त तुम्ही निवडलेल्या HTTPS AI प्रदात्यांनाच पाठवल्या जातात.",
        "settings_about" to "GYAMA विषयी माहिती",

        // Validation Errors
        "error_name_required" to "कृपया प्रोजेक्टचे नाव लिहा.",
        "error_name_short" to "प्रोजेक्टचे नाव किमान २ अक्षरांचे असावे.",
        "error_name_long" to "प्रोजेक्टचे नाव १२० अक्षरांपेक्षा कमी असावे.",
        "error_desc_long" to "वर्णन २००० अक्षरांपेक्षा कमी असावे.",
        "error_req_long" to "आवश्यकता ५००० अक्षरांपेक्षा कमी असाव्यात.",
        "error_task_required" to "कृपया कार्याचे नाव लिहा.",
        "error_task_long" to "कार्याचे नाव १२० अक्षरांपेक्षा कमी असावे.",

        // Phase 2.1 — Multi-AI Provider & Model Management
        "nav_ai_providers" to "AI प्रदाते व मॉडेल्स",
        "nav_knowledge" to "ऑपरेशनल अनुभव",
        "ai_manage_providers" to "AI प्रदाते व API Keys व्यवस्थापित करा",
        "ai_manage_providers_sub" to "Google Gemini, Groq, Cerebras, OpenRouter, Mistral, GitHub Models किंवा कस्टम HTTPS प्रदाता जोडा.",
        "ai_add_custom_provider" to "कस्टम प्रदाता जोडा",
        "ai_setup_guide" to "API Key कशी तयार करावी (मार्गदर्शक)",
        "ai_open_key_portal" to "API Key पोर्टल उघडा",
        "ai_open_docs" to "अधिकृत डॉक्स",
        "ai_api_keys_section" to "API Keys (डिव्हाइसवर एन्क्रिप्टेड)",
        "ai_add_key" to "API Key जोडा",
        "ai_replace_key" to "बदला",
        "ai_key_nickname" to "कीचे नाव (उदा. मोफत की १)",
        "ai_key_secret_hint" to "API Key येथे पेस्ट करा...",
        "ai_key_security_note" to "कच्ची API Key फक्त Android EncryptedSharedPreferences मध्ये जतन होते; ती बॅकअप, लॉग किंवा Room मध्ये कधीही जात नाही. नेहमी बिलिंगशिवाय मोफत की वापरा.",
        "ai_models_section" to "मॉडेल्स (स्वयंचलित शोध किंवा मॅन्युअल)",
        "ai_discover_models" to "मॉडेल्स शोधा",
        "ai_add_manual_model" to "मॉडेल ID जोडा",
        "ai_model_id_hint" to "मॉडेल ID (उदा. gemini-2.5-flash)",
        "ai_model_name_hint" to "प्रदर्शन नाव (पर्यायी)",
        "ai_test_connection" to "कनेक्शन तपासा",
        "ai_set_default" to "डिफॉल्ट करा",
        "ai_default_badge" to "डिफॉल्ट",
        "ai_enabled" to "सुरू",
        "ai_paused" to "तात्पुरते थांबवलेले",
        "ai_unknown_cost_warning" to "कस्टम प्रदात्याची किंमत स्थिती UNKNOWN आहे. मोफत मर्यादा खात्री केल्यावरच सुरू करा.",
        "ai_approve_unknown_cost" to "मोफत टियर खात्री झाली — या प्रदात्याला परवानगी द्या",
        "ai_provider_name_label" to "प्रदात्याचे नाव *",
        "ai_base_url_label" to "HTTPS Base URL *",
        "ai_models_endpoint_label" to "Models Endpoint (पर्यायी, उदा. /models)",
        "ai_initial_model_label" to "पहिले Model ID *",
        "ai_api_format_label" to "API प्रोटोकॉल",
        "ai_auth_type_label" to "प्रमाणीकरण पद्धत",
        "ai_custom_auth_header_label" to "कस्टम Auth Header नाव",
        "ai_custom_headers_label" to "गैर-गोपनीय Headers (पर्यायी, Key: Value)",
        "ai_auto_routing" to "ऑटो शून्य-खर्च राउटिंग",
        "ai_send_prompt" to "पाठवा",
        "ai_prompt_hint" to "GYAMA AI ला प्रश्न विचारा...",
        "ai_clear_chat" to "चॅट साफ करा",
        "ai_ready_providers" to "तयार AI प्रदाते",
        "ai_connected_count" to "कनेक्टेड प्रदाते",
        "ai_no_ready_provider" to "अद्याप कोणताही मोफत AI प्रदाता सक्रिय नाही. कृपया Settings -> AI प्रदाते मध्ये API Key जोडा.",
        "ai_all_providers_failed" to "सर्व सक्रिय AI प्रदात्यांवर विनंती अयशस्वी झाली.",
        "ai_empty_prompt" to "कृपया संदेश लिहा.",
        "ai_test_success" to "कनेक्शन यशस्वी!",
        "ai_test_failed" to "कनेक्शन तपासणी अयशस्वी",
        "ai_models_discovered" to "नवीन मॉडेल्स सापडली",
        "ai_discovery_failed" to "मॉडेल शोध अयशस्वी",
        "ai_key_saved" to "API Key सुरक्षितपणे जतन झाली",
        "ai_key_replaced" to "API Key अद्ययावत झाली",
        "ai_key_deleted" to "API Key काढून टाकली",
        "ai_model_added" to "मॉडेल जोडले गेले",
        "ai_default_model_updated" to "डिफॉल्ट मॉडेल अद्ययावत झाले",
        "ai_custom_provider_added" to "कस्टम प्रदाता जोडला गेला",
        "ai_provider_deleted" to "कस्टम प्रदाता काढला",
        "err_api_key_invalid" to "कृपया वैध API Key प्रविष्ट करा (किमान ८ अक्षरे).",
        "err_provider_name_invalid" to "प्रदात्याचे नाव किमान २ अक्षरांचे असावे.",
        "err_provider_url_required" to "कृपया HTTPS Base URL प्रविष्ट करा.",
        "err_provider_url_invalid" to "URL स्वरूप वैध नाही.",
        "err_provider_https_only" to "सुरक्षेसाठी फक्त HTTPS URLs स्वीकारल्या जातात.",
        "err_provider_host_blocked" to "लोकल/खाजगी नेटवर्क होस्ट अवरोधित आहेत.",
        "err_provider_header_invalid" to "कस्टम हेडर स्वरूप अवैध आहे (Key: Value वापरा).",
        "err_model_id_required" to "कृपया वैध Model ID प्रविष्ट करा.",
        "quota_real_header" to "प्रत्यक्ष वापर आणि प्रदाता स्थिती (कोणतेही बनावट आकडे नाहीत)",
        "quota_requests_est" to "स्थानिक विनंत्या (अंदाज)",
        "quota_tokens_rep" to "प्रदात्याने कळवलेले टोकन्स",
        "quota_verified_date" to "शेवटची पडताळणी",
        "knowledge_empty_title" to "अद्याप कोणतीही ऑपरेशनल नोंद नाही",
        "knowledge_empty_desc" to "AI विनंत्या आणि फॉलबॅक निकाल येथे सुरक्षितपणे नोंदवले जातात (कोणत्याही API Key शिवाय).",
        "knowledge_verified" to "संस्थापक पडताळणीकृत",
        "task_general_chat" to "सामान्य चॅट",
        "task_planning" to "प्रोजेक्ट नियोजन",
        "task_requirements" to "आवश्यकता मसुदा",
        "task_summary" to "सारांश",
        "task_marathi" to "मराठी सहाय्य",

        // Security & Zero-Cost Policy Hardening
        "operation_failed" to "क्रिया पूर्ण करताना त्रुटी आली. कृपया पुन्हा प्रयत्न करा.",
        "ai_operation_failed" to "AI विनंती किंवा सेटिंग अद्ययावत करताना त्रुटी आली.",
        "err_secure_storage_unavailable" to "या डिव्हाइसवर Android EncryptedSharedPreferences उपलब्ध नाही. सुरक्षेसाठी API Keys साध्या टेक्स्टमध्ये कधीही जतन केल्या जात नाहीत.",
        "err_provider_protocol_unsupported" to "हा API प्रोटोकॉल अद्याप समर्थित नाही. फक्त OpenAI-compatible किंवा Gemini-compatible निवडा.",
        "err_provider_dns_failed" to "होस्टचे DNS पत्ते पडताळता आले नाहीत किंवा ते खाजगी नेटवर्कवर निर्देशित करतात.",
        "err_provider_redirect_blocked" to "सुरक्षेसाठी HTTP रीडायरेक्ट अवरोधित आहेत.",
        "ai_capability_unsupported" to "निवडलेले मॉडेल किंवा अ‍ॅप क्षमता (Vision/Tools) अद्याप कार्यान्वित नाही.",
        "ai_test_free_inference" to "मोफत चाचणी (1 टोकन)",
        "ai_inference_test_success" to "मोफत मॉडेल चाचणी यशस्वी!",
        "ai_inference_test_failed" to "मोफत मॉडेल चाचणी अयशस्वी",
        "ai_model_added_unverified" to "मॉडेल जोडले गेले, परंतु त्याची मोफत स्थिती पडताळलेली नाही — शून्य-खर्च धोरणानुसार स्वयंचलित राउटिंगपासून अवरोधित राहील.",
        "ai_missing_secret_warning" to "एन्क्रिप्टेड की गहाळ आहे — कृपया पुन्हा प्रविष्ट करा किंवा काढून टाका.",
        "ai_verified_free_badge" to "पडताळलेले मोफत (ZERO-COST)",
        "ai_unverified_blocked_badge" to "तपासणी प्रलंबित (UNKNOWN · CHECKING)",
        "ai_paid_blocked_badge" to "सशुल्क — मंजुरी आवश्यक",
        "ai_target_preview_prefix" to "सक्रिय लक्ष्य:",
        "ai_zero_cost_guard_note" to "कठोर शून्य-खर्च धोरण: फक्त पडताळलेली मोफत मॉडेल्स, वैध सबस्क्रिप्शन किंवा क्रेडिट्स वापरली जातात. अनधिकृत सशुल्क वापर नेहमी बंद असतो.",
        "ai_universal_key_title" to "एकच API Key पेस्ट करा (स्वयंचलित ओळख व मॉडेल शोध)",
        "ai_universal_key_sub" to "कोणतीही AI API Key पेस्ट करा — GYAMA प्रदाता ओळखतो, की तपासतो, मॉडेल्स शोधतो आणि मोफत कोटा व किंमत वर्गीकरण करतो.",
        "ai_universal_onboard_btn" to "की ओळखा, तपासा आणि मॉडेल्स शोधा",
        "ai_universal_onboard_success" to "प्रदाता ओळखला व मॉडेल्स वर्गीकृत झाली!",
        "ai_add_key_first_hint" to "कनेक्शन तपासण्यासाठी प्रथम API Key जोडा.",
        "ai_refresh_models" to "मॉडेल्स रिफ्रेश करा",
        "ai_test_model" to "मॉडेल तपासा",
        "ai_view_quota" to "कोटा पहा",
        "ai_update_pricing" to "किंमत अद्ययावत करा",
        "ai_edit_entitlement" to "प्लॅन / क्रेडिट्स",
        "ai_paid_policy" to "सशुल्क मर्यादा",
        "ai_paid_policy_enabled" to "सशुल्क वापर मर्यादेसह सुरू झाला",
        "ai_paid_policy_disabled" to "सर्व सशुल्क वापर तात्काळ बंद केला",
        "ai_kill_paid_btn" to "सर्व सशुल्क वापर बंद करा",
        "ai_pricing_updated" to "मॉडेल किंमत अद्ययावत झाली",
        "ai_entitlement_saved" to "प्लॅन / क्रेडिट नोंद जतन झाली",
        "ai_billable_test_title" to "सशुल्क किंवा अज्ञात-खर्च मॉडेल चाचणी",
        "ai_billable_test_body" to "या मॉडेलच्या चाचणीमुळे टोकन्स वापरले जाऊन शुल्क लागू शकते. तुम्हाला किमान (8 टोकन) चाचणी पुढे न्यायची आहे का?",
        "ai_confirm_paid_test" to "होय, चाचणी चालवा",
        "ai_intelligence_summary" to "मॉडेल बुद्धिमत्ता सारांश",
        "ai_filter_all" to "सर्व",
        "ai_filter_active" to "सक्रिय",
        "ai_filter_checking" to "तपासणी / अज्ञात",
        "ai_filter_rate_limited" to "रेट-मर्यादित",
        "ai_filter_unavailable" to "अवरोधित / अनुपलब्ध",
        "ai_filter_paid" to "सशुल्क / क्रेडिट्स",
        "ai_state_active" to "सक्रिय (प्रत्यक्ष चाचणी यशस्वी)",
        "ai_state_checking" to "तपासणी प्रलंबित (अद्याप चाचणी नाही)",
        "ai_state_blocked" to "अवरोधित / निवृत्त",
        "ai_state_temp_unavailable" to "तात्पुरते अनुपलब्ध (पुनःप्रयत्न शक्य)",
        "ai_state_rate_limited" to "रेट-मर्यादित (कूलडाउन सुरू)",
        "ai_state_invalid_key" to "अवैध की / प्रमाणीकरण त्रुटी",
        "ai_state_unknown_cost" to "अज्ञात किंमत (शून्य-खर्च अवरोध)",
        "ai_state_quota_not_exposed" to "कोटा उघड नाही (QUOTA NOT EXPOSED)",
        "ai_state_unsupported" to "चॅट-असमर्थित क्षमता",
        "ai_state_paid_required" to "सशुल्क — मंजुरी आवश्यक",
        "ai_routing_eligible" to "राउटिंग: पात्र",
        "ai_routing_blocked" to "राउटिंग: अवरोधित",
        "ai_retry_yes" to "पुनःप्रयत्न: होय",
        "ai_retry_no" to "पुनःप्रयत्न: नाही",
        "ai_verify_inference" to "चाचणी (8 टोकन)",
        "ai_untested" to "अद्याप चाचणी नाही",
        "ai_no_filtered_models" to "या फिल्टरसाठी कोणतेही मॉडेल आढळले नाही."
    )

    private val en = mapOf(
        "app_name" to "GYAMA",
        "tagline" to "Universal AI Software & Product Development Control Center",
        "founder_label" to "Founder: KALPESH PATIL",
        "version_label" to "Version 2.1 · Multi-AI Zero-Cost",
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
        "ai_offline_title" to "No Free AI Provider Configured Yet",
        "ai_offline_desc" to "Connect any free-tier provider (Google Gemini, Groq, Cerebras, OpenRouter, Mistral, GitHub Models, or a custom HTTPS provider) in Settings -> AI Providers. GYAMA never fabricates AI replies.",
        "ai_input_hint" to "Write a local prompt or idea note...",
        "ai_save_note" to "Save Note",
        "ai_note_saved_notice" to "Saved as local draft note — no external AI provider is connected.",

        // Agent Monitor
        "agents_honest_banner" to "No autonomous agents are running. All agent interfaces are prepared cleanly for future versions (NOT CONNECTED).",

        // Free Resources
        "resources_desc" to "Strict Zero-Cost Policy: Only free and open-source tools and verified free-tier AI APIs are used. No billing or credit card required.",

        // Quota Monitor
        "quota_empty_title" to "No AI usage recorded yet",
        "quota_empty_desc" to "GYAMA never shows fabricated quota numbers. Configure a free AI provider in Settings to track real local request counts, provider-reported tokens, and live rate-limit headers.",

        // Files & Deliverables
        "export_json_backup" to "Export Projects & Tasks Backup (JSON)",
        "backup_scope_notice" to "This JSON backup exports Projects & Tasks only. AI provider configs, chat history, and encrypted API keys are never exported.",
        "no_files_title" to "No exported files yet",
        "no_files_desc" to "Use the action above to generate a local Projects & Tasks JSON backup or export a project Markdown specification.",

        // Notifications
        "mark_all_read" to "Mark All Read",
        "clear_all" to "Clear All",
        "no_notifications" to "No local notifications yet.",

        // Settings
        "settings_language" to "App Language",
        "settings_theme" to "Dark Theme",
        "settings_privacy" to "Privacy & Zero-Cost Policy",
        "settings_privacy_desc" to "All projects stay strictly on your device in Room SQLite. API keys are encrypted locally using Android EncryptedSharedPreferences and sent only to the HTTPS AI providers you explicitly configure.",
        "settings_about" to "About GYAMA",

        // Validation Errors
        "error_name_required" to "Please enter a project name.",
        "error_name_short" to "Project name must be at least 2 characters.",
        "error_name_long" to "Project name must be under 120 characters.",
        "error_desc_long" to "Description must be under 2000 characters.",
        "error_req_long" to "Requirements must be under 5000 characters.",
        "error_task_required" to "Please enter a task title.",
        "error_task_long" to "Task title must be under 120 characters.",

        // Phase 2.1 — Multi-AI Provider & Model Management
        "nav_ai_providers" to "AI Providers & Models",
        "nav_knowledge" to "Operational Knowledge",
        "ai_manage_providers" to "Manage AI Providers & API Keys",
        "ai_manage_providers_sub" to "Configure Google Gemini, Groq, Cerebras, OpenRouter, Mistral, GitHub Models, or add any custom HTTPS provider.",
        "ai_add_custom_provider" to "Add Custom Provider",
        "ai_setup_guide" to "API Key Setup Guide",
        "ai_open_key_portal" to "Open API Key Portal",
        "ai_open_docs" to "Official Docs",
        "ai_api_keys_section" to "API Keys (Encrypted on Device)",
        "ai_add_key" to "Add API Key",
        "ai_replace_key" to "Replace",
        "ai_key_nickname" to "Key Nickname (e.g. Free Key 1)",
        "ai_key_secret_hint" to "Paste API key here...",
        "ai_key_security_note" to "Raw API keys are stored ONLY in Android EncryptedSharedPreferences — never in Room SQLite, logs, or exports. Always use zero-billing free keys.",
        "ai_models_section" to "Models (Auto-Discover or Manual)",
        "ai_discover_models" to "Discover Models",
        "ai_add_manual_model" to "Add Model ID",
        "ai_model_id_hint" to "Model ID (e.g. gemini-2.5-flash)",
        "ai_model_name_hint" to "Display Name (optional)",
        "ai_test_connection" to "Test Connection",
        "ai_set_default" to "Set Default",
        "ai_default_badge" to "DEFAULT",
        "ai_enabled" to "Enabled",
        "ai_paused" to "Paused",
        "ai_unknown_cost_warning" to "Custom provider has UNKNOWN cost status. Confirm free-tier limits before approving execution.",
        "ai_approve_unknown_cost" to "I verified free tier — Allow this provider",
        "ai_provider_name_label" to "Provider Name *",
        "ai_base_url_label" to "HTTPS Base URL *",
        "ai_models_endpoint_label" to "Models Endpoint (optional, e.g. /models)",
        "ai_initial_model_label" to "Initial Model ID *",
        "ai_api_format_label" to "API Protocol",
        "ai_auth_type_label" to "Auth Method",
        "ai_custom_auth_header_label" to "Custom Auth Header Name",
        "ai_custom_headers_label" to "Non-Secret Headers (optional, Key: Value)",
        "ai_auto_routing" to "Auto Zero-Cost Routing",
        "ai_send_prompt" to "Send",
        "ai_prompt_hint" to "Ask GYAMA AI anything...",
        "ai_clear_chat" to "Clear Chat",
        "ai_ready_providers" to "Ready AI Providers",
        "ai_connected_count" to "Connected Providers",
        "ai_no_ready_provider" to "No free-tier AI provider is ready yet. Add an API key in Settings -> AI Providers.",
        "ai_all_providers_failed" to "Request failed across all eligible AI providers.",
        "ai_empty_prompt" to "Please enter a message.",
        "ai_test_success" to "Connection verified!",
        "ai_test_failed" to "Connection test failed",
        "ai_models_discovered" to "Models discovered",
        "ai_discovery_failed" to "Model discovery failed",
        "ai_key_saved" to "API key encrypted & saved",
        "ai_key_replaced" to "API key replaced",
        "ai_key_deleted" to "API key removed",
        "ai_model_added" to "Model added",
        "ai_default_model_updated" to "Default model updated",
        "ai_custom_provider_added" to "Custom provider added",
        "ai_provider_deleted" to "Custom provider removed",
        "err_api_key_invalid" to "Please enter a valid API key (minimum 8 characters).",
        "err_provider_name_invalid" to "Provider name must be at least 2 characters.",
        "err_provider_url_required" to "Please enter an HTTPS Base URL.",
        "err_provider_url_invalid" to "URL format is invalid.",
        "err_provider_https_only" to "Only HTTPS URLs are allowed for security.",
        "err_provider_host_blocked" to "Local/private network hosts are blocked.",
        "err_provider_header_invalid" to "Invalid custom header format (use Key: Value).",
        "err_model_id_required" to "Please enter a valid Model ID.",
        "quota_real_header" to "Real Usage & Provider Status (No Fabricated Metrics)",
        "quota_requests_est" to "Local Requests (Est.)",
        "quota_tokens_rep" to "Provider-Reported Tokens",
        "quota_verified_date" to "Last Verified",
        "knowledge_empty_title" to "No operational entries yet",
        "knowledge_empty_desc" to "Live AI executions and automatic fallback outcomes are recorded here locally (with zero API keys stored).",
        "knowledge_verified" to "Founder Verified",
        "task_general_chat" to "General Chat",
        "task_planning" to "Project Planning",
        "task_requirements" to "Requirements",
        "task_summary" to "Summary",
        "task_marathi" to "Marathi Assist",

        // Security & Zero-Cost Policy Hardening
        "operation_failed" to "Operation failed. Please try again.",
        "ai_operation_failed" to "Failed to complete AI configuration or request.",
        "err_secure_storage_unavailable" to "Encrypted key storage (Android Keystore) is unavailable on this device. GYAMA refuses to store API keys in plaintext.",
        "err_provider_protocol_unsupported" to "This API protocol is not implemented. Choose OpenAI-compatible or Gemini-compatible.",
        "err_provider_dns_failed" to "Host DNS could not be verified or resolved to a private/blocked network.",
        "err_provider_redirect_blocked" to "HTTP redirects are blocked for security.",
        "ai_capability_unsupported" to "Requested capability (Vision/Tools) is not implemented in this version.",
        "ai_test_free_inference" to "Test Free Inference",
        "ai_inference_test_success" to "Verified-free inference succeeded!",
        "ai_inference_test_failed" to "Free inference test failed",
        "ai_model_added_unverified" to "Model saved as UNKNOWN COST — blocked from automatic routing under the strict zero-cost policy.",
        "ai_missing_secret_warning" to "Encrypted secret missing on device — re-enter or delete this key.",
        "ai_verified_free_badge" to "VERIFIED FREE (ZERO-COST)",
        "ai_unverified_blocked_badge" to "UNKNOWN · CHECKING",
        "ai_paid_blocked_badge" to "PAID · APPROVAL REQUIRED",
        "ai_target_preview_prefix" to "Active Target:",
        "ai_zero_cost_guard_note" to "Zero-Unauthorized-Billing Policy: Free quota, verified subscriptions, and credits are prioritized. Paid usage remains disabled unless explicitly authorized with a cap.",
        "ai_universal_key_title" to "Quick Setup: Paste Any AI API Key",
        "ai_universal_key_sub" to "Paste any provider API key — GYAMA identifies the provider, validates securely, discovers models, and classifies free quota vs paid status.",
        "ai_universal_onboard_btn" to "Detect, Validate & Discover",
        "ai_universal_onboard_success" to "Provider detected & models classified!",
        "ai_add_key_first_hint" to "Add an API key first to test connection.",
        "ai_refresh_models" to "Refresh Models",
        "ai_test_model" to "Test Model",
        "ai_view_quota" to "View Quota",
        "ai_update_pricing" to "Update Pricing",
        "ai_edit_entitlement" to "Edit Entitlement",
        "ai_paid_policy" to "Paid Policy",
        "ai_paid_policy_enabled" to "Paid usage authorized with spending cap",
        "ai_paid_policy_disabled" to "All paid usage disabled immediately",
        "ai_kill_paid_btn" to "Disable All Paid Usage",
        "ai_pricing_updated" to "Model pricing updated",
        "ai_entitlement_saved" to "Account entitlement saved",
        "ai_billable_test_title" to "Confirm Billable / Unverified Test",
        "ai_billable_test_body" to "Testing this model may consume tokens or incur charges on your provider account. Run a minimal 8-token execution test?",
        "ai_confirm_paid_test" to "Run Test",
        "ai_intelligence_summary" to "Model Intelligence Summary",
        "ai_filter_all" to "All",
        "ai_filter_active" to "Active",
        "ai_filter_checking" to "Checking",
        "ai_filter_rate_limited" to "Rate Limited",
        "ai_filter_unavailable" to "Blocked / Unavailable",
        "ai_filter_paid" to "Paid / Credits",
        "ai_state_active" to "ACTIVE (INFERENCE VERIFIED)",
        "ai_state_checking" to "CHECKING (NOT VERIFIED YET)",
        "ai_state_blocked" to "BLOCKED",
        "ai_state_temp_unavailable" to "TEMPORARILY UNAVAILABLE",
        "ai_state_rate_limited" to "RATE LIMITED",
        "ai_state_invalid_key" to "INVALID CREDENTIALS",
        "ai_state_unknown_cost" to "UNKNOWN COST",
        "ai_state_quota_not_exposed" to "QUOTA NOT EXPOSED",
        "ai_state_unsupported" to "UNSUPPORTED CAPABILITY",
        "ai_state_paid_required" to "PAID APPROVAL REQUIRED",
        "ai_routing_eligible" to "Routing: Eligible",
        "ai_routing_blocked" to "Routing: Blocked",
        "ai_retry_yes" to "Retry: Yes",
        "ai_retry_no" to "Retry: No",
        "ai_verify_inference" to "Verify Inference",
        "ai_untested" to "Untested",
        "ai_no_filtered_models" to "No models match this filter."
    )
}
