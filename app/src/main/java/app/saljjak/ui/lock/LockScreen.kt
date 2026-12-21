package app.saljjak.ui.lock

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.saljjak.container
import app.saljjak.security.PinVault
import app.saljjak.ui.common.ConfirmDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun biometricAvailable(activity: FragmentActivity): Boolean =
    BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

fun showBiometricPrompt(activity: FragmentActivity, title: String, onSuccess: () -> Unit, onError: (String) -> Unit = {}) {
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON && errorCode != BiometricPrompt.ERROR_USER_CANCELED) {
                    onError(errString.toString())
                }
            }
        },
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setNegativeButtonText("PIN 입력")
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .build()
    )
}

@Composable
fun LockScreen(activity: FragmentActivity) {
    val container = activity.container
    val settings by container.settingsState.collectAsState()
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var pinUnavailable by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val bio = settings.biometricEnabled && biometricAvailable(activity)

    LaunchedEffect(Unit) {
        if (bio) showBiometricPrompt(activity, "잠금 해제", onSuccess = { container.lockManager.unlock() }, onError = { message = it })
    }
    // 입력 제한 남은 시간 표시
    LaunchedEffect(settings.pinLockedUntil) {
        while (System.currentTimeMillis() < settings.pinLockedUntil) {
            now = System.currentTimeMillis()
            delay(1000)
        }
        now = System.currentTimeMillis()
    }
    val lockedOut = now < settings.pinLockedUntil

    fun submit() {
        if (pin.length < 4 || checking || lockedOut) return
        val stored = settings.pinVerifier ?: return
        checking = true
        val entered = pin.toCharArray()
        scope.launch {
            val ok = try {
                withContext(Dispatchers.Default) { container.pinVault.verify(entered, stored) }
            } catch (e: PinVault.PinUnavailableException) {
                pinUnavailable = true
                null
            } finally {
                entered.fill(' ')
            }
            pin = ""
            checking = false
            when (ok) {
                true -> {
                    container.settings.resetPinFailures()
                    container.lockManager.unlock()
                }
                false -> {
                    val fails = settings.pinFailCount + 1
                    val until = if (fails >= 5) {
                        val wait = (30_000L shl (fails - 5).coerceAtMost(6)).coerceAtMost(30 * 60_000L)
                        System.currentTimeMillis() + wait
                    } else 0L
                    container.settings.recordPinFailure(fails, until)
                    message = if (until > 0) "PIN이 ${fails}회 틀렸습니다. 잠시 후 다시 시도하세요." else "PIN이 올바르지 않습니다 (${fails}회)"
                }
                null -> message = "PIN을 확인할 수 없습니다."
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text("PIN을 입력하세요", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        Text(
            if (pin.isEmpty()) " " else "●".repeat(pin.length),
            fontSize = 24.sp, letterSpacing = 6.sp, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        val info = when {
            lockedOut -> "${(settings.pinLockedUntil - now) / 1000 + 1}초 후 다시 시도할 수 있습니다"
            else -> message
        }
        Text(info ?: " ", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))

        Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { d ->
                        PadKey(d, enabled = !lockedOut) { if (pin.length < 12) { pin += d; message = null } }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    if (bio) {
                        IconButton(onClick = {
                            showBiometricPrompt(activity, "잠금 해제", onSuccess = { container.lockManager.unlock() }, onError = { message = it })
                        }) { Icon(Icons.Outlined.Fingerprint, "지문 인증", modifier = Modifier.size(32.dp)) }
                    }
                }
                PadKey("0", enabled = !lockedOut) { if (pin.length < 12) { pin += "0"; message = null } }
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    IconButton(onClick = { pin = pin.dropLast(1) }) { Icon(Icons.AutoMirrored.Outlined.Backspace, "지우기") }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = ::submit, enabled = pin.length >= 4 && !checking && !lockedOut, modifier = Modifier.widthIn(min = 200.dp)) {
            Text("확인")
        }
        if (pinUnavailable) {
            Spacer(Modifier.height(16.dp))
            Text(
                "기기 보안 저장소의 PIN 검증 키를 사용할 수 없습니다. 지문으로 해제하거나 잠금과 기록을 초기화해야 합니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { confirmReset = true }) { Text("잠금 및 기록 초기화", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (confirmReset) {
        ConfirmDialog(
            title = "잠금 및 기록 초기화",
            text = "저장된 모든 메시지·이미지와 잠금 설정을 삭제합니다. 되돌릴 수 없습니다.",
            confirmLabel = "초기화", destructive = true,
            onConfirm = {
                scope.launch {
                    container.resetAllData()
                    container.pinVault.reset()
                    container.settings.disableLock()
                    container.lockManager.onLockDisabled()
                }
            },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
private fun PadKey(label: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick, enabled = enabled, shape = CircleShape,
        modifier = Modifier.size(72.dp),
    ) {
        Text(label, fontSize = 24.sp)
    }
}

/** PIN 설정(두 번 입력) */
@Composable
fun PinSetupDialog(onDone: (CharArray) -> Unit, onDismiss: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (first == null) "새 PIN (4~12자리 숫자)" else "PIN 다시 입력") },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = value,
                    onValueChange = { v -> if (v.length <= 12 && v.all { it.isDigit() }) value = v },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = value.length >= 4, onClick = {
                val f = first
                if (f == null) {
                    first = value; value = ""; error = null
                } else if (f == value) {
                    onDone(value.toCharArray())
                } else {
                    first = null; value = ""; error = "두 PIN이 다릅니다. 처음부터 다시 입력하세요."
                }
            }) { Text(if (first == null) "다음" else "설정") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
