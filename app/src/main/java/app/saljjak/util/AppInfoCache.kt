package app.saljjak.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

data class KnownApp(val packageName: String, val label: String, val note: String? = null)

/** 기본 지원 앱 목록. 이 밖의 앱도 설정에서 자유롭게 추가할 수 있다. */
object KnownApps {
    val list = listOf(
        KnownApp("com.kakao.talk", "카카오톡", "최적화"),
        KnownApp("com.samsung.android.messaging", "삼성 메시지"),
        KnownApp("com.google.android.apps.messaging", "Google 메시지"),
        KnownApp("com.instagram.android", "Instagram"),
        KnownApp("com.discord", "Discord"),
        KnownApp("org.telegram.messenger", "Telegram"),
        KnownApp("com.whatsapp", "WhatsApp"),
        KnownApp("jp.naver.line.android", "LINE"),
        KnownApp("com.facebook.orca", "Messenger"),
        KnownApp("com.twitter.android", "X"),
        KnownApp("com.nhn.android.band", "네이버 밴드"),
        KnownApp("com.facebook.katana", "Facebook"),
        KnownApp("kr.co.vcnc.android.couple", "비트윈"),
        KnownApp("com.viber.voip", "Viber"),
        KnownApp("com.tencent.mm", "WeChat"),
        KnownApp("com.tencent.mobileqq", "QQ"),
    )
    val packages = list.map { it.packageName }.toSet()
}

data class InstalledApp(val packageName: String, val label: String)

class AppInfoCache(private val context: Context) {
    private val pm = context.packageManager
    private val labels = LruCache<String, String>(200)
    private val icons = LruCache<String, ImageBitmap>(80)

    fun isInstalled(pkg: String): Boolean = try {
        pm.getApplicationInfo(pkg, 0); true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun label(pkg: String): String? {
        labels.get(pkg)?.let { return it }
        return try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().also { labels.put(pkg, it) }
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    fun icon(pkg: String, sizePx: Int): ImageBitmap? {
        val key = "$pkg@$sizePx"
        icons.get(key)?.let { return it }
        return try {
            pm.getApplicationIcon(pkg).toBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).asImageBitmap()
                .also { icons.put(key, it) }
        } catch (e: Exception) {
            null
        }
    }

    /** 실행 가능한 앱 목록(<queries>에 선언한 LAUNCHER 인텐트 범위, QUERY_ALL_PACKAGES 권한 불필요). */
    fun launchableApps(): List<InstalledApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val infos = if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return infos
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }
            .map { InstalledApp(it, label(it) ?: it) }
            .sortedBy { it.label }
    }
}
