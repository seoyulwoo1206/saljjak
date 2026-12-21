package app.saljjak.ui.settings

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.saljjak.alert.AlertNotifier.Companion.toAlertRule
import app.saljjak.alert.AlertRule
import app.saljjak.data.db.KeywordRuleEntity
import app.saljjak.ui.common.ConfirmDialog
import app.saljjak.ui.common.EmptyState
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.SwitchRow
import app.saljjak.ui.common.appLabel
import app.saljjak.ui.common.rememberContainer
import kotlinx.coroutines.launch

@Composable
private fun NotificationPermissionCard() {
    val ctx = LocalContext.current
    val container = rememberContainer()
    var allowed by remember { mutableStateOf(container.alerts.canPost()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = container.alerts.canPost()
        if (!allowed) {
            container.lockManager.allowExternalScreen()
            ctx.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        allowed = container.alerts.canPost()
        onPauseOrDispose { }
    }
    if (!allowed) {
        Card(
            Modifier.fillMaxWidth().padding(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        ) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("키워드 알림을 받으려면 알림 권한이 필요합니다.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = {
                    container.lockManager.allowExternalScreen()
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("허용") }
            }
        }
    }
}

@Composable
fun KeywordsScreen(onBack: () -> Unit, onEdit: (Long) -> Unit) {
    val core = LocalCore.current
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val settings by container.settingsState.collectAsState()
    val rules by remember { core.db.keywordRules().observeAll() }.collectAsState(initial = null)

    SubScaffold("키워드 알림", onBack) {
        item { NotificationPermissionCard() }
        item {
            SwitchRow("키워드 알림 사용", "규칙에 맞는 메시지가 오면 별도 알림을 보냅니다", settings.keywordAlertsEnabled) { v ->
                scope.launch { container.settings.setKeywordAlertsEnabled(v) }
            }
        }
        item {
            SwitchRow("잠금화면에서 내용 숨기기", "기기가 잠겨 있을 때 알림에 메시지 내용을 표시하지 않습니다", settings.hideAlertContentOnLockscreen) { v ->
                scope.launch { container.settings.setHideAlertContent(v) }
            }
        }
        item {
            Button(onClick = { onEdit(0) }, modifier = Modifier.padding(16.dp)) {
                Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(6.dp)); Text("규칙 추가")
            }
        }
        val l = rules
        if (l != null && l.isEmpty()) {
            item { EmptyState("등록된 규칙이 없습니다", "예: 키워드 '급함, 긴급' 또는 발신자 '엄마'만 지정해 사람별 알림으로 쓸 수 있습니다.") }
        }
        items(l.orEmpty(), key = { it.id }) { r ->
            val rule = r.toAlertRule()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    TextButton(onClick = { onEdit(r.id) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Text(r.name.ifBlank { "이름 없는 규칙" }, style = MaterialTheme.typography.titleSmall)
                    }
                    Text(describe(rule), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Switch(checked = r.enabled, onCheckedChange = { v -> scope.launch { core.db.keywordRules().setEnabled(r.id, v) } })
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

private fun describe(r: AlertRule): String = buildList {
    if (r.keywords.isNotEmpty()) add((if (r.matchAll) "모두 포함: " else "하나라도: ") + r.keywords.joinToString(", "))
    if (r.senders.isNotEmpty()) add("발신자: " + r.senders.joinToString(", "))
    if (r.roomId != null) add("특정 대화방")
    add(
        when {
            r.sound && r.vibrate -> "소리+진동"
            r.sound -> "소리"
            r.vibrate -> "진동"
            else -> "무음"
        }
    )
}.joinToString(" · ")

@Composable
fun KeywordEditScreen(ruleId: Long, onBack: () -> Unit) {
    val core = LocalCore.current
    val scope = rememberCoroutineScope()
    val rooms by remember { core.db.rooms().observeAllRooms() }.collectAsState(initial = emptyList())
    val tracked by remember { core.db.trackedApps().observeAll() }.collectAsState(initial = emptyList())
    var loaded by rememberSaveable { mutableStateOf(ruleId == 0L) }
    var name by rememberSaveable { mutableStateOf("") }
    var keywords by rememberSaveable { mutableStateOf("") }
    var matchAll by rememberSaveable { mutableStateOf(false) }
    var senders by rememberSaveable { mutableStateOf("") }
    var roomId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pkg by rememberSaveable { mutableStateOf<String?>(null) }
    var sound by rememberSaveable { mutableStateOf(true) }
    var vibrate by rememberSaveable { mutableStateOf(true) }
    var enabled by rememberSaveable { mutableStateOf(true) }
    var createdAt by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var appMenu by remember { mutableStateOf(false) }
    var roomMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(ruleId) {
        if (!loaded) {
            core.db.keywordRules().get(ruleId)?.let { r ->
                name = r.name; keywords = r.keywords; matchAll = r.matchAll; senders = r.senderFilter.orEmpty()
                roomId = r.roomId; pkg = r.packageName; sound = r.sound; vibrate = r.vibrate; enabled = r.enabled; createdAt = r.createdAt
            }
            loaded = true
        }
    }
    val draft = AlertRule(ruleId, name, AlertRule.splitKeywords(keywords), matchAll, AlertRule.splitSenders(senders), roomId, pkg, sound, vibrate, enabled)

    SubScaffold(if (ruleId == 0L) "규칙 추가" else "규칙 편집", onBack) {
        item {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("규칙 이름") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    keywords, { keywords = it }, label = { Text("키워드 (쉼표 또는 줄바꿈으로 구분)") },
                    minLines = 2, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text("키워드 조건", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(!matchAll, { matchAll = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("하나라도 포함") }
                    SegmentedButton(matchAll, { matchAll = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("모두 포함") }
                }
                OutlinedTextField(
                    senders, { senders = it }, label = { Text("발신자 (쉼표로 구분, 이름 일부 일치)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        OutlinedButton(onClick = { appMenu = true }) { Text(pkg?.let { appLabel(it) } ?: "모든 앱") }
                        DropdownMenu(appMenu, { appMenu = false }) {
                            DropdownMenuItem(text = { Text("모든 앱") }, onClick = { pkg = null; appMenu = false })
                            tracked.forEach { a -> DropdownMenuItem(text = { Text(a.label) }, onClick = { pkg = a.packageName; roomId = null; appMenu = false }) }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box {
                        OutlinedButton(onClick = { roomMenu = true }) {
                            Text(roomId?.let { id -> rooms.find { it.id == id }?.displayName } ?: "모든 대화방", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(roomMenu, { roomMenu = false }) {
                            DropdownMenuItem(text = { Text("모든 대화방") }, onClick = { roomId = null; roomMenu = false })
                            rooms.filter { pkg == null || it.packageName == pkg }.forEach { r ->
                                DropdownMenuItem(text = { Text(r.displayName) }, onClick = { roomId = r.id; roomMenu = false })
                            }
                        }
                    }
                }
            }
        }
        item { SwitchRow("소리", null, sound) { sound = it } }
        item { SwitchRow("진동", null, vibrate) { vibrate = it } }
        item { SwitchRow("규칙 사용", null, enabled) { enabled = it } }
        item {
            Text(
                "소리·진동의 세부 설정(벨소리 종류 등)은 안드로이드 알림 채널 설정에서 바꿀 수 있습니다. 같은 대화방에서 연속으로 오면 20초 동안은 알림을 다시 울리지 않고 내용만 갱신합니다.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp)) {
                if (ruleId != 0L) {
                    OutlinedButton(onClick = { confirmDelete = true }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                    Spacer(Modifier.weight(1f))
                }
                Button(
                    enabled = loaded && draft.hasCondition,
                    onClick = {
                        scope.launch {
                            core.db.keywordRules().upsert(
                                KeywordRuleEntity(
                                    id = ruleId, name = name.trim(), keywords = draft.keywords.joinToString("\n"), matchAll = matchAll,
                                    senderFilter = draft.senders.joinToString(", ").ifBlank { null }, roomId = roomId, packageName = pkg,
                                    sound = sound, vibrate = vibrate, enabled = enabled, createdAt = createdAt,
                                )
                            )
                            onBack()
                        }
                    },
                ) { Text("저장") }
            }
            if (!draft.hasCondition) {
                Text(
                    "키워드, 발신자, 앱, 대화방 중 하나 이상을 지정하세요.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog("규칙 삭제", "이 키워드 알림 규칙을 삭제합니다.", "삭제", true,
            onConfirm = { scope.launch { core.db.keywordRules().delete(ruleId); onBack() } },
            onDismiss = { confirmDelete = false })
    }
}
