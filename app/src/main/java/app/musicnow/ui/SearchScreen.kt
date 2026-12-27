package app.musicnow.ui

import android.content.ClipboardManager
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.musicnow.R
import app.musicnow.engine.Video

@Composable
fun SearchScreen(
    query: String,
    results: Load<List<Video>>?,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onOpen: (Video) -> Unit,
    onDownloadSong: (Video) -> Unit,
    onSignIn: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        SearchField(query, onQueryChange, onSubmit)
        when (results) {
            null -> Message(stringResource(R.string.search_empty_title), stringResource(R.string.search_empty_body))
            Load.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            is Load.Error -> Message(null, stringResource(results.error.message())) {
                if (results.error.needsSignIn) Button(onSignIn) { Text(stringResource(R.string.sign_in)) }
                else Button({ onSubmit(query) }) { Text(stringResource(R.string.retry)) }
            }
            is Load.Ready ->
                if (results.value.isEmpty()) Message(null, stringResource(R.string.no_results))
                else LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(results.value, key = { it.id }) { video ->
                        VideoRow(video, onOpen = { onOpen(video) }, onDownload = { onDownloadSong(video) })
                    }
                }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onSubmit: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    fun submit(text: String) {
        focus.clearFocus()
        onSubmit(text)
    }
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconAction(R.drawable.ic_close, R.string.clear) { onQueryChange("") }
            } else {
                TextButton(
                    onClick = {
                        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!text.isNullOrBlank()) submit(text.take(500))
                    },
                    modifier = Modifier.padding(end = 4.dp),
                ) { Text(stringResource(R.string.paste)) }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit(query) }),
    )
}

@Composable
private fun VideoRow(video: Video, onOpen: () -> Unit, onDownload: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(video.thumbnail, video.duration, Modifier.width(128.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                video.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val views = if (video.views > 0) stringResource(R.string.views, formatViews(video.views)) else null
            Text(
                listOfNotNull(video.channel, views).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconAction(R.drawable.ic_download, R.string.download_song, onClick = onDownload)
    }
}
