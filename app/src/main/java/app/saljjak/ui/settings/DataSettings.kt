package app.saljjak.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.saljjak.backup.BackupCrypto
import app.saljjak.backup.BackupManager
import app.saljjak.backup.ExportFormat
import app.saljjak.data.db.RoomEntity
import app.saljjak.security.KeyManager
import app.saljjak.ui.common.AppIcon
import app.saljjak.ui.common.ConfirmDialog
import app.saljjak.ui.common.ImageCache
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.SectionHeader
import app.saljjak.ui.common.SettingRow
import app.saljjak.ui.common.TimeFormat
import app.saljjak.ui.common.rememberContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val RETENTION_OPTIONS = listOf(0 to "끔", 7 to "7일", 30 to "30일", 90 to "90일", 180 to "180일", 365 to "1년")

@Composable
fun StorageScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val core = LocalCore.current
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val s by container.settingsState.collectAsState()
    val usage by remember { core.db.rooms().observeUsage() }.collectAsState(initial = emptyList())
    val msgCount by remember { core.db.messages().observeCount() }.collectAsState(initial = 0)
    val imgCount by remember { core.db.media().observeCount() }.collectAsState(initial = 0)
    var refresh by remember { mutableStateOf(0) }
    val disk by produceState(0L to 0L, refresh, msgCount, imgCount) {
        value = withContext(Dispatchers.IO) {
            val dbBytes = listOf("", "-wal", "-shm").sumOf { ctx.getDatabasePath(KeyManager.DB_FILE_NAME + it).length() }
            dbBytes to core.media.diskBytes()
        }
    }
    var result by remember { mutableStateOf<String?>(null) }
    var confirmWipe by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    SubScaffold("저장 공간", onBack) {
        item { SectionHeader("사용량") }
        item { SettingRow("전체", TimeFormat.bytes(disk.first + disk.second)) }
        item { SettingRow("메시지 (암호화 DB)", "${TimeFormat.bytes(disk.first)} · ${msgCount}개") }
        item { SettingRow("이미지 (암호화 파일)", "${TimeFormat.bytes(disk.second)} · ${imgCount}장") }

        item { SectionHeader("자동 삭제") }
        item {
            RetentionChooser("메시지 보관 기간", "북마크한 메시지는 삭제하지 않습니다", s.messageRetentionDays) { d ->
                scope.launch { container.settings.setMessageRetentionDays(d) }
            }
        }
        item {
            RetentionChooser("이미지 보관 기간", "기간이 지난 이미지 파일만 삭제하고 메시지는 남깁니다", s.imageRetentionDays) { d ->
                scope.launch { container.settings.setImageRetentionDays(d) }
            }
        }
        item {
            Text(
                "자동 삭제는 별도의 예약 작업 없이, 새 메시지를 저장하거나 앱을 열 때 하루 한 번 실행됩니다." +
                    if (s.lastCleanupAt > 0) " (마지막 정리: ${TimeFormat.dateTime(s.lastCleanupAt)})" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        item {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy && (s.messageRetentionDays > 0 || s.imageRetentionDays > 0), onClick = {
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { core.retention.run() }
                        result = "메시지 ${r.messagesDeleted}개, 이미지 ${r.imagesDeleted}장을 정리했습니다."
                        busy = false; refresh++
                    }
                }) { Text("지금 정리") }
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            core.media.removeOrphans()
                            runCatching { core.db.openHelper.writableDatabase.execSQL("VACUUM") }
                        }
                        result = "데이터베이스를 최적화했습니다."
                        busy = false; refresh++
                    }
                }) { Text("공간 회수(최적화)") }
            }
        }
        result?.let { item { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp)) } }

        item { SectionHeader("대화방별 사용량") }
        items(usage.take(100), key = { it.roomId }) { u ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(u.packageName, 28.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(u.alias ?: u.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("메시지 ${u.messageCount}개 · 이미지 ${u.mediaCount}장", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(TimeFormat.bytes(u.textBytes + u.mediaBytes), style = MaterialTheme.typography.labelMedium)
            }
        }
        item {
            Text("메시지 용량은 암호화·색인 전 추정치입니다.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        item { SectionHeader("초기화") }
        item {
            SettingRow("전체 기록 초기화", "모든 메시지와 이미지를 삭제합니다 (기록할 앱·키워드 설정은 유지)") { confirmWipe = true }
        }
    }
    if (confirmWipe) {
        ConfirmDialog(
            "전체 기록 초기화", "저장된 모든 메시지와 이미지를 삭제합니다. 되돌릴 수 없습니다.", "모두 삭제", true,
            onConfirm = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        core.messages.deleteAllMessages()
                        runCatching { core.db.openHelper.writableDatabase.execSQL("VACUUM") }
                    }
                    ImageCache.clear()
                    result = "모든 기록을 삭제했습니다."
                    refresh++
                }
            },
            onDismiss = { confirmWipe = false },
        )
    }
}

@Composable
private fun RetentionChooser(title: String, subtitle: String, value: Int, onChange: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.lazy.LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(RETENTION_OPTIONS) { (d, label) ->
                FilterChip(value == d, { onChange(d) }, label = { Text(label) })
            }
        }
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    confirmTwice: Boolean,
    onDone: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    val valid = p1.length >= 8 && (!confirmTwice || p1 == p2)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    p1, { p1 = it }, label = { Text("백업 비밀번호 (8자 이상)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirmTwice) {
                    OutlinedTextField(
                        p2, { p2 = it }, label = { Text("비밀번호 확인") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        isError = p2.isNotEmpty() && p1 != p2,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    Text(
                        "이 비밀번호를 잊으면 백업을 복원할 수 없습니다. 비밀번호는 저장되지 않습니다.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onDone(p1.toCharArray()); onDismiss() }) { Text("확인") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

private const val ERR = "\u26A0 "

private fun errorText(e: Throwable): String = ERR + when (e) {
    is BackupCrypto.WrongPasswordOrCorruptException -> "비밀번호가 틀렸거나 파일이 손상되었습니다."
    is BackupCrypto.NotABackupException -> "이 앱의 백업 파일이 아닙니다."
    is BackupCrypto.CorruptException -> "백업 파일이 손상되었거나 일부가 잘렸습니다. 기존 기록은 변경되지 않았습니다."
    is java.util.zip.ZipException -> "백업 파일 내부 구조가 손상되었습니다. 기존 기록은 변경되지 않았습니다."
    is SecurityException -> "파일에 접근할 권한이 없습니다."
    else -> "작업에 실패했습니다 (${e.javaClass.simpleName})."
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val core = LocalCore.current
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val rooms by remember { core.db.rooms().observeAllRooms() }.collectAsState(initial = emptyList())
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var backupPassword by remember { mutableStateOf<CharArray?>(null) }
    var askBackupPassword by remember { mutableStateOf(false) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var restorePassword by remember { mutableStateOf<CharArray?>(null) }
    var restoreSummary by remember { mutableStateOf<BackupManager.Summary?>(null) }
    var exportFormat by remember { mutableStateOf(ExportFormat.TXT) }
    var exportRoom by remember { mutableStateOf<RoomEntity?>(null) }
    var exportFrom by remember { mutableStateOf<LocalDate?>(null) }
    var exportTo by remember { mutableStateOf<LocalDate?>(null) }
    var roomMenu by remember { mutableStateOf(false) }
    var dateDialog by remember { mutableStateOf(false) }
    val today = remember { LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) }

    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = backupPassword
        backupPassword = null
        if (uri == null || pw == null) return@rememberLauncherForActivityResult
        busy = "암호화 백업 만드는 중…"
        scope.launch {
            result = try {
                val s = withContext(Dispatchers.IO) { core.backup.create(uri, pw) }
                "백업 완료: 대화방 ${s.rooms}개, 메시지 ${s.messages}개, 이미지 ${s.images}장"
            } catch (e: Exception) {
                errorText(e)
            } finally {
                pw.fill(' ')
                busy = null
            }
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreUri = uri
    }
    val exportLaunchers = ExportFormat.entries.associateWith { fmt ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(fmt.mime)) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            busy = "내보내는 중…"
            val zone = ZoneId.systemDefault()
            val from = exportFrom?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
            val to = exportTo?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()?.minus(1) ?: Long.MAX_VALUE
            scope.launch {
                result = try {
                    val n = withContext(Dispatchers.IO) { core.export.export(uri, fmt, exportRoom?.id, from, to) }
                    "메시지 ${n}개를 ${fmt.label} 파일로 내보냈습니다."
                } catch (e: Exception) {
                    errorText(e)
                } finally {
                    busy = null
                }
            }
        }
    }

    SubScaffold("백업 및 내보내기", onBack) {
        busy?.let { b ->
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(b)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
        }
        result?.let {
            item {
                Text(
                    it, modifier = Modifier.padding(16.dp),
                    color = if (it.startsWith(ERR)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        }

        item { SectionHeader("암호화 백업") }
        item {
            Text(
                "메시지·이미지·설정을 비밀번호로 암호화(AES-256-GCM)한 파일 하나로 저장합니다. 저장 위치는 직접 선택하며, 이 앱은 파일을 어디에도 전송하지 않습니다.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        item {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = busy == null, onClick = { askBackupPassword = true }) { Text("백업 만들기") }
                OutlinedButton(enabled = busy == null, onClick = {
                    container.lockManager.allowExternalScreen()
                    openBackup.launch(arrayOf("*/*"))
                }) { Text("백업에서 복원") }
            }
        }

        item { SectionHeader("내보내기 (암호화되지 않음)") }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("형식", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExportFormat.entries.forEach { f -> FilterChip(exportFormat == f, { exportFormat = f }, label = { Text(f.label) }) }
                }
                Text("범위", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        FilterChip(exportRoom != null, { roomMenu = true }, label = {
                            Text(exportRoom?.displayName ?: "모든 대화방", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        })
                        DropdownMenu(roomMenu, { roomMenu = false }) {
                            DropdownMenuItem(text = { Text("모든 대화방") }, onClick = { exportRoom = null; roomMenu = false })
                            rooms.forEach { r -> DropdownMenuItem(text = { Text(r.displayName) }, onClick = { exportRoom = r; roomMenu = false }) }
                        }
                    }
                    FilterChip(exportFrom != null, {
                        if (exportFrom != null) { exportFrom = null; exportTo = null } else dateDialog = true
                    }, label = { Text(exportFrom?.let { "$it ~ ${exportTo ?: it}" } ?: "전체 기간") })
                }
                Text(
                    "내보낸 파일은 암호화되지 않은 일반 텍스트입니다. 다른 앱이나 클라우드에 올리면 내용이 노출될 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Button(enabled = busy == null, modifier = Modifier.padding(vertical = 12.dp), onClick = {
                    container.lockManager.allowExternalScreen()
                    val name = (exportRoom?.displayName?.replace(Regex("[\\\\/:*?\"<>|]"), "_") ?: "전체") + "_$today.${exportFormat.ext}"
                    exportLaunchers.getValue(exportFormat).launch(name)
                }) { Text("내보내기") }
            }
        }
        item { HorizontalDivider() }
    }

    if (askBackupPassword) {
        PasswordDialog("백업 비밀번호 설정", confirmTwice = true, onDone = { pw ->
            backupPassword = pw
            container.lockManager.allowExternalScreen()
            createBackup.launch("saljjak-backup-$today.sjb")
        }, onDismiss = { askBackupPassword = false })
    }
    restoreUri?.let { uri ->
        if (restoreSummary == null && restorePassword == null) {
            PasswordDialog("백업 비밀번호 입력", confirmTwice = false, onDone = { pw ->
                restorePassword = pw
                busy = "백업 파일 확인 중…"
                scope.launch {
                    try {
                        restoreSummary = withContext(Dispatchers.IO) { core.backup.verify(uri, pw) }
                    } catch (e: Exception) {
                        result = errorText(e)
                        restoreUri = null; restorePassword?.fill(' '); restorePassword = null
                    } finally {
                        busy = null
                    }
                }
            }, onDismiss = { if (restorePassword == null) restoreUri = null })
        }
    }
    restoreSummary?.let { sm ->
        ConfirmDialog(
            "복원",
            "${if (sm.createdAt > 0) TimeFormat.dateTime(sm.createdAt) + "에 만든 " else ""}백업을 확인했습니다.\n" +
                "대화방 ${sm.rooms}개, 메시지 ${sm.messages}개, 이미지 ${sm.images}장\n\n현재 기록에 합칩니다(이미 있는 메시지는 건너뜀).",
            "복원",
            onConfirm = {
                val uri = restoreUri ?: return@ConfirmDialog
                val pw = restorePassword ?: return@ConfirmDialog
                busy = "복원하는 중…"
                scope.launch {
                    result = try {
                        val r = withContext(Dispatchers.IO) { core.backup.restore(uri, pw) }
                        "복원 완료: 대화방 ${r.roomsAdded}개, 메시지 ${r.messagesAdded}개 추가 (중복 ${r.messagesSkipped}개 건너뜀), 이미지 ${r.imagesAdded}장"
                    } catch (e: Exception) {
                        errorText(e)
                    } finally {
                        pw.fill(' ')
                        busy = null
                    }
                }
            },
            onDismiss = {
                restoreSummary = null; restoreUri = null
                restorePassword = null
            },
        )
    }
    if (dateDialog) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { dateDialog = false },
            confirmButton = {
                TextButton(enabled = state.selectedStartDateMillis != null, onClick = {
                    exportFrom = state.selectedStartDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    exportTo = state.selectedEndDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } ?: exportFrom
                    dateDialog = false
                }) { Text("적용") }
            },
            dismissButton = { TextButton(onClick = { dateDialog = false }) { Text("취소") } },
        ) {
            DateRangePicker(state = state, modifier = Modifier.weight(1f), title = { Text("기간 선택", Modifier.padding(16.dp)) })
        }
    }
}
