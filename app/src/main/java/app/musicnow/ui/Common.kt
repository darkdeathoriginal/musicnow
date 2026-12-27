package app.musicnow.ui

import android.content.Context
import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.musicnow.R
import app.musicnow.engine.EngineError
import coil3.compose.AsyncImage
import java.util.Locale

@Composable
fun IconAction(@DrawableRes icon: Int, @StringRes label: Int, modifier: Modifier = Modifier, onClick: () -> Unit) =
    IconButton(onClick, modifier) { Icon(painterResource(icon), stringResource(label)) }

@Composable
fun Thumbnail(url: String, duration: String?, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(16f / 9).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (duration != null) {
            Text(
                duration,
                Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
fun Message(title: String?, body: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        action()
    }
}

@StringRes
fun EngineError.message(): Int = when (this) {
    EngineError.LOGIN_REQUIRED -> R.string.error_login_required
    EngineError.SIGNIN_CHECK -> R.string.error_signin_check
    EngineError.IP_BLOCKED -> R.string.error_ip_blocked
    EngineError.AGE_RESTRICTED -> R.string.error_age_restricted
    EngineError.UNAVAILABLE -> R.string.error_unavailable
    EngineError.LIVE -> R.string.error_live
    EngineError.LOGIN_EXPIRED -> R.string.error_login_expired
    EngineError.NETWORK -> R.string.error_network
    EngineError.WEBVIEW -> R.string.error_webview
    EngineError.INTERRUPTED -> R.string.error_interrupted
    EngineError.STORAGE -> R.string.error_storage
    EngineError.FAILED -> R.string.error_failed
}

val EngineError.needsSignIn get() = this == EngineError.LOGIN_REQUIRED || this == EngineError.AGE_RESTRICTED

fun formatSize(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

fun formatViews(views: Long): String = when {
    views >= 1_000_000_000 -> String.format(Locale.getDefault(), "%.1fB", views / 1e9)
    views >= 1_000_000 -> String.format(Locale.getDefault(), "%.1fM", views / 1e6)
    views >= 1_000 -> String.format(Locale.getDefault(), "%.1fK", views / 1e3)
    else -> views.toString()
}

fun formatDuration(seconds: Long): String {
    val rest = String.format(Locale.ROOT, "%02d", seconds % 60)
    val minutes = seconds / 60
    return if (minutes >= 60) String.format(Locale.ROOT, "%d:%02d:%s", minutes / 60, minutes % 60, rest) else "$minutes:$rest"
}
