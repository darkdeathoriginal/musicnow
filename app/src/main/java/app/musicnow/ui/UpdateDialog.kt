package app.musicnow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.musicnow.R
import app.musicnow.update.UpdateState

@Composable
fun UpdateDialog(state: UpdateState, onInstall: () -> Unit, onDismiss: () -> Unit) {
    if (state is UpdateState.None) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (state) {
                    is UpdateState.Available -> {
                        Text(
                            stringResource(
                                R.string.update_version,
                                state.release.version,
                                formatSize(LocalContext.current, state.release.size),
                            )
                        )
                        if (state.failed) Text(stringResource(R.string.update_failed), color = MaterialTheme.colorScheme.error)
                        if (state.release.notes.isNotEmpty()) {
                            Text(
                                state.release.notes,
                                Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    is UpdateState.Downloading -> {
                        Text(stringResource(R.string.downloading))
                        LinearProgressIndicator({ state.fraction }, Modifier.fillMaxWidth())
                    }
                    is UpdateState.Installing -> {
                        Text(stringResource(R.string.update_installing))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    UpdateState.None -> Unit
                }
            }
        },
        confirmButton = {
            if (state is UpdateState.Available) TextButton(onInstall) { Text(stringResource(R.string.update_install)) }
        },
        dismissButton = {
            if (state !is UpdateState.Downloading) TextButton(onDismiss) { Text(stringResource(R.string.update_later)) }
        },
    )
}
