package app.saljjak.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.saljjak.CoreState
import app.saljjak.MainActivity
import app.saljjak.container
import app.saljjak.security.KeyManager
import app.saljjak.ui.archive.ArchiveScreen
import app.saljjak.ui.chat.ChatScreen
import app.saljjak.ui.chat.GalleryScreen
import app.saljjak.ui.chat.ImageViewerScreen
import app.saljjak.ui.common.ConfirmDialog
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.conversations.ConversationsScreen
import app.saljjak.ui.lock.LockScreen
import app.saljjak.ui.search.SearchScreen
import app.saljjak.ui.settings.AppsSettingsScreen
import app.saljjak.ui.settings.BackupScreen
import app.saljjak.ui.settings.DiagnosticsScreen
import app.saljjak.ui.settings.DisplaySettingsScreen
import app.saljjak.ui.settings.ExclusionsScreen
import app.saljjak.ui.settings.FloatingSettingsScreen
import app.saljjak.ui.settings.KeywordEditScreen
import app.saljjak.ui.settings.KeywordsScreen
import app.saljjak.ui.settings.SecurityScreen
import app.saljjak.ui.settings.SettingsScreen
import app.saljjak.ui.settings.SetupScreen
import app.saljjak.ui.settings.StorageScreen
import app.saljjak.ui.theme.SaljjakTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object Routes {
    const val CONVERSATIONS = "conversations"
    const val SEARCH = "search"
    const val ARCHIVE = "archive"
    const val SETTINGS = "settings"
    fun chat(roomId: Long, focusMessageId: Long = 0) = "chat/$roomId?focus=$focusMessageId"
    fun gallery(roomId: Long) = "gallery/$roomId"
    fun viewer(mediaId: Long) = "viewer/$mediaId"
    fun keyword(id: Long) = "settings/keyword/$id"
}

@Composable
fun AppRoot(activity: MainActivity) {
    val container = activity.container
    val settings by container.settingsState.collectAsState()
    SaljjakTheme(mode = settings.theme, fontScale = settings.fontScale) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val coreState by container.core.collectAsState()
            val locked by container.lockManager.locked.collectAsState()
            val showLock = settings.lockEnabled && locked
            Box(Modifier.fillMaxSize()) {
                // 잠금 중에는 아래 화면을 접근성 트리에서도 숨긴다(화면 위치는 유지되어 잠금 해제 후 그대로 복귀).
                Box(Modifier.fillMaxSize().then(if (showLock) Modifier.clearAndSetSemantics { } else Modifier)) {
                    when (val st = coreState) {
                        CoreState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        is CoreState.KeyError -> if (!showLock) KeyErrorScreen(st.failure)
                        is CoreState.Ready -> {
                            CompositionLocalProvider(LocalCore provides st.core) {
                                if (!settings.onboardingDone) SetupScreen() else MainNav(activity)
                            }
                        }
                    }
                }
                if (showLock) {
                    // 불투명 Surface가 아래 화면의 터치·표시를 모두 가린다.
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        LockScreen(activity)
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyErrorScreen(failure: KeyManager.Failure) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    val reason = when (failure) {
        KeyManager.Failure.KEYSTORE_KEY_MISSING -> "기기 보안 저장소(Keystore)의 암호화 키가 사라졌습니다. 기기 초기화·보안 설정 변경 후 발생할 수 있습니다."
        KeyManager.Failure.KEY_FILE_MISSING -> "암호화 키 파일이 없습니다."
        KeyManager.Failure.KEY_FILE_CORRUPT -> "암호화 키 파일이 손상되었습니다."
        KeyManager.Failure.DECRYPT_FAILED -> "저장된 데이터를 암호화 키로 열 수 없습니다."
        KeyManager.Failure.KEYSTORE_ERROR -> "기기 보안 저장소(Keystore)를 사용할 수 없습니다."
    }
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Text("저장된 기록을 열 수 없습니다", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text(reason, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "이 상태에서는 새 메시지도 기록되지 않습니다. 기존 기록은 이 기기의 키 없이는 복호화할 수 없습니다. " +
                "암호화 백업 파일이 있다면 초기화 후 [설정 › 백업 및 복원]에서 복원할 수 있습니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = { confirm = true }) { Text("기록 초기화 후 새로 시작") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { ctx.container.retryOpen() }) { Text("다시 시도") }
    }
    if (confirm) {
        ConfirmDialog(
            title = "기록 초기화",
            text = "열 수 없는 기존 기록과 이미지를 모두 삭제하고 새 암호화 키를 만듭니다. 되돌릴 수 없습니다.",
            confirmLabel = "초기화", destructive = true,
            onConfirm = { scope.launch { ctx.container.resetAllData() } },
            onDismiss = { confirm = false },
        )
    }
}

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val selectedIcon: androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab(Routes.CONVERSATIONS, "대화", Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat),
    Tab(Routes.SEARCH, "검색", Icons.Outlined.Search, Icons.Filled.Search),
    Tab(Routes.ARCHIVE, "보관함", Icons.Outlined.Inventory2, Icons.Filled.Inventory2),
    Tab(Routes.SETTINGS, "설정", Icons.Outlined.Settings, Icons.Filled.Settings),
)

@Composable
private fun MainNav(activity: MainActivity) {
    val nav = rememberNavController()
    val core = LocalCore.current
    val pending by activity.pendingRoom.collectAsState()
    LaunchedEffect(pending) {
        val id = pending ?: return@LaunchedEffect
        // 잠금 해제 후에 대화방을 연다(잠긴 상태에서 열면 메시지가 확인 처리될 수 있음).
        activity.container.lockManager.locked.first { !it || !activity.container.settingsState.value.lockEnabled }
        activity.pendingRoom.value = null
        nav.navigate(Routes.chat(id)) { launchSingleTop = true }
    }
    // 앱을 열 때 자동 삭제가 필요한지 확인(24시간에 한 번)
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { core.retention.runIfDue() } }
    }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBottom = route in tabs.map { it.route }
    val unread by remember { core.db.messages().observeTotalUnread() }.collectAsState(initial = 0)

    androidx.compose.material3.Scaffold(
        bottomBar = {
            if (showBottom) {
                NavigationBar {
                    tabs.forEach { t ->
                        val selected = route == t.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                nav.navigate(t.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (t.route == Routes.CONVERSATIONS && unread > 0) {
                                    BadgedBox(badge = { Badge { Text(if (unread > 999) "999+" else unread.toString()) } }) {
                                        Icon(if (selected) t.selectedIcon else t.icon, null)
                                    }
                                } else Icon(if (selected) t.selectedIcon else t.icon, null)
                            },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
        // 하단 탭이 없는 화면(대화방·설정 상세 등)이 내비게이션 바에 가리지 않도록 여백을 준다.
        // 위쪽은 각 화면의 상단 바가 처리하고, 사진 확대 화면은 배경을 끝까지 채우므로 스스로 처리한다.
        contentWindowInsets = if (route?.startsWith("viewer/") == true) WindowInsets(0)
        else WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { padding ->
        NavHost(nav, startDestination = Routes.CONVERSATIONS, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            graph(nav)
        }
    }
}

private fun androidx.navigation.NavGraphBuilder.graph(nav: NavHostController) {
    composable(Routes.CONVERSATIONS) {
        ConversationsScreen(
            onOpenRoom = { nav.navigate(Routes.chat(it)) },
            onOpenSettings = { r -> nav.navigate(r) },
        )
    }
    composable(Routes.SEARCH) {
        SearchScreen(onOpenMessage = { roomId, msgId -> nav.navigate(Routes.chat(roomId, msgId)) })
    }
    composable(Routes.ARCHIVE) {
        ArchiveScreen(
            onOpenRoom = { nav.navigate(Routes.chat(it)) },
            onOpenMessage = { roomId, msgId -> nav.navigate(Routes.chat(roomId, msgId)) },
            onOpenImage = { nav.navigate(Routes.viewer(it)) },
        )
    }
    composable(Routes.SETTINGS) { SettingsScreen(onNavigate = { nav.navigate(it) }) }
    composable(
        "chat/{roomId}?focus={focus}",
        arguments = listOf(
            navArgument("roomId") { type = NavType.LongType },
            navArgument("focus") { type = NavType.LongType; defaultValue = 0L },
        ),
    ) { entry ->
        ChatScreen(
            roomId = entry.arguments?.getLong("roomId") ?: 0,
            focusMessageId = entry.arguments?.getLong("focus") ?: 0,
            onBack = { nav.popBackStack() },
            onOpenGallery = { nav.navigate(Routes.gallery(it)) },
            onOpenImage = { nav.navigate(Routes.viewer(it)) },
        )
    }
    composable("gallery/{roomId}", arguments = listOf(navArgument("roomId") { type = NavType.LongType })) { entry ->
        GalleryScreen(
            roomId = entry.arguments?.getLong("roomId") ?: 0,
            onBack = { nav.popBackStack() },
            onOpenImage = { nav.navigate(Routes.viewer(it)) },
        )
    }
    composable("viewer/{mediaId}", arguments = listOf(navArgument("mediaId") { type = NavType.LongType })) { entry ->
        ImageViewerScreen(mediaId = entry.arguments?.getLong("mediaId") ?: 0, onBack = { nav.popBackStack() })
    }
    composable("settings/apps") { AppsSettingsScreen(onBack = { nav.popBackStack() }) }
    composable("settings/exclusions") { ExclusionsScreen(onBack = { nav.popBackStack() }) }
    composable("settings/keywords") {
        KeywordsScreen(onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.keyword(it)) })
    }
    composable("settings/keyword/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
        KeywordEditScreen(ruleId = entry.arguments?.getLong("id") ?: 0, onBack = { nav.popBackStack() })
    }
    composable("settings/floating") { FloatingSettingsScreen(onBack = { nav.popBackStack() }) }
    composable("settings/security") { SecurityScreen(onBack = { nav.popBackStack() }) }
    composable("settings/storage") { StorageScreen(onBack = { nav.popBackStack() }) }
    composable("settings/backup") { BackupScreen(onBack = { nav.popBackStack() }) }
    composable("settings/display") { DisplaySettingsScreen(onBack = { nav.popBackStack() }) }
    composable("settings/diagnostics") { DiagnosticsScreen(onBack = { nav.popBackStack() }) }
}
