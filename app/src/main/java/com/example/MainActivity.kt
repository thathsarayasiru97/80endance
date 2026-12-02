package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.authStateFlow
import com.example.auth.isVerifiedAdmin
import com.example.auth.signOutGoogle
import com.example.data.AppConstants
import com.example.data.AttendanceRepository
import com.example.data.DateUtils
import com.example.data.LocalPreferencesStore
import com.example.data.LocalReminderPrefs
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import com.example.data.AttendanceCalculator
import com.example.data.AttendanceStatus
import com.example.data.ReleaseNotesCatalog
import com.example.system.ApkDownloadState
import com.example.system.AppShortcutsHelper
import com.example.system.AppUpdateChecker
import com.example.system.AppUpdateInfo
import com.example.system.AppUpdater
import com.example.system.AttendanceWidgetStore
import com.example.system.BackgroundNotificationService
import com.example.system.ReminderScheduler
import com.example.system.SyncScheduler
import com.example.system.UpdateCheckResult
import com.example.system.UpdateCheckStatusSummary
import com.example.system.WidgetSnapshot
import kotlinx.coroutines.delay
import com.example.ui.admin.AdminPanelScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.calendar.CalendarScreen
import com.example.ui.components.AttendanceBaselineDialog
import com.example.ui.components.DailyCheckInDialog
import com.example.ui.components.FeedbackWelcomeDialog
import com.example.ui.components.PeriodAttendanceDialog
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.components.WhatsNewDialog
import com.example.ui.home.HomeScreen
import com.example.ui.reports.ReportsScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.setup.AcademicSetupScreen
import com.example.data.AppSettings
import com.example.ui.theme.EightyEndanceTheme
import com.example.ui.theme.LiquidGlassStyleConfig
import com.example.viewmodel.AdminViewModel
import com.example.viewmodel.AttendanceViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.Color
import com.example.ui.components.LiquidGlassBackdropHost
import com.example.ui.components.LiquidGlassBottomBar
import com.example.ui.components.LiquidGlassNavItem
import com.example.ui.components.LiquidGlassNavigationRail
import com.example.ui.components.LiquidGlassShimmerSkeleton
import com.example.ui.components.SmoothTabContent
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var openCheckInTrigger by mutableStateOf(false)
    private var pendingShortcutAction by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ReminderScheduler.ensureNotificationChannel(this)
        SyncScheduler.schedulePeriodicNotificationSync(this)
        AppShortcutsHelper.publishDynamicShortcuts(this)
        consumeLaunchIntent(intent)
        setContent {
            val prefsStore = remember { LocalPreferencesStore(applicationContext) }
            val localPrefs by prefsStore.prefsFlow.collectAsStateWithLifecycle(initialValue = LocalReminderPrefs())

            LaunchedEffect(localPrefs.sundayPrepEnabled) {
                ReminderScheduler.scheduleSundayPrep(applicationContext, localPrefs.sundayPrepEnabled)
            }

            EightyEndanceTheme(
                themeMode = localPrefs.themeMode,
                accentPalette = localPrefs.accentPalette,
                liquidGlassStyle = LiquidGlassStyleConfig(
                    preset = localPrefs.glassMaterialPreset,
                    intensity = localPrefs.glassIntensity,
                    ambientBackdropPreset = localPrefs.ambientBackdropPreset,
                    ambientMotionEnabled = localPrefs.ambientMotionEnabled,
                    frostedHeroCardsEnabled = localPrefs.frostedHeroCardsEnabled
                )
            ) {
                AppRoot(
                    openCheckInFromNotification = openCheckInTrigger,
                    onConsumeNotificationTrigger = { openCheckInTrigger = false },
                    pendingShortcutAction = pendingShortcutAction,
                    onConsumeShortcutAction = { pendingShortcutAction = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeLaunchIntent(intent)
    }

    private fun consumeLaunchIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(AppConstants.EXTRA_OPEN_CHECKIN, false)) {
            openCheckInTrigger = true
        }
        val shortcut = intent.getStringExtra(AppConstants.EXTRA_SHORTCUT_ACTION)
        if (!shortcut.isNullOrBlank()) {
            pendingShortcutAction = shortcut
        }
    }
}

private enum class AppTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    CALENDAR("Calendar", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth, "nav_calendar"),
    REPORTS("Reports", Icons.Rounded.Assessment, Icons.Outlined.Assessment, "nav_reports"),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

@Composable
private fun AppRoot(
    openCheckInFromNotification: Boolean,
    onConsumeNotificationTrigger: () -> Unit,
    pendingShortcutAction: String?,
    onConsumeShortcutAction: () -> Unit
) {
    val context = LocalContext.current
    val appScope = rememberCoroutineScope()
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val isOnline by remember(context) {
        AppUpdateChecker.observeInternetAvailable(context)
    }.collectAsStateWithLifecycle(initialValue = AppUpdateChecker.isInternetAvailable(context))

    var hasAutoCheckedUpdate by rememberSaveable { mutableStateOf(false) }
    var pendingUpdateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var isCheckingUpdates by remember { mutableStateOf(false) }
    var updateFeedbackMessage by remember { mutableStateOf<String?>(null) }
    var updateStatusSummary by remember { mutableStateOf<UpdateCheckStatusSummary?>(null) }
    var latestAppSettings by remember { mutableStateOf<AppSettings?>(null) }

    fun buildUpdateSummary(result: UpdateCheckResult): UpdateCheckStatusSummary {
        val now = System.currentTimeMillis()
        val timeLabel = DateUtils.formatClockTime(now)
        return when (result) {
            is UpdateCheckResult.UpdateAvailable -> UpdateCheckStatusSummary(
                checkedAtMillis = now,
                statusLine = "Update available: ${AppUpdateChecker.formatVersionLabel(result.info.latestVersion)}",
                detailLine = "Checked $timeLabel • Tap Check Now to view release",
                hasUpdate = true
            )
            is UpdateCheckResult.UpToDate -> UpdateCheckStatusSummary(
                checkedAtMillis = now,
                statusLine = "Up to date (${AppUpdateChecker.formatVersionLabel(result.currentVersion)})",
                detailLine = buildString {
                    if (!result.latestFoundTag.isNullOrBlank()) {
                        append("Latest on GitHub: ${AppUpdateChecker.formatVersionLabel(result.latestFoundTag)} • ")
                    }
                    append("Checked $timeLabel")
                }
            )
            is UpdateCheckResult.NoReleases -> UpdateCheckStatusSummary(
                checkedAtMillis = now,
                statusLine = "Connected to GitHub • No releases published yet",
                detailLine = "Installed ${AppUpdateChecker.formatVersionLabel(result.currentVersion)} • Checked $timeLabel"
            )
            is UpdateCheckResult.Offline -> UpdateCheckStatusSummary(
                checkedAtMillis = now,
                statusLine = "Offline — could not reach GitHub",
                detailLine = "Checked $timeLabel",
                isError = true
            )
            is UpdateCheckResult.Error -> UpdateCheckStatusSummary(
                checkedAtMillis = now,
                statusLine = result.message,
                detailLine = "Checked $timeLabel",
                isError = true
            )
        }
    }

    val apkDownloadState by AppUpdater.downloadState.collectAsStateWithLifecycle()
    val apkDownloadProgress by AppUpdater.downloadProgress.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Clean up any old update.apk in cacheDir on app startup if current version matches or exceeds it
    LaunchedEffect(Unit) {
        AppUpdater.cleanupOldCachedApkOnStartup(context)
    }

    // If user returned from Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES after granting permission, auto-trigger install
    DisposableEffect(lifecycleOwner, apkDownloadState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val state = apkDownloadState
                if (state is ApkDownloadState.RequiresInstallPermission &&
                    AppUpdater.canRequestPackageInstalls(context)
                ) {
                    AppUpdater.installApk(context, state.apkFile)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Automatically check GitHub Releases once internet is available after the app opens
    LaunchedEffect(isOnline) {
        if (isOnline && !hasAutoCheckedUpdate) {
            isCheckingUpdates = true
            try {
                val result = AppUpdater.checkForUpdate(context)
                updateStatusSummary = buildUpdateSummary(result)
                when (result) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        hasAutoCheckedUpdate = true
                        AppUpdater.resetDownloadState()
                        pendingUpdateInfo = result.info
                    }
                    is UpdateCheckResult.UpToDate,
                    is UpdateCheckResult.NoReleases -> {
                        hasAutoCheckedUpdate = true
                    }
                    is UpdateCheckResult.Offline,
                    is UpdateCheckResult.Error -> Unit
                }
            } finally {
                isCheckingUpdates = false
            }
        }
    }

    val runManualUpdateCheck: () -> Unit = {
        if (!isCheckingUpdates) {
            appScope.launch {
                isCheckingUpdates = true
                try {
                    val result = AppUpdater.checkForUpdate(context)
                    updateStatusSummary = buildUpdateSummary(result)
                    when (result) {
                        is UpdateCheckResult.UpdateAvailable -> {
                            hasAutoCheckedUpdate = true
                            AppUpdater.resetDownloadState()
                            pendingUpdateInfo = result.info
                        }
                        is UpdateCheckResult.UpToDate -> {
                            hasAutoCheckedUpdate = true
                            val tagSuffix = result.latestFoundTag?.let {
                                " (Latest on GitHub: ${AppUpdateChecker.formatVersionLabel(it)})"
                            }.orEmpty()
                            updateFeedbackMessage = context.getString(
                                R.string.update_up_to_date,
                                AppUpdateChecker.formatVersionLabel(result.currentVersion)
                            ) + tagSuffix
                        }
                        is UpdateCheckResult.NoReleases -> {
                            hasAutoCheckedUpdate = true
                            updateFeedbackMessage = "Connected to GitHub — no releases published yet."
                        }
                        is UpdateCheckResult.Offline -> {
                            updateFeedbackMessage = context.getString(R.string.update_offline_message)
                        }
                        is UpdateCheckResult.Error -> {
                            updateFeedbackMessage = result.message
                        }
                    }
                } finally {
                    isCheckingUpdates = false
                }
            }
        }
    }

    val openGitHubReleases: () -> Unit = {
        val opened = AppUpdateChecker.openLatestRelease(context, AppUpdateChecker.GITHUB_RELEASES_WEB)
        if (!opened) {
            updateFeedbackMessage = context.getString(R.string.update_browser_error)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        LiquidGlassBackdropHost {
            val user = currentUser
            if (user == null) {
                AuthScreen(onAuthSuccess = {})
            } else {
                key(user.uid) {
                    AuthenticatedAppShell(
                        user = user,
                        openCheckInFromNotification = openCheckInFromNotification,
                        onConsumeNotificationTrigger = onConsumeNotificationTrigger,
                        pendingShortcutAction = pendingShortcutAction,
                        onConsumeShortcutAction = onConsumeShortcutAction,
                        isCheckingUpdates = isCheckingUpdates,
                        updateStatusSummary = updateStatusSummary,
                        updateFeedbackMessage = updateFeedbackMessage,
                        onConsumeUpdateFeedback = { updateFeedbackMessage = null },
                        onCheckForUpdates = runManualUpdateCheck,
                        onOpenGitHubReleases = openGitHubReleases,
                        onAppSettingsUpdated = { latestAppSettings = it }
                    )
                }
            }
        }
    }

    pendingUpdateInfo?.let { info ->
        val resolvedTarget = remember(info, latestAppSettings) {
            AppUpdateChecker.resolveBestDownloadTarget(info, latestAppSettings)
        }
        UpdateAvailableDialog(
            updateInfo = info,
            resolvedTarget = resolvedTarget,
            downloadState = apkDownloadState,
            downloadProgress = apkDownloadProgress,
            onUpdateNow = {
                if (resolvedTarget.isDirectApk) {
                    appScope.launch {
                        AppUpdater.downloadAndInstallApk(
                            context = context,
                            apkUrl = resolvedTarget.url,
                            targetVersion = info.latestVersion,
                            expectedSizeBytes = resolvedTarget.fileSizeBytes
                        )
                    }
                } else {
                    val opened = AppUpdateChecker.openSafeHttpsUrl(context, resolvedTarget.url) ||
                        AppUpdateChecker.openLatestRelease(context, resolvedTarget.fallbackReleaseUrl)
                    if (!opened) {
                        updateFeedbackMessage = context.getString(R.string.update_browser_error)
                    }
                    pendingUpdateInfo = null
                }
            },
            onInstallDownloadedApk = {
                AppUpdater.installApk(context)
            },
            onViewReleasePage = {
                val opened = AppUpdateChecker.openLatestRelease(context, info.releaseUrl)
                if (!opened) {
                    updateFeedbackMessage = context.getString(R.string.update_browser_error)
                }
                AppUpdater.resetDownloadState()
                pendingUpdateInfo = null
            },
            onDismiss = {
                if (apkDownloadState !is ApkDownloadState.Downloading) {
                    AppUpdater.resetDownloadState()
                    pendingUpdateInfo = null
                }
            }
        )
    }
}

@Composable
private fun AuthenticatedAppShell(
    user: FirebaseUser,
    openCheckInFromNotification: Boolean,
    onConsumeNotificationTrigger: () -> Unit,
    pendingShortcutAction: String?,
    onConsumeShortcutAction: () -> Unit,
    isCheckingUpdates: Boolean,
    updateStatusSummary: UpdateCheckStatusSummary?,
    updateFeedbackMessage: String?,
    onConsumeUpdateFeedback: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenGitHubReleases: () -> Unit,
    onAppSettingsUpdated: (AppSettings) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val isAdmin = remember(user.uid, user.email, user.isEmailVerified) { user.isVerifiedAdmin() }

    val attendanceViewModel: AttendanceViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                AttendanceViewModel(
                    repository = AttendanceRepository(app),
                    localPrefs = LocalPreferencesStore(app),
                    appContext = app,
                    currentUserId = user.uid,
                    userEmail = user.email.orEmpty(),
                    googleDisplayName = user.displayName,
                    googlePhotoUrl = user.photoUrl?.toString(),
                    isVerifiedAdmin = isAdmin
                )
            }
        }
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppForeground by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner, attendanceViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isAppForeground = true
                    attendanceViewModel.setPresence(true)
                    attendanceViewModel.consumePendingExternalUndo()
                }
                Lifecycle.Event.ON_STOP -> {
                    isAppForeground = false
                    attendanceViewModel.setPresence(false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            attendanceViewModel.setPresence(false)
        }
    }
    LaunchedEffect(isAppForeground, attendanceViewModel) {
        while (isAppForeground) {
            attendanceViewModel.setPresence(true)
            delay(120_000L)
        }
    }

    val state by attendanceViewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.appSettings) {
        onAppSettingsUpdated(state.appSettings)
    }
    val scopeMode by attendanceViewModel.scopeMode.collectAsStateWithLifecycle()
    val manualCheckInDate by attendanceViewModel.manualCheckInDate.collectAsStateWithLifecycle()
    val snackbarMessage by attendanceViewModel.snackbarMessage.collectAsStateWithLifecycle()
    val undoableCheckIn by attendanceViewModel.undoableCheckIn.collectAsStateWithLifecycle()
    val celebrationEvent by attendanceViewModel.celebrationEvent.collectAsStateWithLifecycle()
    val isSaving by attendanceViewModel.isSaving.collectAsStateWithLifecycle()
    val isCheckingBackgroundAlerts by attendanceViewModel.isCheckingBackgroundAlerts.collectAsStateWithLifecycle()

    var hasRequestedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && state.profile?.setupCompleted == true) {
            SyncScheduler.ensureAllBackgroundChecksScheduled(
                context = context,
                instantListenerEnabled = state.instantBackgroundAlertsEnabled,
                allowStartForegroundService = true
            )
        }
    }

    // Request POST_NOTIFICATIONS once for already-setup users on Android 13+ so background alerts aren't silently blocked
    LaunchedEffect(state.profile?.setupCompleted, state.localPrefsLoaded) {
        if (state.profile?.setupCompleted == true && state.localPrefsLoaded) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !hasRequestedNotificationPermission &&
                !ReminderScheduler.hasNotificationPermission(context)
            ) {
                hasRequestedNotificationPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Arm Triple-Layer background notification engine whenever signed-in student is foregrounded
    LaunchedEffect(
        user.uid,
        state.profile?.setupCompleted,
        state.localPrefsLoaded,
        state.instantBackgroundAlertsEnabled,
        isAppForeground
    ) {
        if (state.profile?.setupCompleted == true && state.localPrefsLoaded && isAppForeground) {
            SyncScheduler.ensureAllBackgroundChecksScheduled(
                context = context,
                instantListenerEnabled = state.instantBackgroundAlertsEnabled,
                allowStartForegroundService = true
            )
        }
    }

    var currentTab by rememberSaveable { mutableStateOf(AppTab.HOME) }
    var editingProfileInSettings by rememberSaveable { mutableStateOf(false) }
    var showAdminPanel by rememberSaveable { mutableStateOf(false) }
    var showBaselineImportDialog by rememberSaveable { mutableStateOf(false) }
    var showPeriodAttendanceDialog by rememberSaveable { mutableStateOf(false) }
    var feedbackPromptIsAfterUpdate by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(undoableCheckIn) {
        undoableCheckIn?.let { action ->
            val autoDismissJob = launch {
                delay(5_000L)
                snackbarHostState.currentSnackbarData?.dismiss()
            }
            val result = try {
                snackbarHostState.showSnackbar(
                    message = action.message,
                    actionLabel = "Undo",
                    withDismissAction = true,
                    duration = SnackbarDuration.Indefinite
                )
            } finally {
                autoDismissJob.cancel()
            }
            if (result == SnackbarResult.ActionPerformed) {
                attendanceViewModel.undoLastCheckIn()
            } else {
                attendanceViewModel.clearUndoableCheckIn()
            }
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            attendanceViewModel.clearSnackbar()
        }
    }

    LaunchedEffect(updateFeedbackMessage) {
        updateFeedbackMessage?.let {
            snackbarHostState.showSnackbar(it)
            onConsumeUpdateFeedback()
        }
    }

    LaunchedEffect(openCheckInFromNotification, state.isLoading, state.profile?.setupCompleted) {
        if (openCheckInFromNotification && !state.isLoading && state.profile?.setupCompleted == true) {
            if (state.todayIsSchoolDay) {
                attendanceViewModel.openCheckInPopup(DateUtils.todayKey())
            }
            onConsumeNotificationTrigger()
        }
    }

    LaunchedEffect(pendingShortcutAction, state.isLoading, state.profile?.setupCompleted) {
        if (pendingShortcutAction != null && !state.isLoading && state.profile?.setupCompleted == true) {
            when (pendingShortcutAction) {
                AppConstants.SHORTCUT_MARK_PRESENT -> {
                    currentTab = AppTab.HOME
                    attendanceViewModel.quickLogAttendance(DateUtils.todayKey(), AttendanceStatus.PRESENT)
                }
                AppConstants.SHORTCUT_MARK_ABSENT -> {
                    currentTab = AppTab.HOME
                    attendanceViewModel.quickLogAttendance(DateUtils.todayKey(), AttendanceStatus.ABSENT)
                }
                AppConstants.SHORTCUT_OPEN_CALENDAR -> {
                    currentTab = AppTab.CALENDAR
                }
                AppConstants.SHORTCUT_OPEN_REPORTS -> {
                    currentTab = AppTab.REPORTS
                }
            }
            onConsumeShortcutAction()
        }
    }

    // Loading state before first local/cloud profile snapshot
    if (state.isLoading) {
        LiquidGlassShimmerSkeleton()
        return
    }

    // Immediate lockout if this email was removed and blocked by an administrator
    if (state.isAccountBlocked && !isAdmin) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .testTag("blocked_account_card")
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "Account Access Removed",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Access for ${user.email.orEmpty()} has been removed by the school administrator.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            attendanceViewModel.setPresence(false)
                            BackgroundNotificationService.stop(context)
                            SyncScheduler.cancelBackgroundBroadcastAlarm(context)
                            scope.launch {
                                LocalPreferencesStore(context).clearCachedStudentAudience()
                            }
                            AttendanceWidgetStore.saveAndRefresh(context, WidgetSnapshot(signedIn = false))
                            signOutGoogle(credentialManager, scope)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("blocked_account_sign_out_button")
                    ) {
                        Text("Sign Out")
                    }
                }
            }
        }
        return
    }

    // First-time Academic Setup OR Edit Profile flow
    val currentProfile = state.profile
    if (currentProfile == null || !currentProfile.setupCompleted || editingProfileInSettings) {
        if (editingProfileInSettings) {
            BackHandler { editingProfileInSettings = false }
        }
        AcademicSetupScreen(
            initialDisplayName = user.displayName,
            existingProfile = state.profile,
            isSaving = isSaving,
            catalog = state.academicCatalog,
            activeTerm = state.activeTerm,
            terms = state.terms,
            calendarEvents = state.calendarEvents,
            onSave = { first, last, nick, school, grade, stream, cls, examYr, subjects, remOn, remH, remM, countExc, baseline, updateBaselineFields, missingSubjects, missingClass ->
                attendanceViewModel.saveStudentProfile(
                    firstName = first,
                    lastName = last,
                    nickname = nick,
                    schoolName = school,
                    grade = grade,
                    alStream = stream,
                    className = cls,
                    alExamYear = examYr,
                    subjects = subjects,
                    reminderEnabled = remOn,
                    reminderHour = remH,
                    reminderMinute = remM,
                    countExcusedAsPresent = countExc,
                    priorPresentCount = baseline?.presentDays ?: if (updateBaselineFields) 0 else (state.profile?.priorPresentCount ?: 0),
                    priorAbsentCount = baseline?.absentDays ?: if (updateBaselineFields) 0 else (state.profile?.priorAbsentCount ?: 0),
                    baselineStartDate = baseline?.startDateKey,
                    baselineEndDate = baseline?.endDateKey,
                    baselinePercent = baseline?.percentage,
                    updateBaselineFields = updateBaselineFields,
                    missingSubjectAlerts = missingSubjects,
                    missingClassAlert = missingClass,
                    onComplete = { editingProfileInSettings = false }
                )
            }
        )
        return
    }

    // Discreet Admin Panel (exclusively accessible from Settings when verified admin)
    if (isAdmin && showAdminPanel) {
        val adminViewModel: AdminViewModel = viewModel(
            key = "admin_${user.uid}",
            factory = viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY])
                    AdminViewModel(AttendanceRepository(app))
                }
            }
        )
        AdminPanelScreen(
            viewModel = adminViewModel,
            onBack = { showAdminPanel = false }
        )
        return
    }

    if (currentTab != AppTab.HOME) {
        BackHandler { currentTab = AppTab.HOME }
    }

    val navItems = remember {
        AppTab.entries.map { tab ->
            LiquidGlassNavItem(
                label = tab.label,
                selectedIcon = tab.selectedIcon,
                unselectedIcon = tab.unselectedIcon,
                testTag = tab.tag
            )
        }
    }

    // Adaptive Layout: Floating LiquidGlassBottomBar on Compact phones,
    // Floating LiquidGlassNavigationRail on Medium/Expanded screens (>= 600dp)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val contentBackdrop = rememberLayerBackdrop()
        val navBarInsetBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val bottomScrollPadding = if (useRail) navBarInsetBottom + 24.dp else navBarInsetBottom + 106.dp

        Box(modifier = Modifier.fillMaxSize()) {
            // Layer 1: Ambient background + scrollable screens captured into contentBackdrop so
            // cards visibly scroll and refract underneath the floating Liquid Glass bar/rail,
            // while LiquidGlassButtons inside sample their sibling ambientBackdrop without recursion.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(contentBackdrop)
            ) {
                LiquidGlassBackdropHost {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .padding(start = if (useRail) 104.dp else 0.dp)
                    ) {
                        SmoothTabContent(
                            targetState = currentTab,
                            orderOf = { it.ordinal },
                            label = "tab_directional_transition"
                        ) { tab ->
                    when (tab) {
                        AppTab.HOME -> HomeScreen(
                            state = state,
                            scopeMode = scopeMode,
                            onScopeModeChange = { attendanceViewModel.setScopeMode(it) },
                            onOpenCheckIn = { dateKey -> attendanceViewModel.openCheckInPopup(dateKey) },
                            onSyncClick = { attendanceViewModel.triggerManualSync() },
                            onQuickLogDate = { dateKey, status -> attendanceViewModel.quickLogAttendance(dateKey, status) },
                            onUndoSwipeDate = { dateKey -> attendanceViewModel.deleteAttendance(dateKey) },
                            onVoteNextDay = { going, reasonTag -> attendanceViewModel.submitNextDayVote(going, reasonTag) },
                            onSetStreakArenaPrefs = { optedIn, anon ->
                                attendanceViewModel.setStreakArenaPreferences(optedIn, anon)
                            },
                            onCheerClassmate = { uid, alias ->
                                attendanceViewModel.cheerClassmate(uid, alias)
                            },
                            onSaveCustomAvatar = { base64 -> attendanceViewModel.updateCustomAvatar(base64) },
                            onDismissBroadcast = { id -> attendanceViewModel.dismissBroadcastAlert(id) },
                            onDismissResolvedFeedback = { id -> attendanceViewModel.dismissResolvedFeedbackAlert(id) },
                            onSpendStreakFreeze = { dateKey -> attendanceViewModel.spendStreakFreeze(dateKey) },
                            celebrationEvent = celebrationEvent,
                            onDismissCelebration = { attendanceViewModel.dismissCelebration() },
                            onMarkSwipeDeckAutoOffered = { attendanceViewModel.markSwipeDeckAutoOffered() },
                            bottomBarPadding = bottomScrollPadding
                        )

                        AppTab.CALENDAR -> CalendarScreen(
                            state = state,
                            onEditDate = { dateKey -> attendanceViewModel.openCheckInPopup(dateKey) },
                            onDeleteDate = { dateKey -> attendanceViewModel.deleteAttendance(dateKey) },
                            onOpenBaselineImport = { showBaselineImportDialog = true },
                            onOpenPeriodEntry = { showPeriodAttendanceDialog = true },
                            onDeletePeriodBlock = { periodId -> attendanceViewModel.deletePeriodBlock(periodId) },
                            onBulkLogAttendance = { dateKeys, status, note ->
                                attendanceViewModel.bulkLogAttendance(dateKeys, status, note)
                            },
                            onSavePersonalMarker = { dk, title, cat, note, existingId, mandatorySba ->
                                attendanceViewModel.savePersonalMarker(dk, title, cat, note, existingId, mandatorySba)
                            },
                            onDeletePersonalMarker = { markerId ->
                                attendanceViewModel.deletePersonalMarker(markerId)
                            },
                            isVerifiedAdmin = isAdmin,
                            isSaving = isSaving,
                            onAdminSaveCalendarEvent = { eventId, title, dk, type, desc, targetAll, grades, streams, classes, userIds, summary, notify ->
                                attendanceViewModel.adminSaveCalendarEvent(
                                    eventId = eventId,
                                    title = title,
                                    dateKey = dk,
                                    eventType = type,
                                    description = desc,
                                    targetAll = targetAll,
                                    targetGrades = grades,
                                    targetStreams = streams,
                                    targetClasses = classes,
                                    targetUserIds = userIds,
                                    audienceSummary = summary,
                                    alsoSendNotification = notify
                                )
                            },
                            onAdminDeleteCalendarEvent = { eventId ->
                                attendanceViewModel.adminDeleteCalendarEvent(eventId)
                            },
                            bottomBarPadding = bottomScrollPadding
                        )

                        AppTab.REPORTS -> ReportsScreen(
                            state = state,
                            onToggleCountExcused = {},
                            onSetStreakArenaPrefs = { optedIn, anon ->
                                attendanceViewModel.setStreakArenaPreferences(optedIn, anon)
                            },
                            onCheerClassmate = { uid, alias ->
                                attendanceViewModel.cheerClassmate(uid, alias)
                            },
                            bottomBarPadding = bottomScrollPadding
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            state = state,
                            isVerifiedAdmin = isAdmin,
                            onEditProfile = { editingProfileInSettings = true },
                            onUpdatePreferences = { enabled, hour, minute, countExc ->
                                attendanceViewModel.updateReminderAndExcused(enabled, hour, minute, countExc)
                            },
                            onPreviewCheckInPopup = {
                                attendanceViewModel.openCheckInPopup(DateUtils.todayKey(), forcePreview = true)
                            },
                            onManualSync = { attendanceViewModel.triggerManualSync() },
                            onOpenAdminPanel = { if (isAdmin) showAdminPanel = true },
                            onSignOut = {
                                attendanceViewModel.setPresence(false)
                                BackgroundNotificationService.stop(context)
                                SyncScheduler.cancelBackgroundBroadcastAlarm(context)
                                scope.launch {
                                    LocalPreferencesStore(context).clearCachedStudentAudience()
                                }
                                AttendanceWidgetStore.saveAndRefresh(context, WidgetSnapshot(signedIn = false))
                                signOutGoogle(credentialManager, scope)
                            },
                            onSaveCustomAvatar = { base64 -> attendanceViewModel.updateCustomAvatar(base64) },
                            onOpenBaselineImport = { showBaselineImportDialog = true },
                            onClearBaseline = { attendanceViewModel.clearAttendancePercentageBaseline() },
                            onOpenPeriodEntry = { showPeriodAttendanceDialog = true },
                            onToggleSundayPrep = { enabled -> attendanceViewModel.setSundayPrepEnabled(enabled) },
                            onToggleAfterSchoolUnlockPrompt = { enabled ->
                                attendanceViewModel.setAfterSchoolUnlockPromptEnabled(enabled)
                            },
                            onToggleDangerZoneNudge = { enabled ->
                                attendanceViewModel.setDangerZoneNudgeEnabled(enabled)
                            },
                            onToggleInstantBackgroundAlerts = { enabled ->
                                attendanceViewModel.setInstantBackgroundAlertsEnabled(enabled)
                            },
                            onCheckBackgroundNotificationsNow = {
                                attendanceViewModel.checkBackgroundNotificationsNow()
                            },
                            isCheckingBackgroundAlerts = isCheckingBackgroundAlerts,
                            onUpdateAppearance = { mode, palette -> attendanceViewModel.setAppearance(mode, palette) },
                            onUpdateLiquidGlassStyle = { preset, intensity, ambient, motion, frostedHero ->
                                attendanceViewModel.setLiquidGlassStyle(
                                    preset = preset,
                                    intensity = intensity,
                                    ambientBackdropPreset = ambient,
                                    ambientMotionEnabled = motion,
                                    frostedHeroCardsEnabled = frostedHero
                                )
                            },
                            onUpdateWidgetThemeStyle = { style ->
                                attendanceViewModel.setWidgetThemeStyle(style)
                            },
                            onSubmitFeedback = { type, title, message, onDone ->
                                attendanceViewModel.submitFeedback(type, title, message, onDone)
                            },
                            isSubmittingFeedback = isSaving,
                            isCheckingUpdates = isCheckingUpdates,
                            updateStatusSummary = updateStatusSummary,
                            onCheckForUpdates = onCheckForUpdates,
                            onOpenGitHubReleases = onOpenGitHubReleases,
                            bottomBarPadding = bottomScrollPadding
                        )
                    }
                        }
                    }
                }
            }

            // Layer 2: Floating Liquid Glass Navigation (sibling overlay sampling contentBackdrop)
            if (useRail) {
                LiquidGlassNavigationRail(
                    backdrop = contentBackdrop,
                    items = navItems,
                    selectedIndex = currentTab.ordinal,
                    onItemSelected = { idx -> currentTab = AppTab.entries[idx] },
                    modifier = Modifier.align(Alignment.CenterStart)
                )
            } else {
                LiquidGlassBottomBar(
                    backdrop = contentBackdrop,
                    items = navItems,
                    selectedIndex = currentTab.ordinal,
                    onItemSelected = { idx -> currentTab = AppTab.entries[idx] },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            // Layer 3: Snackbar positioned safely above the floating glass bar
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (useRail) 16.dp else 94.dp, start = 16.dp, end = 16.dp)
            )
        }
    }

    // Smart Daily Check-In Modal Popup (Auto-triggered after reminder time OR manual tap)
    val manualCheckInIsPreview by attendanceViewModel.manualCheckInIsPreview.collectAsStateWithLifecycle()
    val rawCheckInDate = manualCheckInDate
        ?: if (state.shouldAutoShowCheckIn) DateUtils.todayKey() else null
    val activeCheckInDate = rawCheckInDate?.takeIf { d ->
        manualCheckInIsPreview || (
            !DateUtils.isWeekend(d) &&
                !state.calendarEvents.any { it.dateKey == d && it.nonSchoolDay } &&
                !state.isDateLocked(d) &&
                !state.isBeforeSchoolStart(d)
            )
    }

    if (activeCheckInDate != null) {
        val existingRec = remember(state.attendanceRecords, activeCheckInDate) {
            state.attendanceRecords.firstOrNull { it.dateKey == activeCheckInDate }
        }
        val activeDateMandatorySba = remember(state.personalMarkers, activeCheckInDate) {
            AttendanceCalculator.findMandatorySbaMarkersForDate(state.personalMarkers, activeCheckInDate)
        }
        DailyCheckInDialog(
            dateKey = activeCheckInDate,
            existingRecord = existingRec,
            subjects = state.profile?.subjects.orEmpty(),
            isSaving = isSaving,
            previewForStatus = { proposed ->
                AttendanceCalculator.previewCheckInImpact(
                    records = state.attendanceRecords,
                    dateKey = activeCheckInDate,
                    proposedStatus = proposed,
                    activeTerm = state.activeTerm,
                    thresholdPercent = state.activeTerm.minEligibilityPercent,
                    profile = state.profile,
                    periodBlocks = state.periodBlocks,
                    calendarEvents = state.calendarEvents,
                    schoolStartDate = state.effectiveSchoolStartDateKey
                )
            },
            mandatorySbaMarkers = activeDateMandatorySba,
            onDismiss = {
                attendanceViewModel.dismissCheckInPopup(
                    markDismissedToday = (manualCheckInDate == null)
                )
            },
            onSave = { status, subjectTags, note ->
                attendanceViewModel.logAttendance(activeCheckInDate, status, subjectTags, note)
            },
            onDelete = if (existingRec != null) {
                {
                    attendanceViewModel.deleteAttendance(activeCheckInDate)
                    attendanceViewModel.dismissCheckInPopup(markDismissedToday = false)
                }
            } else null
        )
    }

    if (showBaselineImportDialog) {
        AttendanceBaselineDialog(
            profile = state.profile,
            activeTerm = state.activeTerm,
            terms = state.terms,
            calendarEvents = state.calendarEvents,
            existingRecords = state.attendanceRecords,
            isSaving = isSaving,
            onDismiss = { showBaselineImportDialog = false },
            onSave = { startKey, endKey, pct, presentDays, absentDays ->
                attendanceViewModel.saveAttendancePercentageBaseline(
                    startDateKey = startKey,
                    endDateKey = endKey,
                    percentage = pct,
                    presentDays = presentDays,
                    absentDays = absentDays,
                    onComplete = { showBaselineImportDialog = false }
                )
            },
            onClearBaseline = {
                attendanceViewModel.clearAttendancePercentageBaseline()
            }
        )
    }

    if (showPeriodAttendanceDialog) {
        PeriodAttendanceDialog(
            profile = state.profile,
            calendarEvents = state.calendarEvents,
            existingRecords = state.attendanceRecords,
            existingPeriodBlocks = state.periodBlocks,
            isSaving = isSaving,
            onDismiss = { showPeriodAttendanceDialog = false },
            onSave = { startKey, endKey, totalDays, presentDays, absentDays, pct, mode, label ->
                attendanceViewModel.savePeriodBlock(
                    startDateKey = startKey,
                    endDateKey = endKey,
                    totalSchoolDays = totalDays,
                    presentDays = presentDays,
                    absentDays = absentDays,
                    percentage = pct,
                    entryMode = mode,
                    label = label,
                    onComplete = { showPeriodAttendanceDialog = false }
                )
            }
        )
    }

    // Post-Update "What's New & Bug Fixes" popup + First-Time / Post-Update Feedback Encouragement popup
    val installedVersion = BuildConfig.VERSION_NAME
    val showWhatsNewDialog = state.localPrefsLoaded &&
        state.profile?.setupCompleted == true &&
        !editingProfileInSettings &&
        !showAdminPanel &&
        state.lastSeenAppVersion != installedVersion
    val showFeedbackWelcomeDialog = state.localPrefsLoaded &&
        state.profile?.setupCompleted == true &&
        !editingProfileInSettings &&
        !showAdminPanel &&
        !showWhatsNewDialog &&
        state.lastFeedbackPromptVersion != installedVersion

    if (showWhatsNewDialog) {
        var resolvedReleaseNotes by remember(installedVersion) {
            mutableStateOf(ReleaseNotesCatalog.forVersion(installedVersion))
        }
        LaunchedEffect(installedVersion) {
            val remoteBody = AppUpdateChecker.fetchReleaseNotesForVersion(context, installedVersion)
            if (!remoteBody.isNullOrBlank()) {
                resolvedReleaseNotes = ReleaseNotesCatalog.forVersion(
                    installedVersion = installedVersion,
                    remoteMarkdown = remoteBody
                )
            }
        }
        WhatsNewDialog(
            releaseNotes = resolvedReleaseNotes,
            onContinue = {
                feedbackPromptIsAfterUpdate = true
                attendanceViewModel.markAppVersionSeen(installedVersion)
            }
        )
    } else if (showFeedbackWelcomeDialog) {
        FeedbackWelcomeDialog(
            isAfterUpdate = feedbackPromptIsAfterUpdate,
            onGoToSettings = {
                attendanceViewModel.markFeedbackPromptShown(installedVersion)
                currentTab = AppTab.SETTINGS
            },
            onDismiss = {
                attendanceViewModel.markFeedbackPromptShown(installedVersion)
            }
        )
    }
}
