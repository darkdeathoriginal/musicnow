package app.musicnow

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.musicnow.ui.MainScreen
import app.musicnow.ui.MainViewModel
import app.musicnow.ui.MusicNowTheme
import app.musicnow.ui.Tab

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { MusicNowTheme { MainScreen(model) } }
    }

    override fun onStart() {
        super.onStart()
        (application as MusicNowApp).updater.checkInBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let(model::submit)
            ACTION_SHOW_DOWNLOADS -> model.showTab(Tab.DOWNLOADS)
        }
    }

    companion object {
        const val ACTION_SHOW_DOWNLOADS = "app.musicnow.SHOW_DOWNLOADS"
    }
}
