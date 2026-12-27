package app.musicnow.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import app.musicnow.BuildConfig
import app.musicnow.MusicNowApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest

sealed interface UpdateState {
    data object None : UpdateState
    data class Available(val release: Release, val failed: Boolean = false) : UpdateState
    data class Downloading(val release: Release, val fraction: Float) : UpdateState
    /** Handed to Android, which may ask the person to confirm. */
    data class Installing(val release: Release) : UpdateState
}

enum class CheckResult { UPDATE, UP_TO_DATE, FAILED }

/**
 * Finds new versions on GitHub Releases and installs them over this one.
 * Android refuses an APK that isn't signed with the same key as the installed app.
 */
class AppUpdater(private val context: Context, private val scope: CoroutineScope) {
    private val http = OkHttpClient()
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Called whenever the app is opened; asks GitHub at most twice a day. */
    fun checkInBackground() {
        if (System.currentTimeMillis() - prefs.getLong(KEY_LAST_CHECK, 0) < CHECK_INTERVAL_MS) return
        scope.launch { check() }
    }

    suspend fun check(): CheckResult = withContext(Dispatchers.IO) {
        val current = _state.value
        if (current !is UpdateState.None && current !is UpdateState.Available) return@withContext CheckResult.UPDATE
        try {
            val request = Request.Builder().url(BuildConfig.UPDATE_URL).header("Accept", "application/vnd.github+json").build()
            val release = http.newCall(request).execute().use { response ->
                // no release has been published yet
                if (response.code == 404) return@use null
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                Release.fromJson(JSONObject(response.body.string()))
            }
            prefs.edit { putLong(KEY_LAST_CHECK, System.currentTimeMillis()) }
            if (release != null && isNewer(release.version, BuildConfig.VERSION_NAME)) {
                _state.value = UpdateState.Available(release)
                CheckResult.UPDATE
            } else {
                _state.value = UpdateState.None
                CheckResult.UP_TO_DATE
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "update check failed", e)
            CheckResult.FAILED
        }
    }

    fun dismiss() {
        if (_state.value !is UpdateState.Downloading) _state.value = UpdateState.None
    }

    fun install() {
        val release = (_state.value as? UpdateState.Available)?.release ?: return
        _state.value = UpdateState.Downloading(release, 0f)
        scope.launch(Dispatchers.IO) {
            try {
                downloadAndCommit(release)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "update failed", e)
                _state.value = UpdateState.Available(release, failed = true)
            }
        }
    }

    /** Streams the APK straight into an install session and hands it to Android once it checks out. */
    private suspend fun downloadAndCommit(release: Release) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        // left over from an update that was interrupted
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(release.size)
            // honoured once MusicNow has installed itself before; otherwise Android asks
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                http.newCall(Request.Builder().url(release.apkUrl).build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val digest = MessageDigest.getInstance("SHA-256")
                    var received = 0L
                    session.openWrite("base.apk", 0, release.size).use { out ->
                        val source = response.body.byteStream()
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            received += count
                            // whole percents, so equal states are dropped instead of redrawn
                            val percent = (received * 100 / release.size).coerceIn(0, 100)
                            _state.value = UpdateState.Downloading(release, percent / 100f)
                        }
                        session.fsync(out)
                    }
                    if (received != release.size) throw IOException("got $received of ${release.size} bytes")
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (release.sha256 != null && !release.sha256.equals(actual, ignoreCase = true)) throw IOException("checksum mismatch")
                }
                _state.value = UpdateState.Installing(release)
                // Android adds the result to this intent, so it has to be mutable
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(context, id, Intent(context, InstallResultReceiver::class.java), flags)
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    internal fun onInstallResult(intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            // Android restarts nothing here: this process is about to be replaced
            PackageInstaller.STATUS_SUCCESS -> _state.value = UpdateState.None
            else -> {
                Log.w(TAG, "install failed: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                val release = (_state.value as? UpdateState.Installing)?.release ?: return
                _state.value = UpdateState.Available(release, failed = status != PackageInstaller.STATUS_FAILURE_ABORTED)
            }
        }
    }

    private companion object {
        const val TAG = "AppUpdater"
        const val KEY_LAST_CHECK = "last_check"
        const val CHECK_INTERVAL_MS = 12L * 60 * 60 * 1000
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) =
        (context.applicationContext as MusicNowApp).updater.onInstallResult(intent)
}
