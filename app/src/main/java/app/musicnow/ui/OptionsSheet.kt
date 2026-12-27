package app.musicnow.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.musicnow.R
import app.musicnow.engine.Choice
import app.musicnow.engine.DownloadOption
import app.musicnow.engine.Kind
import app.musicnow.engine.VideoInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionsSheet(
    selection: Selection,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onPick: (VideoInfo, Choice) -> Unit,
) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Header(selection)
            when (val info = selection.info) {
                Load.Loading -> Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { CircularProgressIndicator() }
                is Load.Error -> Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(stringResource(info.error.message()))
                    if (info.error.needsSignIn) Button(onSignIn) { Text(stringResource(R.string.sign_in)) }
                    else Button(onRetry) { Text(stringResource(R.string.retry)) }
                }
                is Load.Ready -> Options(info.value) { onPick(info.value, it) }
            }
        }
    }
}

@Composable
private fun Header(selection: Selection) {
    val info = (selection.info as? Load.Ready)?.value
    val title = info?.title ?: selection.title
    val channel = info?.author ?: selection.channel
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(
            "https://i.ytimg.com/vi/${selection.videoId}/mqdefault.jpg",
            info?.durationSeconds?.takeIf { it > 0 }?.let(::formatDuration),
            Modifier.width(128.dp),
        )
        Column {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (channel != null) {
                Text(channel, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Options(info: VideoInfo, onPick: (Choice) -> Unit) {
    if (info.audio.isNotEmpty()) SectionTitle(stringResource(R.string.audio))
    for (option in info.audio) {
        val opus = option.choice.kind == Kind.OPUS
        OptionRow(
            stringResource(if (opus) R.string.option_opus else R.string.option_m4a),
            stringResource(if (opus) R.string.option_opus_detail else R.string.option_m4a_detail),
            option,
            onPick,
        )
    }
    if (info.video.isNotEmpty()) SectionTitle(stringResource(R.string.video))
    for (option in info.video) OptionRow(option.choice.quality.orEmpty(), option.container, option, onPick)
}

@Composable
private fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp),
    color = MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.titleSmall,
)

@Composable
private fun OptionRow(name: String, detail: String, option: DownloadOption, onPick: (Choice) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onPick(option.choice) }.padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.width(56.dp), fontWeight = FontWeight.Medium)
        Text(
            detail,
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (option.size > 0) Text(formatSize(LocalContext.current, option.size), style = MaterialTheme.typography.bodyMedium)
    }
}
