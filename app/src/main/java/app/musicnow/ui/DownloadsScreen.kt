package app.musicnow.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.musicnow.R
import app.musicnow.download.DownloadItem
import app.musicnow.download.DownloadState
import app.musicnow.engine.Kind

@Composable
fun DownloadsScreen(
    items: List<DownloadItem>,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDelete: (String) -> Unit,
    onSignIn: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val cannotOpen = stringResource(R.string.cannot_open)
    var deleting by remember { mutableStateOf<DownloadItem?>(null) }

    if (items.isEmpty()) {
        Message(stringResource(R.string.downloads_empty_title), stringResource(R.string.downloads_empty_body))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(items, key = { it.id }) { item ->
            val state = item.state
            DownloadRow(
                item,
                onSignIn = onSignIn,
                onClick = when {
                    state is DownloadState.Done -> {
                        { if (!context.launch(Intent.ACTION_VIEW, state)) onMessage(cannotOpen) }
                    }
                    else -> null
                },
            ) {
                when (state) {
                    is DownloadState.Done -> Menu(
                        R.string.share to { if (!context.launch(Intent.ACTION_SEND, state)) onMessage(cannotOpen) },
                        R.string.delete_file to { deleting = item },
                        R.string.remove_from_list to { onRemove(item.id) },
                    )
                    is DownloadState.Failed -> {
                        IconAction(R.drawable.ic_retry, R.string.retry) { onRetry(item.id) }
                        IconAction(R.drawable.ic_close, R.string.remove_from_list) { onRemove(item.id) }
                    }
                    else -> IconAction(R.drawable.ic_close, R.string.cancel) { onCancel(item.id) }
                }
            }
        }
    }

    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_body, item.title)) },
            confirmButton = {
                TextButton({
                    onDelete(item.id)
                    deleting = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun DownloadRow(item: DownloadItem, onClick: (() -> Unit)?, onSignIn: () -> Unit, actions: @Composable () -> Unit) {
    val context = LocalContext.current
    val state = item.state
    Row(
        Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(item.thumbnail, null, Modifier.width(96.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val status = when (state) {
                DownloadState.Queued -> stringResource(R.string.queued)
                DownloadState.Saving -> stringResource(R.string.saving)
                is DownloadState.Running ->
                    if (state.total > 0) {
                        stringResource(R.string.progress_of, formatSize(context, state.received), formatSize(context, state.total))
                    } else stringResource(R.string.starting)
                is DownloadState.Done -> formatSize(context, state.size)
                is DownloadState.Failed -> stringResource(state.error.message())
            }
            Text(
                "${item.format()} · $status",
                color = if (state is DownloadState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (state is DownloadState.Failed && state.error.needsSignIn) {
                TextButton(onSignIn, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.sign_in)) }
            }
            if (state is DownloadState.Running || state is DownloadState.Saving) {
                val fraction = (state as? DownloadState.Running)?.fraction
                if (fraction != null) LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        Row { actions() }
    }
}

@Composable
private fun Menu(vararg entries: Pair<Int, () -> Unit>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(R.drawable.ic_more, R.string.more) { open = true }
        DropdownMenu(open, { open = false }) {
            for ((label, action) in entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}

@Composable
private fun DownloadItem.format() = when (choice.kind) {
    Kind.M4A -> stringResource(R.string.option_m4a)
    Kind.OPUS -> stringResource(R.string.option_opus)
    Kind.VIDEO -> choice.quality ?: stringResource(R.string.video)
}

/** Hands the file to another app; false when it is gone or nothing can take it. */
private fun Context.launch(action: String, file: DownloadState.Done): Boolean {
    val uri = Uri.parse(file.uri)
    val exists = runCatching { contentResolver.openFileDescriptor(uri, "r")?.close() }.isSuccess
    if (!exists) return false
    val intent = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (action == Intent.ACTION_SEND) intent.setType(file.mime).putExtra(Intent.EXTRA_STREAM, uri)
    else intent.setDataAndType(uri, file.mime)
    return try {
        startActivity(if (action == Intent.ACTION_SEND) Intent.createChooser(intent, null) else intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
