package app.saljjak.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.saljjak.data.settings.ThemeMode
import app.saljjak.floating.ForegroundAppChecker
import app.saljjak.ui.common.ConfirmDialog
import app.saljjak.ui.common.SectionHeader
import app.saljjak.ui.common.SettingRow
import app.saljjak.ui.common.StatusPill
import app.saljjak.ui.common.SwitchRow
import app.saljjak.ui.common.rememberContainer
import app.saljjak.ui.lock.PinSetupDialog
import app.saljjak.ui.lock.biometricAvailable
import app.saljjak.ui.lock.showBiometricPrompt
import app.saljjak.util.InstalledApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FloatingSettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val s by container.settingsState.collectAsState()
    val checker = remember { ForegroundAppChecker(ctx) }
    var canDraw by remember { mutableStateOf(container.floating.canDraw()) }
    var usage by remember { mutableStateOf(checker.hasPermission()) }
    var pickApps by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        canDraw = container.floating.canDraw()
        usage = checker.hasPermission()
        if (s.floatingEnabled && !canDraw) scope.launch { container.settings.setFloatingEnabled(false) }
        onPauseOrDispose { }
    }
    var size by remember(s.floatingSizeDp) { mutableFloatStateOf(s.floatingSizeDp.toFloat()) }
    var alpha by remember(s.floatingAlpha) { mutableFloatStateOf(s.floatingAlpha) }

    fun openOverlaySettings() {
        container.lockManager.allowExternalScreen()
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    SubScaffold("플로팅 버튼", onBack) {
        item {
            SwitchRow(
                "플로팅 버튼 사용",
                if (canDraw) "새 메시지가 오면 다른 앱 위에 버튼을 표시합니다" else "'다른 앱 위에 표시' 권한이 필요합니다",
                s.floatingEnabled,
            ) { v ->
                if (v && !canDraw) openOverlaySettings()
                else scope.launch {
                    container.settings.setFloatingEnabled(v)
                    if (!v) container.floating.hideAll()
                }
            }
        }
        if (!canDraw) {
            item { SettingRow("다른 앱 위에 표시 권한 허용", "시스템 설정으로 이동", onClick = ::openOverlaySettings) }
        }
        item { SectionHeader("모양") }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("크기: ${size.toInt()}dp", style = MaterialTheme.typography.bodyMedium)
                Slider(size, { size = it }, valueRange = 40f..80f, steps = 7,
                    onValueChangeFinished = { scope.launch { container.settings.setFloatingSize(size.toInt()) } })
                Text("불투명도: ${(alpha * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                Slider(alpha, { alpha = it }, valueRange = 0.3f..1f,
                    onValueChangeFinished = { scope.launch { container.settings.setFloatingAlpha(alpha) } })
            }
        }
        item {
            SwitchRow("화면 가장자리에 붙이기", "드래그를 놓으면 가까운 가장자리로 이동합니다", s.floatingSnapToEdge) { v ->
                scope.launch { container.settings.setFloatingSnap(v) }
            }
        }
        item {
            SettingRow("미리보기", "버튼을 지금 표시해 위치·크기를 확인합니다 (길게 누르면 닫힘)", enabled = canDraw) {
                container.floating.showPreview()
            }
        }
        item { SectionHeader("표시 제외") }
        item {
            SettingRow(
                "특정 앱 사용 중 표시 안 함",
                if (s.floatingExcludedPackages.isEmpty()) "설정 안 함" else "${s.floatingExcludedPackages.size}개 앱",
                trailing = { if (s.floatingExcludedPackages.isNotEmpty()) StatusPill(if (usage) "작동" else "권한 필요", usage) },
            ) { pickApps = true }
        }
        if (s.floatingExcludedPackages.isNotEmpty() && !usage) {
            item {
                SettingRow("사용 정보 접근 허용", "현재 화면의 앱을 확인하려면 필요합니다. 이 기능에만 사용됩니다.") {
                    container.lockManager.allowExternalScreen()
                    ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        item {
            Text(
                "앱 잠금이 걸린 상태에서는 플로팅 창에 메시지 내용을 표시하지 않습니다. 원본 메신저의 읽음 상태는 바뀌지 않습니다.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    if (pickApps) {
        val apps by produceState<List<InstalledApp>>(emptyList()) { value = withContext(Dispatchers.IO) { container.appInfo.launchableApps() } }
        var chosen by remember { mutableStateOf(s.floatingExcludedPackages) }
        AlertDialog(
            onDismissRequest = { pickApps = false },
            title = { Text("표시하지 않을 앱") },
            text = {
                androidx.compose.foundation.lazy.LazyColumn {
                    items(apps, key = { it.packageName }) { a ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(a.packageName in chosen, { v -> chosen = if (v) chosen + a.packageName else chosen - a.packageName })
                            Text(a.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { container.settings.setFloatingExcluded(chosen) }
                    pickApps = false
                }) { Text("저장") }
            },
            dismissButton = { TextButton(onClick = { pickApps = false }) { Text("취소") } },
        )
    }
}

@Composable
fun SecurityScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as? FragmentActivity
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val s by container.settingsState.collectAsState()
    var setupPin by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    val bioAvailable = activity != null && biometricAvailable(activity)
    val bioStatus = remember { BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) }

    SubScaffold("보안 및 잠금", onBack) {
        item { SectionHeader("앱 잠금") }
        item {
            SwitchRow("PIN 잠금", "앱을 열 때 PIN 또는 지문을 요구합니다", s.lockEnabled) { v ->
                if (v) setupPin = true else confirmDisable = true
            }
        }
        if (s.lockEnabled) {
            item { SettingRow("PIN 변경") { setupPin = true } }
            item {
                SwitchRow(
                    "지문(생체) 인증",
                    when {
                        bioAvailable -> "시스템 생체인증(강력 등급)으로 잠금 해제"
                        bioStatus == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "기기에 등록된 지문이 없습니다"
                        else -> "이 기기에서 사용할 수 없습니다"
                    },
                    s.biometricEnabled, enabled = bioAvailable,
                ) { v ->
                    if (v && activity != null) {
                        showBiometricPrompt(activity, "지문 인증 확인", onSuccess = { scope.launch { container.settings.setBiometricEnabled(true) } })
                    } else scope.launch { container.settings.setBiometricEnabled(false) }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("자동 잠금", style = MaterialTheme.typography.bodyLarge)
                    Text("다른 앱으로 전환한 뒤 이 시간이 지나면 잠급니다", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "즉시", 30 to "30초", 60 to "1분", 300 to "5분", 900 to "15분").forEach { (sec, label) ->
                            FilterChip(s.lockTimeoutSec == sec, { scope.launch { container.settings.setLockTimeoutSec(sec) } }, label = { Text(label) })
                        }
                    }
                }
            }
        }
        item { SectionHeader("화면 보호") }
        item {
            SwitchRow("최근 앱 목록에서 내용 숨기기", "작업 전환 화면에 대화 내용 미리보기를 표시하지 않습니다", s.hideInRecents) { v ->
                scope.launch { container.settings.setHideInRecents(v) }
            }
        }
        item {
            SwitchRow("스크린샷·화면 녹화 방지", "이 앱 화면을 캡처하거나 녹화할 수 없게 합니다", s.blockScreenshots) { v ->
                scope.launch { container.settings.setBlockScreenshots(v) }
            }
        }
        item {
            SwitchRow("잠금화면 알림에서 내용 숨기기", "키워드 알림의 메시지 내용을 기기 잠금화면에 표시하지 않습니다", s.hideAlertContentOnLockscreen) { v ->
                scope.launch { container.settings.setHideAlertContent(v) }
            }
        }
        item { SectionHeader("데이터 보호") }
        item {
            val protection by produceState("확인 중…") { value = withContext(Dispatchers.IO) { container.keyManager.describeKeyProtection() } }
            SettingRow(
                "저장 데이터 암호화",
                "메시지 DB: SQLCipher AES-256 · 이미지: AES-256-GCM\n암호화 키 보관: Android Keystore ($protection)",
            )
        }
        item {
            Text(
                "앱 잠금은 화면 접근을 막는 기능입니다. 저장 데이터는 잠금 여부와 관계없이 항상 암호화되어 있으며, 클라우드 백업·기기 간 이전 대상에서 제외됩니다.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    if (setupPin) {
        PinSetupDialog(
            onDone = { pin ->
                setupPin = false
                scope.launch {
                    val verifier = withContext(Dispatchers.Default) { container.pinVault.create(pin) }
                    pin.fill(' ')
                    container.settings.enableLock(verifier)
                }
            },
            onDismiss = { setupPin = false },
        )
    }
    if (confirmDisable) {
        ConfirmDialog("PIN 잠금 해제", "앱 잠금을 끕니다. 저장 데이터 암호화는 계속 유지됩니다.", "끄기",
            onConfirm = {
                scope.launch {
                    container.settings.disableLock()
                    container.pinVault.reset()
                    container.lockManager.onLockDisabled()
                }
            },
            onDismiss = { confirmDisable = false })
    }
}

@Composable
fun DisplaySettingsScreen(onBack: () -> Unit) {
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val s by container.settingsState.collectAsState()
    var scale by remember(s.fontScale) { mutableFloatStateOf(s.fontScale) }

    SubScaffold("테마 및 글자 크기", onBack) {
        item { SectionHeader("테마") }
        listOf(ThemeMode.LIGHT to "화이트", ThemeMode.DARK to "다크", ThemeMode.SYSTEM to "시스템 설정 따르기").forEach { (mode, label) ->
            item {
                SettingRow(label, trailing = {
                    RadioButton(s.theme == mode, { scope.launch { container.settings.setTheme(mode) } })
                }) { scope.launch { container.settings.setTheme(mode) } }
            }
        }
        item { SectionHeader("글자 크기") }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("앱 글자 배율: ${(scale * 100).toInt()}% (시스템 글자 크기에 곱해집니다)", style = MaterialTheme.typography.bodyMedium)
                Slider(scale, { scale = it }, valueRange = 0.8f..1.4f, steps = 11,
                    onValueChangeFinished = { scope.launch { container.settings.setFontScale(scale) } })
                Text("미리보기: 오늘 저녁 7시에 만나요!", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
                Row {
                    OutlinedButton(onClick = { scale = 1f; scope.launch { container.settings.setFontScale(1f) } }) { Text("기본값") }
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
    }
}
