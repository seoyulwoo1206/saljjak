package app.saljjak.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.saljjak.data.db.ExclusionEntity
import app.saljjak.data.db.ExclusionType
import app.saljjak.data.db.TrackedAppEntity
import app.saljjak.util.InstalledApp
import app.saljjak.util.KnownApps
import app.saljjak.ui.common.AppIcon
import app.saljjak.ui.common.EmptyState
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.SectionHeader
import app.saljjak.ui.common.SwitchRow
import app.saljjak.ui.common.TimeFormat
import app.saljjak.ui.common.appLabel
import app.saljjak.ui.common.rememberContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppsSettingsScreen(onBack: () -> Unit) {
    val core = LocalCore.current
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val tracked by remember { core.db.trackedApps().observeAll() }.collectAsState(initial = emptyList())
    val installed by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.IO) { container.appInfo.launchableApps() }
    }
    val recentPkgs by app.saljjak.capture.ServiceStatus.recentPackages.collectAsState()
    var query by remember { mutableStateOf("") }
    var optionsFor by remember { mutableStateOf<TrackedAppEntity?>(null) }
    val trackedMap = tracked.associateBy { it.packageName }

    fun setEnabled(pkg: String, label: String, v: Boolean) = scope.launch {
        val existing = trackedMap[pkg]
        core.db.trackedApps().upsert(existing?.copy(enabled = v) ?: TrackedAppEntity(pkg, label, v, addedAt = System.currentTimeMillis()))
    }

    SubScaffold("기록할 앱", onBack) {
        item {
            Text(
                "선택한 앱의 알림만 기기에 저장합니다. 선택하지 않은 앱의 알림 내용은 읽거나 저장하지 않습니다.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        val enabled = tracked.filter { it.enabled }.sortedBy { a ->
            KnownApps.list.indexOfFirst { it.packageName == a.packageName }.let { if (it < 0) Int.MAX_VALUE else it }
        }
        if (enabled.isNotEmpty()) {
            item { SectionHeader("기록 중 (${enabled.size})") }
            items(enabled, key = { "t" + it.packageName }) { a ->
                AppToggleRow(a.packageName, a.label, true, KnownApps.list.find { it.packageName == a.packageName }?.note, onOptions = { optionsFor = a }) { v ->
                    setEnabled(a.packageName, a.label, v)
                }
            }
        }
        val recent = recentPkgs.filter { trackedMap[it]?.enabled != true }
        if (recent.isNotEmpty()) {
            item { SectionHeader("최근 알림을 보낸 앱 (이번 실행 중)") }
            items(recent, key = { "r$it" }) { pkg ->
                val label = container.appInfo.label(pkg) ?: pkg
                AppToggleRow(pkg, label, false, if (label == pkg) null else pkg, onOptions = null) { v -> setEnabled(pkg, label, v) }
            }
        }
        item { SectionHeader("설치된 앱") }
        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("앱 이름 검색") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        val list = installed
        if (list == null) {
            item { Text("불러오는 중…", modifier = Modifier.padding(16.dp)) }
        } else {
            val known = KnownApps.packages
            val filtered = list
                .filter { trackedMap[it.packageName]?.enabled != true }
                .filter { query.isBlank() || it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
                .sortedWith(compareBy({ it.packageName !in known }, { it.label }))
            items(filtered, key = { "i" + it.packageName }) { a ->
                AppToggleRow(a.packageName, a.label, false, if (a.packageName in known) "지원 메신저" else null, onOptions = null) { v ->
                    setEnabled(a.packageName, a.label, v)
                }
            }
        }
    }

    optionsFor?.let { a ->
        AlertDialog(
            onDismissRequest = { optionsFor = null },
            title = { Text(a.label) },
            text = {
                Column {
                    SwitchRow(
                        "메시지 알림만 기록",
                        "대화형(MessagingStyle) 또는 메시지 분류 알림만 저장하고 광고·공지·시스템 알림은 건너뜁니다.",
                        a.messagesOnly,
                    ) { v ->
                        scope.launch { core.db.trackedApps().upsert(a.copy(messagesOnly = v)) }
                        optionsFor = a.copy(messagesOnly = v)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { optionsFor = null }) { Text("닫기") } },
        )
    }
}

@Composable
private fun AppToggleRow(pkg: String, label: String, enabled: Boolean, note: String?, onOptions: (() -> Unit)?, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(pkg, 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        if (onOptions != null) IconButton(onClick = onOptions) { Icon(Icons.Outlined.Tune, "옵션") }
        Switch(checked = enabled, onCheckedChange = onChange)
    }
}

@Composable
fun ExclusionsScreen(onBack: () -> Unit) {
    val core = LocalCore.current
    val scope = rememberCoroutineScope()
    val list by remember { core.db.exclusions().observeAll() }.collectAsState(initial = null)
    val tracked by remember { core.db.trackedApps().observeAll() }.collectAsState(initial = emptyList())
    var addDialog by remember { mutableStateOf(false) }

    SubScaffold("기록 제외 대상", onBack) {
        item {
            Text(
                "제외한 발신자·대화방의 메시지는 저장하지 않습니다. 대화방은 대화 목록에서 길게 눌러, 발신자는 메시지를 길게 눌러서도 제외할 수 있습니다.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        item {
            OutlinedButton(onClick = { addDialog = true }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("발신자 직접 추가") }
        }
        val l = list
        if (l != null && l.isEmpty()) item { EmptyState("제외 대상이 없습니다") }
        val senders = l.orEmpty().filter { it.type == ExclusionType.SENDER }
        val rooms = l.orEmpty().filter { it.type == ExclusionType.ROOM }
        if (senders.isNotEmpty()) {
            item { SectionHeader("발신자") }
            items(senders, key = { it.id }) { e -> ExclusionRow(e) { scope.launch { core.db.exclusions().delete(e.id) } } }
        }
        if (rooms.isNotEmpty()) {
            item { SectionHeader("대화방") }
            items(rooms, key = { it.id }) { e -> ExclusionRow(e) { scope.launch { core.db.exclusions().delete(e.id) } } }
        }
    }

    if (addDialog) {
        var pkg by remember { mutableStateOf(tracked.firstOrNull { it.enabled }?.packageName) }
        var name by remember { mutableStateOf("") }
        var menu by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text("발신자 제외") },
            text = {
                Column {
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton(onClick = { menu = true }) { Text(pkg?.let { appLabel(it) } ?: "앱 선택") }
                        DropdownMenu(menu, { menu = false }) {
                            tracked.forEach { a -> DropdownMenuItem(text = { Text(a.label) }, onClick = { pkg = a.packageName; menu = false }) }
                        }
                    }
                    OutlinedTextField(
                        value = name, onValueChange = { name = it }, singleLine = true,
                        label = { Text("발신자 이름(정확히 일치)") }, modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = pkg != null && name.isNotBlank(), onClick = {
                    val p = pkg ?: return@TextButton
                    scope.launch {
                        core.db.exclusions().insert(
                            ExclusionEntity(type = ExclusionType.SENDER, packageName = p, value = name.trim(), label = name.trim(), createdAt = System.currentTimeMillis())
                        )
                    }
                    addDialog = false
                }) { Text("추가") }
            },
            dismissButton = { TextButton(onClick = { addDialog = false }) { Text("취소") } },
        )
    }
}

@Composable
private fun ExclusionRow(e: ExclusionEntity, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(e.packageName, 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.label, style = MaterialTheme.typography.bodyLarge)
            Text("${appLabel(e.packageName)} · ${TimeFormat.date(e.createdAt)} 추가", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onRemove) { Icon(Icons.Outlined.Close, "제외 해제") }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
