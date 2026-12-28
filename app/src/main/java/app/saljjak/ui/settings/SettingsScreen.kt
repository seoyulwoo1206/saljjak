package app.saljjak.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BubbleChart
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.saljjak.BuildConfig
import app.saljjak.capture.ServiceStatus
import app.saljjak.data.db.TrackedAppEntity
import app.saljjak.ui.common.AppIcon
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.SectionHeader
import app.saljjak.ui.common.SettingRow
import app.saljjak.ui.common.StatusPill
import app.saljjak.ui.common.SwitchRow
import app.saljjak.ui.common.rememberContainer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScaffold(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
                title = { Text(title) },
            )
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), content = content)
    }
}

@Composable
fun rememberListenerGranted(): Boolean {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ServiceStatus.isPermissionGranted(ctx)) }
    LifecycleResumeEffect(Unit) {
        granted = ServiceStatus.isPermissionGranted(ctx)
        onPauseOrDispose { }
    }
    return granted
}

private const val RELEASE_PAGE = "https://github.com/seoyulwoo1206/saljjak/releases/latest"

/** 이 앱은 인터넷 권한이 없으므로 새 버전을 직접 조회하지 않는다. 사용자가 누를 때만 고정 주소를 브라우저로 연다. */
private fun openReleasePage(ctx: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(RELEASE_PAGE)).addCategory(Intent.CATEGORY_BROWSABLE)
    if (runCatching { ctx.startActivity(intent) }.isFailure) {
        Toast.makeText(ctx, "웹페이지를 열 브라우저가 없습니다", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onNavigate: (String) -> Unit) {
    val ctx = LocalContext.current
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val settings by container.settingsState.collectAsState()
    val status by ServiceStatus.state.collectAsState()
    val granted = rememberListenerGranted()

    Scaffold(
        topBar = { TopAppBar(title = { Text("설정") }) },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                SettingRow(
                    "서비스 상태",
                    when {
                        !granted -> "알림 접근 권한이 없습니다"
                        settings.capturePaused -> "일시정지됨"
                        status.connected -> "정상적으로 기록 중"
                        else -> "서비스 연결 대기 중"
                    },
                    Icons.Outlined.MonitorHeart,
                    trailing = { StatusPill(if (granted && status.connected && !settings.capturePaused) "작동 중" else "확인 필요", granted && status.connected && !settings.capturePaused) },
                    onClick = { onNavigate("settings/diagnostics") },
                )
            }
            item {
                SwitchRow(
                    "메시지 기록 일시정지", "켜면 새 알림을 저장하지 않습니다", settings.capturePaused, icon = Icons.Outlined.PauseCircle,
                ) { v -> scope.launch { container.settings.setCapturePaused(v) } }
            }
            item { SectionHeader("기록") }
            item { SettingRow("기록할 앱", "기록 대상 메신저 선택", Icons.Outlined.Apps) { onNavigate("settings/apps") } }
            item { SettingRow("기록 제외 대상", "특정 발신자·대화방 제외", Icons.Outlined.Block) { onNavigate("settings/exclusions") } }
            item {
                SwitchRow("이미지 저장", "알림에 포함된 사진·이모티콘을 암호화하여 저장", settings.saveImages, icon = Icons.Outlined.Image) { v ->
                    scope.launch { container.settings.setSaveImages(v) }
                }
            }
            item { SectionHeader("알림 및 표시") }
            item { SettingRow("키워드 알림", "특정 단어·발신자 메시지에 별도 알림", Icons.Outlined.NotificationsActive) { onNavigate("settings/keywords") } }
            item { SettingRow("플로팅 버튼", if (settings.floatingEnabled) "사용 중" else "사용 안 함", Icons.Outlined.BubbleChart) { onNavigate("settings/floating") } }
            item { SettingRow("테마 및 글자 크기", null, Icons.Outlined.Palette) { onNavigate("settings/display") } }
            item { SectionHeader("보안 및 데이터") }
            item { SettingRow("보안 및 잠금", if (settings.lockEnabled) "잠금 사용 중" else "잠금 사용 안 함", Icons.Outlined.Security) { onNavigate("settings/security") } }
            item { SettingRow("저장 공간", "사용량 확인 및 자동 삭제", Icons.Outlined.Storage) { onNavigate("settings/storage") } }
            item { SettingRow("백업 및 내보내기", "암호화 백업·복원, TXT/CSV/JSON", Icons.Outlined.Backup) { onNavigate("settings/backup") } }
            item { SettingRow("문제 해결 및 진단", null, Icons.Outlined.MonitorHeart) { onNavigate("settings/diagnostics") } }
            item {
                SettingRow(
                    "업데이트 확인",
                    "현재 버전 ${BuildConfig.VERSION_NAME} · 브라우저에서 최신 버전 페이지를 엽니다. 숫자가 더 크면 받아서 이 앱 위에 설치하세요(앱을 지우면 기록도 사라집니다).",
                    Icons.Outlined.SystemUpdate,
                ) { openReleasePage(ctx) }
            }
            item {
                Text(
                    "이 앱은 인터넷 권한이 없으며 모든 데이터는 이 기기 안에만 암호화되어 저장됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

/** 첫 실행: 알림 접근 권한 안내 + 기록할 앱 확인 */
@Composable
fun SetupScreen() {
    val ctx = LocalContext.current
    val container = rememberContainer()
    val core = LocalCore.current
    val scope = rememberCoroutineScope()
    val granted = rememberListenerGranted()
    val apps by remember { core.db.trackedApps().observeAll() }.collectAsState(initial = emptyList())

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(24.dp)) {
                    Text("시작하기", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "이 앱은 휴대폰에 표시되는 알림을 기기 안에 암호화하여 기록합니다. " +
                            "메신저를 해킹하거나 서버에 접속하지 않으며, 알림이 오지 않은 메시지는 기록할 수 없습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                SectionHeader("1. 알림 접근 권한")
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(if (granted) "허용됨" else "필요", granted)
                    Spacer(Modifier.width(12.dp))
                    if (!granted) {
                        Button(onClick = {
                            container.lockManager.allowExternalScreen()
                            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }) { Text("설정에서 허용") }
                    }
                }
                Text(
                    "설정 화면에서 '살짝보기'를 찾아 허용하세요. 제한된 설정 안내가 나오면 [앱 정보 › ⋮ › 제한된 설정 허용] 후 다시 시도하세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            item { SectionHeader("2. 기록할 앱 (설치된 주요 메신저)") }
            if (apps.isEmpty()) {
                item {
                    Text(
                        "설치된 주요 메신저를 찾지 못했습니다. 시작 후 [설정 › 기록할 앱]에서 직접 추가하세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            // 카카오톡 등 주요 메신저를 기본 목록 순서대로 위에 표시
            val ordered = apps.sortedBy { a -> app.saljjak.util.KnownApps.list.indexOfFirst { it.packageName == a.packageName }.let { if (it < 0) Int.MAX_VALUE else it } }
            items(ordered, key = { it.packageName }) { app ->
                AppCheckRow(app) { v -> scope.launch { core.db.trackedApps().upsert(app.copy(enabled = v)) } }
            }
            item {
                Text(
                    "다른 앱은 시작 후 [설정 › 기록할 앱]에서 추가할 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            OutlinedButton(onClick = { scope.launch { container.settings.setOnboardingDone(true) } }, modifier = Modifier.weight(1f)) { Text("나중에") }
            Spacer(Modifier.width(12.dp))
            Button(onClick = {
                scope.launch { container.settings.setOnboardingDone(true) }
                ServiceStatus.requestRebind(ctx)
            }, modifier = Modifier.weight(1f), enabled = granted) { Text("시작") }
        }
    }
}

@Composable
private fun AppCheckRow(app: TrackedAppEntity, onChange: (Boolean) -> Unit) {
    SettingRow(
        app.label, if (app.packageName == "com.kakao.talk") "최적화 대상" else null,
        trailing = { Checkbox(checked = app.enabled, onCheckedChange = onChange) },
        onClick = { onChange(!app.enabled) },
    )
}

@Composable
fun AppRowIcon(pkg: String) = AppIcon(pkg, 32.dp)
