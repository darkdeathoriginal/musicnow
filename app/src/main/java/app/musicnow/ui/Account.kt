package app.musicnow.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.musicnow.BuildConfig
import app.musicnow.R

@Composable
fun AccountDialog(
    signedIn: Boolean,
    onDismiss: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onCheckForUpdate: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.account)) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(if (signedIn) R.string.account_signed_in else R.string.account_signed_out))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.version, BuildConfig.VERSION_NAME),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onCheckForUpdate) { Text(stringResource(R.string.update_check)) }
            }
        }
    },
    confirmButton = {
        if (signedIn) TextButton(onSignOut) { Text(stringResource(R.string.sign_out)) }
        else TextButton(onSignIn) { Text(stringResource(R.string.sign_in)) }
    },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
)

@Composable
fun SignInDialog(state: SignIn, onDismiss: () -> Unit, onRetry: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        // the code must survive a stray tap outside, so only the button closes this
        onDismissRequest = {},
        title = { Text(stringResource(R.string.sign_in)) },
        text = {
            when (state) {
                SignIn.Waiting -> Text(stringResource(R.string.sign_in_getting_code))
                is SignIn.Failed -> Text(stringResource(state.error.message()))
                is SignIn.Code -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.sign_in_steps))
                    SelectionContainer {
                        Text(
                            state.code.code,
                            color = MaterialTheme.colorScheme.primary,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    Text(state.code.url, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            when (state) {
                SignIn.Waiting -> Unit
                is SignIn.Failed -> TextButton(onRetry) { Text(stringResource(R.string.retry)) }
                is SignIn.Code -> TextButton({
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("code", state.code.code))
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.code.url)))
                    } catch (_: ActivityNotFoundException) {
                        // the address is on screen, so it can be opened on another device
                    }
                }) { Text(stringResource(R.string.copy_and_open)) }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
