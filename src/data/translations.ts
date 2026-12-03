import { AppLanguage, ProjectPriority, ProjectStatus, TaskStatus } from '../types/gyama';

export const TRANSLATIONS = {
  mr: {
    appName: 'GYAMA',
    tagline: 'सार्वत्रिक AI सॉफ्टवेअर व उत्पादन नियंत्रण केंद्र',
    founderLabel: 'संस्थापक: KALPESH PATIL',
    versionMeta: 'आवृत्ती 2.1 · वेब नियंत्रण केंद्र (ब्राउझर लोकल · Android शी ऑटो-सिंक नाही)',
    enterControlCenter: 'नियंत्रण केंद्र उघडा',
    downloadAndroidZip: 'Android प्रोजेक्ट (.zip) डाउनलोड करा',

    // 12 Screens
    navSplash: 'स्प्लॅश स्क्रीन',
    navDashboard: 'संस्थापक डॅशबोर्ड',
    navNewProject: 'नवीन प्रोजेक्ट',
    navAssistant: 'AI सहाय्यक',
    navProjects: 'प्रोजेक्ट्स',
    navProjectDetails: 'प्रोजेक्ट तपशील',
    navAiProviders: 'AI प्रदाते व मॉडेल्स',
    navAgents: 'एजंट मॉनिटर',
    navResources: 'मोफत संसाधने',
    navQuota: 'कोटा मॉनिटर',
    navFiles: 'फाईल्स, APK व वितरण',
    navNotifications: 'सूचना',
    navSettings: 'सेटिंग्ज',

    // Honest system labels
    localOnly: 'LOCAL ONLY',
    notConnected: 'NOT CONNECTED',
    includedInProject: 'प्रोजेक्टमध्ये समाविष्ट',
    futureModule: 'भविष्यातील मॉड्यूल',

    // Dashboard
    welcomeHeading: 'नमस्कार, KALPESH PATIL',
    welcomeSub: 'तुमचे सर्व प्रोजेक्ट्स आणि कार्ये स्थानिकरीत्या सुरक्षित आहेत. कोणतीही सशुल्क सेवा जोडलेली नाही.',
    metricProjects: 'एकूण प्रोजेक्ट्स',
    metricTasks: 'एकूण कार्ये',
    metricCompleted: 'पूर्ण कार्ये',
    metricProgress: 'वास्तविक प्रगती',
    quickActionsTitle: 'त्वरित कृती',
    recentProjectsTitle: 'अलीकडील प्रोजेक्ट्स',
    viewAllProjects: 'सर्व प्रोजेक्ट्स पहा',
    androidBannerTitle: 'GYAMA नेटिव्ह Android अ‍ॅप (Kotlin + Jetpack Compose) तयार आहे',
    androidBannerDesc: 'संपूर्ण Android सोर्स कोड, Room डेटाबेस, १२ स्क्रीन्स, युनिट चाचण्या आणि मोफत GitHub Actions APK बिल्ड स्क्रिप्ट डाउनलोड करण्यासाठी तयार आहेत.',
    openAndroidHub: 'Android सोर्स व APK मार्गदर्शिका उघडा',

    // Empty states
    noProjectsTitle: 'अद्याप कोणताही प्रोजेक्ट तयार केलेला नाही',
    noProjectsDesc: 'तुमचा पहिला सॉफ्टवेअर किंवा उत्पादन प्रोजेक्ट जोडा. सर्व माहिती डिव्हाइसवर सुरक्षित राहील आणि अ‍ॅप पुन्हा उघडल्यावरही जशीच्या तशी दिसेल.',
    createFirstProject: 'पहिला प्रोजेक्ट तयार करा',
    noSearchMatches: 'शोध किंवा फिल्टरशी जुळणारा कोणताही प्रोजेक्ट आढळला नाही.',
    clearFilters: 'फिल्टर साफ करा',

    // New / Edit Project
    newProjectSubtitle: 'नवीन सॉफ्टवेअर किंवा उत्पादनाची माहिती भरा. सर्व तपशील स्थानिक स्टोरेजमध्ये जतन होतील.',
    fieldName: 'प्रोजेक्टचे नाव *',
    fieldNamePlaceholder: 'उदा. GYAMA Smart Retail App',
    fieldDesc: 'सविस्तर वर्णन',
    fieldDescPlaceholder: 'हा प्रोजेक्ट काय करतो आणि कोणासाठी आहे...',
    fieldReq: 'आवश्यकता (Requirements)',
    fieldReqPlaceholder: 'प्रमुख वैशिष्ट्ये, स्क्रीन्स किंवा नियम प्रत्येक ओळीवर लिहा...',
    fieldPriority: 'प्राधान्य पातळी',
    fieldStatus: 'प्रोजेक्ट स्थिती',
    saveProject: 'प्रोजेक्ट जतन करा',
    saveChanges: 'बदल जतन करा',
    cancel: 'रद्द करा',
    edit: 'संपादित करा',
    delete: 'काढून टाका',
    backToProjects: 'प्रोजेक्ट्सकडे परत जा',

    // Delete confirm
    confirmDeleteTitle: 'प्रोजेक्ट कायमचा काढून टाकायचा का?',
    confirmDeleteBody: 'हा प्रोजेक्ट आणि त्यामधील सर्व कार्ये कायमची काढली जातील. ही कृती पूर्ववत करता येणार नाही.',

    // Tasks
    tasksHeading: 'प्रोजेक्ट कार्ये (Tasks)',
    tasksSub: 'प्रगतीची टक्केवारी फक्त तुमच्या वास्तविक पूर्ण झालेल्या कार्यांवर आधारित असते.',
    addTaskPlaceholder: 'नवीन कार्याचे नाव लिहा...',
    addTaskBtn: 'कार्य जोडा',
    noTasksYet: 'या प्रोजेक्टमध्ये अद्याप कोणतेही कार्य जोडलेले नाही. वास्तविक प्रगती मोजण्यासाठी पहिले कार्य जोडा.',
    exportMarkdownBtn: 'स्पेक (.md) एक्सपोर्ट करा',

    // Search & filter
    searchPlaceholder: 'प्रोजेक्टचे नाव, वर्णन किंवा आवश्यकता शोधा...',
    filterAll: 'सर्व',

    // Status & Priority labels
    statusPLANNING: 'नियोजन',
    statusIN_PROGRESS: 'सुरू आहे',
    statusCOMPLETED: 'पूर्ण',
    statusON_HOLD: 'थांबवलेले',
    taskTODO: 'करायचे आहे',
    taskIN_PROGRESS: 'सुरू',
    taskDONE: 'पूर्ण',
    priorityLOW: 'कमी',
    priorityMEDIUM: 'मध्यम',
    priorityHIGH: 'उच्च',

    // AI Assistant
    aiBannerTitle: 'AI प्रदाता कनेक्ट केलेला नाही — NOT CONNECTED',
    aiBannerDesc: 'GYAMA आवृत्ती 1.0 शून्य-खर्च धोरण पाळते आणि यात कोणतीही सशुल्क API किंवा लपवलेली API Key नाही. GYAMA कधीही बनावट AI उत्तरे तयार करत नाही. भविष्यातील नियोजनासाठी तुम्ही येथे तुमचे प्रॉम्प्ट आणि कल्पना LOCAL ONLY नोट्स म्हणून सुरक्षित ठेवू शकता.',
    aiEmptyNotes: 'अद्याप कोणत्याही स्थानिक प्रॉम्प्ट नोट्स जतन केलेल्या नाहीत.',
    aiInputPlaceholder: 'तुमची कल्पना किंवा भविष्यातील AI प्रॉम्प्ट येथे लिहा...',
    aiSaveNoteBtn: 'लोकल नोट जतन करा',
    aiNoteSavedFooter: 'फक्त लोकल नोंद जतन झाली · कोणताही बाह्य AI प्रदाता कनेक्ट नाही',

    // Agent Monitor
    agentsBannerTitle: 'स्वयंचलित AI एजंट्स सध्या बंद आहेत — NOT CONNECTED',
    agentsBannerDesc: 'आवृत्ती 1.0 मध्ये सर्व एजंट इंटरफेस भविष्यातील विस्तारासाठी तयार केलेले आहेत. कोणताही बनावट लॉग किंवा खोटे काम दाखवले जात नाही.',

    // Free Resources
    resourcesHeading: 'शून्य-खर्च आणि ओपन-सोर्स संसाधने',
    resourcesDesc: 'GYAMA मध्ये कोणतीही सशुल्क सेवा, बिलिंग किंवा क्रेडिट कार्ड वापरलेले नाही. खालील प्रत्येक साधनाची वास्तविक स्थिती स्पष्टपणे दाखवली आहे.',

    // Quota Monitor
    quotaEmptyTitle: 'कोणताही बाह्य AI प्रदाता कनेक्ट केलेला नाही (0 Providers)',
    quotaEmptyDesc: 'GYAMA कधीही बनावट कोटा, टोकन्स किंवा वापर टक्केवारी दाखवत नाही. भविष्यात जेव्हा तुम्ही मोफत Gemini API किंवा स्थानिक मॉडेल जोडाल, तेव्हाच वास्तविक कोटा डेटा येथे दिसेल.',
    quotaProvidersLabel: 'कनेक्ट केलेले प्रदाते',
    quotaBillingLabel: 'बिलिंग / खर्च',
    quotaBillingValue: '₹0 (बंद)',

    // Files, Android & Deliverables
    androidHubTab: 'नेटिव्ह Android सोर्स व APK',
    exportsTab: 'लोकल बॅकअप व एक्सपोर्ट्स',
    androidFilesCount: 'तयार Android प्रोजेक्ट फाईल्स',
    androidBuildStatusTitle: 'बिल्ड आणि चाचणी स्थिती (स्पष्ट माहिती)',
    androidBuildStatusBody: 'सध्याच्या वेब-आधारित AI Studio वातावरणात Java / Android SDK उपलब्ध नसल्याने Gradle बिल्ड आणि APK येथे थेट चालवता आला नाही. अधिकृत रिपॉझिटरी kalpeshpatil4694/Gyama-ai-studio- (branch: main) मधील मोफत GitHub Actions (.github/workflows/build-android-apk.yml) वापरून युनिट चाचण्या, Lint आणि Debug APK आपोआप तयार होतो. (टीप: हा वेब इंटरफेस ब्राउझर-लोकल आहे आणि Android अ‍ॅपशी ऑटो-सिंक होत नाही.)',
    githubStepsTitle: 'अधिकृत GitHub रिपॉझिटरी (`kalpeshpatil4694/Gyama-ai-studio-`) वरून मोफत APK मिळवा',
    step1Title: '१. अधिकृत रिपॉझिटरी उघडा (branch: main)',
    step1Desc: 'https://github.com/kalpeshpatil4694/Gyama-ai-studio- (main branch) उघडा किंवा वरील बटणाने GYAMA-Android-v2.1.0.zip डाउनलोड करा.',
    step2Title: '२. main ब्रांचवर बदल पुश / सिंक करा',
    step2Desc: 'सर्व Android सोर्स फाईल्स android/ फोल्डरमध्ये आणि .github/workflows/build-android-apk.yml रूटमध्ये आहेत.',
    step3Title: '३. GitHub Actions चाचण्या व Lint पहा',
    step3Desc: 'GitHub वरील Actions टॅबमध्ये "Build GYAMA Android APK" वर्कफ्लो testDebugUnitTest, lintDebug आणि assembleDebug आपोआप चालवतो.',
    step4Title: '४. मोफत APK डाउनलोड करून फोनवर इन्स्टॉल करा',
    step4Desc: 'Actions पूर्ण झाल्यावर Artifacts मधून GYAMA-v2.1.0-debug-apk डाउनलोड करा आणि तुमच्या Android फोनवर Install करा.',
    exportBackupBtn: 'प्रोजेक्ट्स व नोट्स JSON बॅकअप डाउनलोड करा',
    importBackupBtn: 'JSON बॅकअप पुनर्संचयित करा',
    noExportsTitle: 'अद्याप कोणत्याही एक्सपोर्ट फाईल्स नाहीत',
    noExportsDesc: 'ब्राउझरमधील प्रोजेक्ट्स व नोट्सचा JSON बॅकअप तयार करा किंवा कोणत्याही प्रोजेक्टमधून Markdown स्पेक एक्सपोर्ट करा.',
    downloadAgain: 'पुन्हा डाउनलोड करा',
    backupRestoredMsg: 'बॅकअप यशस्वीरित्या पुनर्संचयित झाला.',
    backupInvalidMsg: 'अवैध बॅकअप फाईल. कृपया GYAMA JSON बॅकअप निवडा.',
    sourceBrowserTitle: 'नेटिव्ह Android सोर्स कोड ब्राउझर',
    copyFileContent: 'कोड कॉपी करा',
    copiedText: 'कॉपी झाले',

    // Notifications
    notificationsSub: 'प्रोजेक्ट तयार करणे, कार्य पूर्ण होणे आणि बॅकअप एक्सपोर्ट यांसारख्या वास्तविक स्थानिक नोंदी.',
    markAllRead: 'सर्व वाचलेले करा',
    clearAll: 'सर्व साफ करा',
    noNotifications: 'अद्याप कोणत्याही स्थानिक सूचना नाहीत.',

    // Settings
    settingsLanguage: 'इंटरफेस भाषा (Default: मराठी)',
    settingsLanguageDesc: 'संपूर्ण GYAMA अ‍ॅपची भाषा त्वरित बदला.',
    settingsTheme: 'डार्क थीम (Dark Mode)',
    settingsThemeDesc: 'नियंत्रण केंद्रासाठी डार्क किंवा लाईट थीम निवडा.',
    settingsPrivacy: 'गोपनीयता आणि शून्य-खर्च हमी',
    settingsPrivacyDesc: 'सर्व डेटा फक्त तुमच्या डिव्हाइसवर स्थानिकरीत्या साठवला जातो. कोणतेही API Keys कोडमध्ये नाहीत, कोणताही वैयक्तिक डेटा बाह्य सर्व्हरवर पाठवला जात नाही आणि कोणतेही बिलिंग चालू नाही.',
    settingsBackup: 'डेटा बॅकअप आणि रीसेट',
    settingsResetBtn: 'सर्व स्थानिक डेटा साफ करा',
    confirmResetTitle: 'सर्व स्थानिक डेटा साफ करायचा का?',
    confirmResetBody: 'सर्व प्रोजेक्ट्स, कार्ये, सूचना आणि नोट्स काढल्या जातील. त्यापूर्वी JSON बॅकअप घ्या.',
    settingsAbout: 'GYAMA आवृत्ती व आर्किटेक्चर माहिती',
    expansionTitle: 'भविष्यातील विस्तारासाठी तयार इंटरफेस (NOT CONNECTED)',

    // Validation Errors
    errNameRequired: 'कृपया प्रोजेक्टचे नाव लिहा.',
    errNameShort: 'प्रोजेक्टचे नाव किमान २ अक्षरांचे असावे.',
    errNameLong: 'प्रोजेक्टचे नाव १२० अक्षरांपेक्षा कमी असावे.',
    errDescLong: 'वर्णन २००० अक्षरांपेक्षा कमी असावे.',
    errReqLong: 'आवश्यकता ५००० अक्षरांपेक्षा कमी असाव्यात.',
    errTaskRequired: 'कृपया कार्याचे नाव लिहा.',
    errTaskLong: 'कार्याचे नाव १२० अक्षरांपेक्षा कमी असावे.',
  },
  en: {
    appName: 'GYAMA',
    tagline: 'Universal AI Software & Product Development Control Center',
    founderLabel: 'Founder: KALPESH PATIL',
    versionMeta: 'Version 2.1 · Web Control Center (Browser-Local · Separate from Android)',
    enterControlCenter: 'Open Control Center',
    downloadAndroidZip: 'Download Android Project (.zip)',

    // 12 Screens
    navSplash: 'Splash Screen',
    navDashboard: 'Founder Dashboard',
    navNewProject: 'New Project',
    navAssistant: 'AI Assistant',
    navProjects: 'Projects',
    navProjectDetails: 'Project Details',
    navAiProviders: 'AI Providers & Models',
    navAgents: 'Agent Monitor',
    navResources: 'Free Resources',
    navQuota: 'Quota Monitor',
    navFiles: 'Files, APK & Deliverables',
    navNotifications: 'Notifications',
    navSettings: 'Settings',

    // Honest system labels
    localOnly: 'LOCAL ONLY',
    notConnected: 'NOT CONNECTED',
    includedInProject: 'INCLUDED IN PROJECT',
    futureModule: 'FUTURE MODULE',

    // Dashboard
    welcomeHeading: 'Welcome, KALPESH PATIL',
    welcomeSub: 'All projects and tasks persist locally on this device. No paid services or external billing are enabled.',
    metricProjects: 'Total Projects',
    metricTasks: 'Total Tasks',
    metricCompleted: 'Completed Tasks',
    metricProgress: 'Actual Progress',
    quickActionsTitle: 'Quick Actions',
    recentProjectsTitle: 'Recent Projects',
    viewAllProjects: 'View all projects',
    androidBannerTitle: 'GYAMA Native Android Project (Kotlin + Jetpack Compose) Ready',
    androidBannerDesc: 'Complete Android source code, Room database, all 12 Compose screens, JUnit tests, and free GitHub Actions APK workflow are ready to download.',
    openAndroidHub: 'Open Android Source & APK Guide',

    // Empty states
    noProjectsTitle: 'No projects created yet',
    noProjectsDesc: 'Create your first software or product project. Everything persists locally and remains available after restart.',
    createFirstProject: 'Create First Project',
    noSearchMatches: 'No projects match your current search or status filter.',
    clearFilters: 'Clear filters',

    // New / Edit Project
    newProjectSubtitle: 'Enter project details and requirements. All records are validated and saved locally.',
    fieldName: 'Project Name *',
    fieldNamePlaceholder: 'e.g. GYAMA Smart Retail App',
    fieldDesc: 'Description',
    fieldDescPlaceholder: 'Summarize what this product does and who it serves...',
    fieldReq: 'Requirements',
    fieldReqPlaceholder: 'List key features, screens, or constraints line by line...',
    fieldPriority: 'Priority Level',
    fieldStatus: 'Project Status',
    saveProject: 'Save Project',
    saveChanges: 'Save Changes',
    cancel: 'Cancel',
    edit: 'Edit',
    delete: 'Delete',
    backToProjects: 'Back to Projects',

    // Delete confirm
    confirmDeleteTitle: 'Permanently delete this project?',
    confirmDeleteBody: 'This project and all associated tasks will be permanently deleted. This action cannot be undone.',

    // Tasks
    tasksHeading: 'Project Tasks',
    tasksSub: 'Completion percentage is calculated strictly from actual saved task records.',
    addTaskPlaceholder: 'Enter a new task title...',
    addTaskBtn: 'Add Task',
    noTasksYet: 'No tasks added to this project yet. Add tasks to track actual completion progress.',
    exportMarkdownBtn: 'Export Spec (.md)',

    // Search & filter
    searchPlaceholder: 'Search by project name, description, or requirements...',
    filterAll: 'All',

    // Status & Priority labels
    statusPLANNING: 'Planning',
    statusIN_PROGRESS: 'In Progress',
    statusCOMPLETED: 'Completed',
    statusON_HOLD: 'On Hold',
    taskTODO: 'To Do',
    taskIN_PROGRESS: 'In Progress',
    taskDONE: 'Done',
    priorityLOW: 'Low',
    priorityMEDIUM: 'Medium',
    priorityHIGH: 'High',

    // AI Assistant
    aiBannerTitle: 'AI Provider Not Connected — NOT CONNECTED',
    aiBannerDesc: 'GYAMA Version 1.0 follows a strict zero-cost policy with no paid APIs or hardcoded keys. GYAMA never fabricates AI responses. You can save local prompt drafts and planning notes here (LOCAL ONLY).',
    aiEmptyNotes: 'No local prompt notes saved yet.',
    aiInputPlaceholder: 'Write a product idea or future AI prompt note...',
    aiSaveNoteBtn: 'Save Local Note',
    aiNoteSavedFooter: 'Saved locally · No external AI provider is connected',

    // Agent Monitor
    agentsBannerTitle: 'Autonomous AI Agents Inactive — NOT CONNECTED',
    agentsBannerDesc: 'All agent interfaces are cleanly architected for future expansion. No simulated execution logs or fabricated agent activity are displayed.',

    // Free Resources
    resourcesHeading: 'Zero-Cost & Open-Source Resources',
    resourcesDesc: 'Strict zero-cost policy: zero paid APIs, zero billing, zero credit card required. Every tool shows its honest verification status.',

    // Quota Monitor
    quotaEmptyTitle: 'No External AI Providers Connected (0 Providers)',
    quotaEmptyDesc: 'GYAMA never displays fabricated quota numbers, token counts, or usage percentages. Real quota telemetry will appear only after connecting a free provider in a future version.',
    quotaProvidersLabel: 'Connected Providers',
    quotaBillingLabel: 'Billing / Cost',
    quotaBillingValue: '$0 (Disabled)',

    // Files, Android & Deliverables
    androidHubTab: 'Native Android Source & APK',
    exportsTab: 'Local Backups & Exports',
    androidFilesCount: 'Generated Android Project Files',
    androidBuildStatusTitle: 'Build & Test Verification Notice (Honest Status)',
    androidBuildStatusBody: 'This web-based AI Studio container does not include Java or the Android SDK, so Gradle compilation, Android tests, and APK packaging cannot run locally here. The official repository kalpeshpatil4694/Gyama-ai-studio- (branch: main) runs free GitHub Actions (.github/workflows/build-android-apk.yml) for unit tests, lint, and Debug APK builds. Note: Web Control Center data stays in browser localStorage and does not auto-sync with the Android app.',
    githubStepsTitle: 'Official Repository (`kalpeshpatil4694/Gyama-ai-studio-`) Free APK Guide',
    step1Title: '1. Use the Official Repository (branch: main)',
    step1Desc: 'Open https://github.com/kalpeshpatil4694/Gyama-ai-studio- (main branch) or download GYAMA-Android-v2.1.0.zip above.',
    step2Title: '2. Push or Sync Changes to main',
    step2Desc: 'Android sources live in android/ and the active CI workflow is .github/workflows/build-android-apk.yml.',
    step3Title: '3. Verify Unit Tests, Lint & Build in GitHub Actions',
    step3Desc: 'In GitHub Actions, "Build GYAMA Android APK" runs testDebugUnitTest, lintDebug, and assembleDebug automatically.',
    step4Title: '4. Download & Install the Debug APK',
    step4Desc: 'Download GYAMA-v2.1.0-debug-apk from the completed workflow Artifacts and install app-debug.apk on your Android device.',
    exportBackupBtn: 'Download Projects & Notes Backup (JSON)',
    importBackupBtn: 'Restore JSON Backup',
    noExportsTitle: 'No exported files yet',
    noExportsDesc: 'Export a browser-local Projects & Notes JSON backup above or export a Markdown spec from any project detail view.',
    downloadAgain: 'Download again',
    backupRestoredMsg: 'Backup restored successfully.',
    backupInvalidMsg: 'Invalid backup file. Please select a GYAMA JSON backup.',
    sourceBrowserTitle: 'Native Android Source Explorer',
    copyFileContent: 'Copy code',
    copiedText: 'Copied',

    // Notifications
    notificationsSub: 'Real local audit events for project creation, task completion, and exports.',
    markAllRead: 'Mark all read',
    clearAll: 'Clear all',
    noNotifications: 'No local notifications yet.',

    // Settings
    settingsLanguage: 'Interface Language (Default: Marathi)',
    settingsLanguageDesc: 'Switch the entire GYAMA interface between Marathi and English instantly.',
    settingsTheme: 'Dark Theme',
    settingsThemeDesc: 'Toggle between Dark Slate and Light control center themes.',
    settingsPrivacy: 'Privacy & Zero-Cost Guarantee',
    settingsPrivacyDesc: 'All data stays strictly local on your device. No API keys are stored in source code, no personal data is sent to external servers, and no paid billing is active.',
    settingsBackup: 'Data Backup & Reset',
    settingsResetBtn: 'Clear All Local Data',
    confirmResetTitle: 'Clear all local data?',
    confirmResetBody: 'All projects, tasks, notifications, and notes will be permanently removed. Export a JSON backup first.',
    settingsAbout: 'About GYAMA & Architecture',
    expansionTitle: 'Future Expansion Interfaces (NOT CONNECTED)',

    // Validation Errors
    errNameRequired: 'Please enter a project name.',
    errNameShort: 'Project name must be at least 2 characters.',
    errNameLong: 'Project name must be under 120 characters.',
    errDescLong: 'Description must be under 2000 characters.',
    errReqLong: 'Requirements must be under 5000 characters.',
    errTaskRequired: 'Please enter a task title.',
    errTaskLong: 'Task title must be under 120 characters.',
  },
} as const;

export type TranslationKey = keyof typeof TRANSLATIONS.en;

export function t(lang: AppLanguage, key: TranslationKey): string {
  return TRANSLATIONS[lang][key] ?? TRANSLATIONS.en[key];
}

export function getStatusLabel(lang: AppLanguage, status: ProjectStatus): string {
  return t(lang, `status${status}` as TranslationKey);
}

export function getTaskStatusLabel(lang: AppLanguage, status: TaskStatus): string {
  return t(lang, `task${status}` as TranslationKey);
}

export function getPriorityLabel(lang: AppLanguage, priority: ProjectPriority): string {
  return t(lang, `priority${priority}` as TranslationKey);
}

export interface AgentRoleDef {
  id: string;
  nameMr: string;
  nameEn: string;
  roleMr: string;
  roleEn: string;
  state: 'NOT_CONNECTED' | 'LOCAL_ONLY';
}

export const PLANNED_AGENTS: AgentRoleDef[] = [
  {
    id: 'req_analyzer',
    nameMr: 'आवश्यकता विश्लेषक (Requirement Analyzer)',
    nameEn: 'Requirement Analyzer',
    roleMr: 'कनेक्ट झाल्यावर संस्थापकाच्या माहितीचे तांत्रिक आवश्यकतांमध्ये रूपांतर करतो.',
    roleEn: 'Transforms founder briefs into structured technical specifications once connected.',
    state: 'NOT_CONNECTED',
  },
  {
    id: 'project_planner',
    nameMr: 'प्रोजेक्ट नियोजक (Project Planner)',
    nameEn: 'Project Planner',
    roleMr: 'मंजूर आवश्यकतांवरून टप्पे आणि कार्यांची यादी तयार करतो.',
    roleEn: 'Breaks approved requirements into milestones and ordered engineering tasks.',
    state: 'NOT_CONNECTED',
  },
  {
    id: 'coding_engine',
    nameMr: 'कोडिंग इंजिन (Coding Engine)',
    nameEn: 'Coding Engine',
    roleMr: 'जोडलेल्या मोफत AI मॉडेलद्वारे मॉड्यूलर सोर्स कोड तयार करतो.',
    roleEn: 'Generates modular source code via connected free AI providers.',
    state: 'NOT_CONNECTED',
  },
  {
    id: 'build_test',
    nameMr: 'बिल्ड आणि चाचणी इंजिन (Build & Testing Engine)',
    nameEn: 'Build & Testing Engine',
    roleMr: 'कनेक्ट केलेल्या CI सर्व्हरद्वारे बिल्ड आणि स्वयंचलित चाचण्या चालवतो.',
    roleEn: 'Runs automated builds and test suites through connected free CI pipelines.',
    state: 'NOT_CONNECTED',
  },
  {
    id: 'debug_recovery',
    nameMr: 'त्रुटी निवारण (Debugging & Error Recovery)',
    nameEn: 'Debugging & Error Recovery',
    roleMr: 'बिल्डमधील त्रुटी तपासून योग्य सुधारणा सुचवतो.',
    roleEn: 'Analyzes compiler or runtime failures and proposes verified patches.',
    state: 'NOT_CONNECTED',
  },
  {
    id: 'resource_discovery',
    nameMr: 'मोफत संसाधन शोध (Free Resource Discovery)',
    nameEn: 'Free Resource Discovery',
    roleMr: 'मोफत आणि ओपन-सोर्स साधनांची पडताळणी करतो.',
    roleEn: 'Discovers and verifies open-source and free-tier developer resources.',
    state: 'NOT_CONNECTED',
  },
  {
    id: 'knowledge_base',
    nameMr: 'ज्ञानभांडार (Self-Learning & Knowledge Base)',
    nameEn: 'Self-Learning & Knowledge Base',
    roleMr: 'भविष्यातील प्रोजेक्ट्ससाठी उपयुक्त नमुने स्थानिकरीत्या जतन करतो.',
    roleEn: 'Retains verified local project templates and architecture notes on device.',
    state: 'LOCAL_ONLY',
  },
  {
    id: 'final_delivery',
    nameMr: 'अंतिम वितरण (Final Product Delivery)',
    nameEn: 'Final Product Delivery',
    roleMr: 'तयार APK, रीलीझ नोट्स आणि वितरण मार्गदर्शिका एकत्रित करतो.',
    roleEn: 'Packages verified APK artifacts, release checklists, and install guides.',
    state: 'NOT_CONNECTED',
  },
];

export interface FreeResourceDef {
  id: string;
  name: string;
  categoryMr: string;
  categoryEn: string;
  costMr: string;
  costEn: string;
  status: 'INCLUDED' | 'NOT_CONNECTED';
  notesMr: string;
  notesEn: string;
}

export const FREE_RESOURCES: FreeResourceDef[] = [
  {
    id: 'kotlin_compose',
    name: 'Kotlin + Jetpack Compose + Material 3',
    categoryMr: 'नेटिव्ह Android UI स्टॅक',
    categoryEn: 'Native Android UI Stack',
    costMr: 'मोफत (Apache 2.0)',
    costEn: 'Free (Apache 2.0)',
    status: 'INCLUDED',
    notesMr: 'GYAMA Android प्रोजेक्टमध्ये पूर्णपणे समाविष्ट.',
    notesEn: 'Fully configured in GYAMA Android app/build.gradle.kts.',
  },
  {
    id: 'room_datastore',
    name: 'AndroidX Room SQLite + DataStore + Security Crypto',
    categoryMr: 'स्थानिक डेटाबेस व सुरक्षित सेटिंग्ज',
    categoryEn: 'Local Database & Encrypted Settings',
    costMr: 'मोफत (Apache 2.0)',
    costEn: 'Free (Apache 2.0)',
    status: 'INCLUDED',
    notesMr: 'ऑफलाईन स्टोरेजसाठी प्रोजेक्टमध्ये समाविष्ट — कोणतेही क्लाउड शुल्क नाही.',
    notesEn: 'Bundled for offline-first persistence with zero cloud hosting fees.',
  },
  {
    id: 'workmanager',
    name: 'AndroidX WorkManager',
    categoryMr: 'बॅकग्राउंड लोकल बॅकअप',
    categoryEn: 'Background Local Backup',
    costMr: 'मोफत (Apache 2.0)',
    costEn: 'Free (Apache 2.0)',
    status: 'INCLUDED',
    notesMr: 'फक्त स्थानिक JSON स्नॅपशॉटसाठी समाविष्ट.',
    notesEn: 'Included strictly for local-only JSON snapshot scheduling.',
  },
  {
    id: 'github_actions',
    name: 'GitHub Private Repo + GitHub Actions Free Tier',
    categoryMr: 'सोर्स कंट्रोल व स्वयंचलित APK बिल्ड',
    categoryEn: 'Source Control & Automated APK Build',
    costMr: 'मोफत (क्रेडिट कार्ड नाही)',
    costEn: 'Free Tier (No Credit Card)',
    status: 'NOT_CONNECTED',
    notesMr: 'अधिकृत kalpeshpatil4694/Gyama-ai-studio- (main) मध्ये .github/workflows/build-android-apk.yml द्वारे मोफत APK तयार होतो.',
    notesEn: 'Active via .github/workflows/build-android-apk.yml in kalpeshpatil4694/Gyama-ai-studio- (main).',
  },
  {
    id: 'android_studio',
    name: 'Android Studio (Official IDE)',
    categoryMr: 'पर्यायी लोकल बिल्ड टूल',
    categoryEn: 'Optional Local Build IDE',
    costMr: 'मोफत (Open Source)',
    costEn: 'Free (Open Source)',
    status: 'NOT_CONNECTED',
    notesMr: 'संगणकावर लोकल बिल्ड व एम्युलेटर चाचणीसाठी पर्यायी मोफत टूल.',
    notesEn: 'Optional free local IDE for running unit tests and emulator builds.',
  },
  {
    id: 'gemini_free',
    name: 'Gemini API Free Tier (Future Integration)',
    categoryMr: 'भविष्यातील मोफत AI प्रदाता',
    categoryEn: 'Future Free AI Provider',
    costMr: 'भविष्यात जोडण्यासाठी (सध्या बंद)',
    costEn: 'Future Integration (Disabled in v1.0)',
    status: 'NOT_CONNECTED',
    notesMr: 'आवृत्ती 1.0 मध्ये कोणतीही API Key किंवा कनेक्शन समाविष्ट नाही.',
    notesEn: 'No API keys or network calls included in Version 1.0.',
  },
];

export const EXPANSION_CONTRACTS = [
  'AiProviderClient (Gemini & Free AI Providers)',
  'AiModelRouter (Zero-Cost Model Routing)',
  'AiAgentOrchestrator (Multi-Agent Coordinator)',
  'RequirementAnalyzer (Spec Extraction)',
  'ProjectPlanner (Milestone & Task Generator)',
  'CodingEngine (Modular Code Synthesis)',
  'BuildAndTestEngine (CI Build & Test Runner)',
  'DebuggingRecoveryEngine (Error Analysis)',
  'FreeResourceDiscovery (Open-Source Verifier)',
  'QuotaTimeManager (Real Provider Quota Tracking)',
  'KnowledgeBaseEngine (Local Pattern Memory)',
  'FinalProductDelivery (APK Release Packaging)',
];
