package app.musicnow.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicnow.R
import app.musicnow.engine.Choice
import app.musicnow.engine.Kind
import app.musicnow.update.CheckResult
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(model: MainViewModel) {
    val tab by model.tab.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val results by model.results.collectAsStateWithLifecycle()
    val downloads by model.downloads.collectAsStateWithLifecycle()
    val selection by model.selection.collectAsStateWithLifecycle()
    val signIn by model.signIn.collectAsStateWithLifecycle()
    val signedIn by model.signedIn.collectAsStateWithLifecycle()
    val update by model.update.collectAsStateWithLifecycle()
    var accountOpen by rememberSaveable { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val startedText = stringResource(R.string.download_started)
    val showText = stringResource(R.string.show)
    val upToDateText = stringResource(R.string.update_none)
    val checkFailedText = stringResource(R.string.update_check_failed)
    val askForNotifications = rememberNotificationRequest()
    fun started() {
        askForNotifications()
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(startedText, showText) == SnackbarResult.ActionPerformed) model.showTab(Tab.DOWNLOADS)
        }
    }

    BackHandler(enabled = tab == Tab.DOWNLOADS) { model.showTab(Tab.SEARCH) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (tab == Tab.SEARCH) R.string.app_name else R.string.tab_downloads)) },
                actions = { IconAction(R.drawable.ic_account, R.string.account) { accountOpen = true } },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == Tab.SEARCH,
                    onClick = { model.showTab(Tab.SEARCH) },
                    icon = { Icon(painterResource(R.drawable.ic_search), null) },
                    label = { Text(stringResource(R.string.tab_search)) },
                )
                NavigationBarItem(
                    selected = tab == Tab.DOWNLOADS,
                    onClick = { model.showTab(Tab.DOWNLOADS) },
                    icon = {
                        val active = downloads.count { it.state.isActive }
                        BadgedBox(badge = { if (active > 0) Badge { Text(active.toString()) } }) {
                            Icon(painterResource(R.drawable.ic_download), null)
                        }
                    },
                    label = { Text(stringResource(R.string.tab_downloads)) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                Tab.SEARCH -> SearchScreen(
                    query = query,
                    results = results,
                    onQueryChange = model::setQuery,
                    onSubmit = model::submit,
                    onOpen = model::select,
                    onDownloadSong = {
                        model.download(it, Choice(Kind.M4A))
                        started()
                    },
                    onSignIn = model::startSignIn,
                )
                Tab.DOWNLOADS -> DownloadsScreen(
                    items = downloads,
                    onCancel = model::cancel,
                    onRetry = model::retry,
                    onRemove = model::remove,
                    onDelete = model::deleteFile,
                    onSignIn = model::startSignIn,
                    onMessage = { scope.launch { snackbar.showSnackbar(it) } },
                )
            }
        }
    }

    selection?.let { current ->
        OptionsSheet(
            selection = current,
            onDismiss = model::closeSelection,
            onRetry = model::retrySelection,
            onSignIn = model::startSignIn,
            onPick = { info, choice ->
                model.download(info, choice)
                model.closeSelection()
                started()
            },
        )
    }
    if (accountOpen) {
        AccountDialog(
            signedIn = signedIn,
            onDismiss = { accountOpen = false },
            onSignIn = {
                accountOpen = false
                model.startSignIn()
            },
            onCheckForUpdate = {
                accountOpen = false
                scope.launch {
                    when (model.checkForUpdate()) {
                        CheckResult.UPDATE -> Unit
                        CheckResult.UP_TO_DATE -> snackbar.showSnackbar(upToDateText)
                        CheckResult.FAILED -> snackbar.showSnackbar(checkFailedText)
                    }
                }
            },
            onSignOut = {
                accountOpen = false
                model.signOut()
            },
        )
    }
    // installing restarts the app, so running downloads and an open sign-in come first
    if (signIn == null && downloads.none { it.state.isActive }) {
        UpdateDialog(update, onInstall = model::installUpdate, onDismiss = model::dismissUpdate)
    }
    signIn?.let { SignInDialog(it, onDismiss = model::closeSignIn, onRetry = model::startSignIn) }
}

/** Android 13+ hides the progress notification until this is granted; downloads work either way. */
@Composable
private fun rememberNotificationRequest(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var asked by rememberSaveable { mutableStateOf(false) }
    return {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (!asked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        ) {
            asked = true
            launcher.launch(permission)
        }
    }
}
