package com.example

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.AppThemeMode
import com.example.domain.model.DownloadRecord
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.VideoMaxTheme
import com.example.ui.viewmodel.VideoMaxViewModel

enum class MainTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("home", "Home", Icons.Filled.Home, Icons.Outlined.Home),
    DOWNLOADS("downloads", "Downloads", Icons.Filled.CloudDownload, Icons.Outlined.CloudDownload),
    HISTORY("history", "History", Icons.Filled.History, Icons.Outlined.History),
    SETTINGS("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {

    private val viewModel: VideoMaxViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (preferences.themeMode) {
                AppThemeMode.MIDNIGHT_NAVY, AppThemeMode.AMOLED_DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> systemDark
            }

            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.Transparent.toArgb())
                    } else {
                        SystemBarStyle.light(Color.Transparent.toArgb(), Color.Transparent.toArgb())
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.Transparent.toArgb())
                    } else {
                        SystemBarStyle.light(Color.Transparent.toArgb(), Color.Transparent.toArgb())
                    }
                )
                onDispose {}
            }

            VideoMaxTheme(themeMode = preferences.themeMode) {
                VideoMaxAppShell(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            if (!sharedText.isNullOrBlank()) {
                val urlMatch = Regex("""https://\S+""").find(sharedText)?.value ?: sharedText
                viewModel.applySampleOrSharedUrl(urlMatch, autoValidate = true)
            }
        }
    }
}

@Composable
private fun VideoMaxAppShell(viewModel: VideoMaxViewModel) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var currentTab by rememberSaveable { mutableStateOf(MainTab.HOME) }

    val urlInput by viewModel.urlInput.collectAsStateWithLifecycle()
    val inspectionResult by viewModel.inspectionResult.collectAsStateWithLifecycle()
    val selectedFormatId by viewModel.selectedFormatId.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val filteredHistory by viewModel.filteredHistoryDownloads.collectAsStateWithLifecycle()
    val allHistory by viewModel.allHistoryDownloads.collectAsStateWithLifecycle()
    val historyFilter by viewModel.historyFilter.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val networkState by viewModel.networkState.collectAsStateWithLifecycle()
    val storageSummary by viewModel.storageSummary.collectAsStateWithLifecycle()

    // Collect transient Snackbar messages from ViewModel
    LaunchedEffect(Unit) {
        viewModel.uiMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // BackHandler: return to Home tab from secondary tabs
    BackHandler(enabled = currentTab != MainTab.HOME) {
        currentTab = MainTab.HOME
    }

    // Runtime permission launcher for Android 13+ download completion notifications
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { /* Optional notification permission; downloads proceed either way */ }
    )

    // Runtime permission launcher strictly for legacy Android 8-9 public Downloads writes
    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            if (granted) {
                viewModel.executeStagedDownload()
                currentTab = MainTab.DOWNLOADS
            } else {
                viewModel.clearPendingPermissionDownload()
                viewModel.emitMessage(context.getString(R.string.msg_storage_permission_needed))
            }
        }
    )

    // Storage Access Framework custom folder picker (zero broad storage permissions)
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { treeUri ->
            if (treeUri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                }
                val label = extractReadableFolderName(treeUri)
                viewModel.setCustomFolder(treeUri.toString(), label)
            }
        }
    )

    fun triggerDownloadWithPermissionChecks(
        info: com.example.domain.model.InspectedVideoInfo,
        format: com.example.domain.model.VideoFormatOption
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifGranted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (viewModel.requiresLegacyStoragePermission()) {
            val writeGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!writeGranted) {
                viewModel.stageDownloadForPermission(info, format)
                legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }

        viewModel.startDownload(info, format) {
            currentTab = MainTab.DOWNLOADS
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 4.dp
                    ) {
                        MainTab.entries.forEach { tab ->
                            val isSelected = currentTab == tab
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { currentTab = tab },
                                modifier = Modifier.testTag("nav_tab_${tab.route}"),
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        isSelected = isSelected,
                                        activeCount = activeDownloads.size
                                    )
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        MainTab.entries.forEach { tab ->
                            val isSelected = currentTab == tab
                            NavigationRailItem(
                                selected = isSelected,
                                onClick = { currentTab = tab },
                                modifier = Modifier.testTag("nav_rail_${tab.route}"),
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        isSelected = isSelected,
                                        activeCount = activeDownloads.size
                                    )
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    ) {
                        when (currentTab) {
                            MainTab.HOME -> HomeScreen(
                                urlInput = urlInput,
                                inspectionResult = inspectionResult,
                                selectedFormatId = selectedFormatId,
                                networkState = networkState,
                                onUrlChange = viewModel::onUrlInputChange,
                                onPasteClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                        as? ClipboardManager
                                    val pasted = clipboard?.primaryClip
                                        ?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)
                                        ?.coerceToText(context)
                                        ?.toString()
                                        ?.trim()
                                    if (pasted.isNullOrBlank()) {
                                        viewModel.emitMessage(context.getString(R.string.msg_clipboard_empty))
                                    } else {
                                        viewModel.onUrlInputChange(pasted)
                                        viewModel.emitMessage(context.getString(R.string.msg_url_pasted))
                                    }
                                },
                                onClearClick = viewModel::clearUrlInput,
                                onValidateClick = viewModel::validateCurrentUrl,
                                onSampleSelected = { sampleUrl ->
                                    viewModel.applySampleOrSharedUrl(sampleUrl, autoValidate = true)
                                },
                                onFormatSelected = viewModel::selectFormat,
                                onStartDownload = ::triggerDownloadWithPermissionChecks,
                                onOpenYouTube = { url -> openExternalUrl(context, url, viewModel) },
                                onOpenInBrowser = { url -> openExternalUrl(context, url, viewModel) },
                                onSettingsClick = { currentTab = MainTab.SETTINGS }
                            )

                            MainTab.DOWNLOADS -> DownloadsScreen(
                                activeDownloads = activeDownloads,
                                onPause = viewModel::pauseDownload,
                                onResume = viewModel::resumeDownload,
                                onCancel = viewModel::cancelDownload,
                                onGoToHome = { currentTab = MainTab.HOME }
                            )

                            MainTab.HISTORY -> HistoryScreen(
                                historyItems = filteredHistory,
                                selectedFilter = historyFilter,
                                onFilterSelected = viewModel::setHistoryFilter,
                                onOpenFile = { record -> openDownloadedFile(context, record, viewModel) },
                                onShareFile = { record -> shareDownloadedFile(context, record, viewModel) },
                                onRetry = { id ->
                                    viewModel.retryDownload(id)
                                    currentTab = MainTab.DOWNLOADS
                                },
                                onDeleteItem = viewModel::deleteHistoryItem
                            )

                            MainTab.SETTINGS -> SettingsScreen(
                                preferences = preferences,
                                storageSummary = storageSummary,
                                historyCount = allHistory.size,
                                onSelectFolderOption = viewModel::setDownloadFolder,
                                onPickCustomFolder = { folderPickerLauncher.launch(null) },
                                onSelectThemeMode = viewModel::setThemeMode,
                                onToggleWifiOnly = viewModel::setWifiOnly,
                                onToggleUseSystemDm = viewModel::setUseSystemDownloadManager,
                                onRefreshStorage = viewModel::refreshStorageSummary,
                                onClearHistory = viewModel::clearHistory
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIconWithBadge(
    tab: MainTab,
    isSelected: Boolean,
    activeCount: Int
) {
    val icon = if (isSelected) tab.selectedIcon else tab.unselectedIcon
    if (tab == MainTab.DOWNLOADS && activeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White
                ) {
                    Text(activeCount.toString())
                }
            }
        ) {
            Icon(imageVector = icon, contentDescription = tab.label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = tab.label)
    }
}

private fun openExternalUrl(
    context: Context,
    url: String,
    viewModel: VideoMaxViewModel
) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        viewModel.emitMessage("No app available to open this link.")
    }
}

private fun openDownloadedFile(
    context: Context,
    record: DownloadRecord,
    viewModel: VideoMaxViewModel
) {
    val uriString = record.localUri
    if (uriString.isNullOrBlank()) {
        viewModel.emitMessage(context.getString(R.string.msg_file_not_found))
        return
    }
    runCatching {
        val uri = Uri.parse(uriString)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, record.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open ${record.fileName}"))
    }.onFailure {
        viewModel.emitMessage(context.getString(R.string.msg_file_not_found))
    }
}

private fun shareDownloadedFile(
    context: Context,
    record: DownloadRecord,
    viewModel: VideoMaxViewModel
) {
    val uriString = record.localUri
    if (uriString.isNullOrBlank()) {
        viewModel.emitMessage(context.getString(R.string.msg_file_not_found))
        return
    }
    runCatching {
        val uri = Uri.parse(uriString)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = record.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, record.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${record.fileName}"))
    }.onFailure {
        viewModel.emitMessage("Unable to share this file.")
    }
}

private fun extractReadableFolderName(treeUri: Uri): String {
    return runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        docId.substringAfter(':', docId).ifBlank { "Selected Folder" }
    }.getOrDefault("Selected Folder")
}
