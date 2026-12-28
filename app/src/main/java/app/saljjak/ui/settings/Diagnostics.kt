package app.saljjak.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.saljjak.BuildConfig
import app.saljjak.capture.ServiceStatus
import app.saljjak.floating.ForegroundAppChecker
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.SectionHeader
import app.saljjak.ui.common.SettingRow
import app.saljjak.ui.common.StatusPill
import app.saljjak.ui.common.TimeFormat
import app.saljjak.ui.common.rememberContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val core = LocalCore.current
    val container = rememberContainer()
    val settings by container.settingsState.collectAsState()
    val status by ServiceStatus.state.collectAsState()
    var granted by remember { mutableStateOf(ServiceStatus.isPermissionGranted(ctx)) }
    var batteryExempt by remember { mutableStateOf(false) }
    var notifAllowed by remember { mutableStateOf(container.alerts.canPost()) }
    var overlay by remember { mutableStateOf(container.floating.canDraw()) }
    var usage by remember { mutableStateOf(false) }
    var selfTestStarted by remember { mutableStateOf(0L) }
    val pm = remember { ctx.getSystemService(PowerManager::class.java) }

    LifecycleResumeEffect(Unit) {
        granted = ServiceStatus.isPermissionGranted(ctx)
        batteryExempt = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
        notifAllowed = container.alerts.canPost()
        overlay = container.floating.canDraw()
        usage = ForegroundAppChecker(ctx).hasPermission()
        onPauseOrDispose { }
    }
    val last24h by produceState(0, status.capturedThisProcess) {
        value = withContext(Dispatchers.IO) { core.db.messages().countReceivedSince(System.currentTimeMillis() - 86_400_000L) }
    }
    LaunchedEffect(selfTestStarted) {
        if (selfTestStarted > 0) {
            delay(5000)
            if (ServiceStatus.state.value.selfTestReceivedAt < selfTestStarted) selfTestStarted = -selfTestStarted
        }
    }

    fun open(intent: Intent) {
        container.lockManager.allowExternalScreen()
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    SubScaffold("문제 해결 및 진단", onBack) {
        item { SectionHeader("현재 상태") }
        item {
            SettingRow("알림 접근 권한", if (granted) "허용됨" else "꺼져 있음 — 메시지를 기록할 수 없습니다",
                trailing = { StatusPill(if (granted) "정상" else "필요", granted) }) {
                open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        item {
            SettingRow(
                "수집 서비스 연결",
                buildString {
                    append(if (status.connected) "연결됨" else "연결 안 됨")
                    if (status.lastConnectedAt > 0) append(" · 마지막 연결 ${TimeFormat.dateTime(status.lastConnectedAt)}")
                    if (status.lastDisconnectedAt > 0) append("\n마지막 끊김 ${TimeFormat.dateTime(status.lastDisconnectedAt)}")
                },
                trailing = { StatusPill(if (status.connected) "정상" else "끊김", status.connected) },
            ) { ServiceStatus.requestRebind(ctx) }
        }
        item {
            SettingRow("기록 상태", if (settings.capturePaused) "일시정지됨" else "기록 중",
                trailing = { StatusPill(if (settings.capturePaused) "일시정지" else "정상", !settings.capturePaused) })
        }
        item {
            SettingRow(
                "최근 기록",
                "최근 24시간 ${last24h}개 저장" +
                    (if (settings.lastCapturedAt > 0) " · 마지막 저장 ${TimeFormat.dateTime(settings.lastCapturedAt)}" else "") +
                    (if (status.lastEventAt > 0) "\n마지막 알림 수신 ${TimeFormat.dateTime(status.lastEventAt)}" else ""),
            )
        }
        if (status.droppedNoKey > 0 || status.lastError != null) {
            item {
                SettingRow(
                    "오류",
                    buildString {
                        if (status.droppedNoKey > 0) append("암호화 키를 쓸 수 없어 저장하지 못한 알림 ${status.droppedNoKey}개\n")
                        status.lastError?.let { append("마지막 오류 종류: $it") }
                    },
                )
            }
        }
        item {
            SettingRow(
                "수집 동작 점검",
                when {
                    selfTestStarted > 0 && status.selfTestReceivedAt >= selfTestStarted -> "정상: 서비스가 테스트 알림을 받았습니다 (저장되지 않음)"
                    selfTestStarted > 0 -> "테스트 알림 확인 중…"
                    selfTestStarted < 0 -> "서비스가 테스트 알림을 받지 못했습니다. 알림 접근 권한을 껐다 켜 보세요."
                    !notifAllowed -> "테스트하려면 이 앱의 알림 권한이 필요합니다 (키워드 알림 설정에서 허용)"
                    else -> "눌러서 테스트 알림을 보내고 서비스가 받는지 확인합니다"
                },
                enabled = notifAllowed && granted,
            ) {
                selfTestStarted = System.currentTimeMillis()
                if (!container.alerts.postSelfTest()) selfTestStarted = -selfTestStarted
            }
        }

        item { SectionHeader("배터리 및 기기 설정 (갤럭시)") }
        item {
            SettingRow(
                "배터리 최적화 예외",
                if (batteryExempt) "예외로 설정됨" else "최적화 중 — One UI 절전 정책으로 서비스 연결이 늦어지거나 끊길 수 있습니다",
                trailing = { StatusPill(if (batteryExempt) "예외" else "권장", batteryExempt) },
            ) { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        item {
            SettingRow("앱 정보 열기", "배터리 › '제한 없음' 선택, 사용하지 않는 앱 권한 해제 끄기를 권장합니다") {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }
        }
        item {
            Text(
                "갤럭시: 설정 › 배터리 › 백그라운드 사용 한도 › '절전 예외 앱'에 이 앱을 추가하고, '사용하지 않는 앱을 절전 상태로 전환'에 포함되지 않았는지 확인하세요. " +
                    "운영체제가 서비스 실행을 항상 보장하지는 않으므로 위 상태를 가끔 확인하는 것이 좋습니다.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        item { SectionHeader("기타 권한") }
        item { SettingRow("이 앱의 알림 (키워드 알림)", if (notifAllowed) "허용됨" else "꺼져 있음", trailing = { StatusPill(if (notifAllowed) "허용" else "꺼짐", notifAllowed) }) {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        } }
        item { SettingRow("다른 앱 위에 표시 (플로팅)", if (overlay) "허용됨" else "허용 안 함 (플로팅 버튼 사용 시에만 필요)") {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        } }
        status.floatingNote?.let { note -> item { SettingRow("플로팅 버튼 마지막 동작", note) } }
        item { SettingRow("사용 정보 접근 (플로팅 제외 앱)", if (usage) "허용됨" else "허용 안 함 (플로팅 제외 앱 기능에만 필요)") {
            open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        } }

        item { SectionHeader("기록되지 않는 경우") }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                listOf(
                    "PC·태블릿 카카오톡을 사용 중이면 휴대폰에 알림이 오지 않아 기록되지 않습니다.",
                    "메신저에서 '메시지 미리보기'를 끄면 알림에 내용이 없어 '새 메시지' 같은 문구만 기록됩니다.",
                    "알림을 끈 대화방(무음·알림 끄기)은 알림이 생성되지 않으면 기록할 수 없습니다.",
                    "앱 설치·권한 허용 이전의 메시지, 알림에 없는 원본 사진·동영상은 기록할 수 없습니다.",
                    "내가 보낸 메시지는 메신저가 알림에 넣어 준 경우(주로 알림창에서 바로 답장)에만 기록됩니다. 메신저 앱 안에서 보낸 메시지는 알림이 생기지 않아 기록할 수 없습니다.",
                    "상대방이 메시지를 삭제해도 이미 기록된 내용은 유지됩니다. 단, 이 앱은 삭제 여부를 알 수 없으므로 '삭제된 메시지' 표시를 하지 않습니다.",
                    "인증번호처럼 안드로이드가 민감 알림으로 보호하는 내용은 기록되지 않을 수 있습니다(운영체제 보호 기능).",
                ).forEach {
                    Text("• $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 3.dp))
                }
            }
        }
        item { SectionHeader("앱 정보") }
        item { SettingRow("버전", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") }
        item { SettingRow("네트워크", "인터넷 권한 없음 · 외부 서버·분석·광고 SDK 없음") }
    }
}
