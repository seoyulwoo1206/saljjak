package app.saljjak.ui.common

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.saljjak.AppContainer
import app.saljjak.Core
import app.saljjak.container
import app.saljjak.data.db.MediaStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val LocalCore = staticCompositionLocalOf<Core> { error("Core not provided") }

@Composable
fun rememberContainer(): AppContainer {
    val ctx = LocalContext.current
    return remember { ctx.container }
}

@Composable
fun AppIcon(packageName: String, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val container = rememberContainer()
    val px = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState<ImageBitmap?>(null, packageName, px) {
        value = withContext(Dispatchers.IO) { container.appInfo.icon(packageName, px) }
    }
    val bmp = icon
    if (bmp != null) {
        Image(bmp, contentDescription = null, modifier = modifier.size(size).clip(CircleShape))
    } else {
        Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

@Composable
fun appLabel(packageName: String): String {
    val container = rememberContainer()
    return remember(packageName) { container.appInfo.label(packageName) ?: packageName }
}

/** 검색어 강조 */
fun highlight(text: String, query: String, color: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color): AnnotatedString {
    if (query.isBlank()) return AnnotatedString(text)
    val q = query.trim()
    return buildAnnotatedString {
        var start = 0
        val lower = text.lowercase()
        val ql = q.lowercase()
        while (true) {
            val idx = lower.indexOf(ql, start)
            if (idx < 0) {
                append(text.substring(start))
                break
            }
            append(text.substring(start, idx))
            pushStyle(SpanStyle(color = color, background = bg, fontWeight = FontWeight.Bold))
            append(text.substring(idx, idx + q.length))
            pop()
            start = idx + q.length
        }
    }
}

@Composable
fun HighlightedText(
    text: String,
    query: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    maxLines: Int = Int.MAX_VALUE,
) {
    val cs = MaterialTheme.colorScheme
    Text(
        highlight(text, query, cs.onTertiaryContainer, cs.tertiaryContainer),
        modifier = modifier, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

/** 복호화한 이미지 메모리 캐시(앱 프로세스 안에서만, 디스크에 평문을 남기지 않는다). */
object ImageCache {
    private val cache = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    sealed interface Result {
        data class Ok(val bitmap: ImageBitmap) : Result
        data class Missing(val status: Int) : Result
        data object Corrupt : Result
    }

    suspend fun load(core: Core, mediaId: Long, maxPx: Int): Result = withContext(Dispatchers.IO) {
        val key = "$mediaId@$maxPx"
        cache.get(key)?.let { return@withContext Result.Ok(it) }
        val md = core.db.media().get(mediaId) ?: return@withContext Result.Missing(MediaStatus.DELETED)
        val name = md.fileName
        if (md.status != MediaStatus.SAVED || name == null) return@withContext Result.Missing(md.status)
        val bytes = core.media.load(name) ?: return@withContext Result.Corrupt
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx || bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@withContext Result.Corrupt
        val img = bmp.asImageBitmap()
        cache.put(key, img)
        Result.Ok(img)
    }

    fun clear() = cache.evictAll()
}

fun mediaStatusText(status: Int): String = when (status) {
    MediaStatus.UNAVAILABLE -> "원본 이미지에 접근할 수 없음\n(메신저가 알림에 이미지를 제공하지 않음)"
    MediaStatus.DISABLED -> "이미지 저장이 꺼져 있을 때 받은 사진"
    MediaStatus.EXPIRED -> "보관 기간이 지나 삭제된 이미지"
    MediaStatus.DELETED -> "삭제한 이미지"
    else -> "이미지를 표시할 수 없음"
}

@Composable
fun EncryptedImage(
    mediaId: Long,
    maxPx: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    showStatusText: Boolean = true,
) {
    val core = LocalCore.current
    val result by produceState<ImageCache.Result?>(null, mediaId, maxPx) {
        value = ImageCache.load(core, mediaId, maxPx)
    }
    when (val r = result) {
        null -> Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        is ImageCache.Result.Ok -> Image(r.bitmap, contentDescription = "이미지", modifier = modifier, contentScale = contentScale)
        is ImageCache.Result.Missing -> MediaPlaceholder(mediaStatusText(r.status), Icons.Outlined.HideImage, modifier, showStatusText)
        ImageCache.Result.Corrupt -> MediaPlaceholder("이미지 파일이 손상되었습니다", Icons.Outlined.BrokenImage, modifier, showStatusText)
    }
}

@Composable
fun MediaPlaceholder(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Outlined.Image,
    modifier: Modifier = Modifier,
    showText: Boolean = true,
) {
    Box(
        modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(8.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (showText) {
                Text(
                    text, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String = "확인",
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    label: String,
    singleLine: Boolean = true,
    allowEmpty: Boolean = true,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value, onValueChange = { value = it }, label = { Text(label) },
                singleLine = singleLine, minLines = if (singleLine) 1 else 3,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = allowEmpty || value.isNotBlank(), onClick = { onConfirm(value.trim()); onDismiss() }) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
fun SettingRow(
    title: String,
    subtitle: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onChange: (Boolean) -> Unit,
) {
    SettingRow(title, subtitle, icon, enabled, trailing = {
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }, onClick = { onChange(!checked) })
}

@Composable
fun StatusPill(text: String, ok: Boolean) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (ok) cs.primaryContainer else cs.errorContainer)
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (ok) cs.onPrimaryContainer else cs.onErrorContainer)
    }
}

@Composable
fun EmptyState(title: String, body: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (body != null) {
            Spacer(Modifier.size(6.dp))
            Text(
                body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}
