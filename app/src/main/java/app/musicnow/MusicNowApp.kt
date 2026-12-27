package app.musicnow

import android.app.Application
import app.musicnow.download.DownloadRepository
import app.musicnow.engine.YoutubeEngine
import app.musicnow.update.AppUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class MusicNowApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var engine: YoutubeEngine
        private set
    lateinit var downloads: DownloadRepository
        private set

    lateinit var updater: AppUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        val workDir = File(cacheDir, "work")
        // nothing survives a restart, so whatever is here belongs to a run that died
        workDir.deleteRecursively()
        workDir.mkdirs()
        engine = YoutubeEngine(this, workDir)
        downloads = DownloadRepository(this, engine, scope)
        updater = AppUpdater(this, scope)
    }
}
