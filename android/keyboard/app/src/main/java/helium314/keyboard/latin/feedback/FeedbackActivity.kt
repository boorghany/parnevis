// SPDX-License-Identifier: GPL-3.0-only
// Parnevis: the feedback form, opened from the feedback key in the suggestion strip. It sends only what the user
// writes here (kind, message, optional email) and the app version, Android version and phone model: no screenshot,
// nothing typed in other apps.
package helium314.keyboard.latin.feedback

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Patterns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.AppLanguage
import helium314.keyboard.latin.utils.CloseIcon
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class FeedbackActivity : ComponentActivity() {
    // Parnevis: Persian only
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // when the form was opened (kept across rotation), for the collector's bot check
        openedAt = savedInstanceState?.getLong(STATE_OPENED_AT) ?: SystemClock.elapsedRealtime()
        val lastEmail = prefs().getString(PREF_LAST_EMAIL, "") ?: ""
        setContent {
            Theme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) {
                        FeedbackScreen(
                            initialEmail = lastEmail,
                            formMs = { SystemClock.elapsedRealtime() - openedAt },
                            onEmailUsed = { prefs().edit().putString(PREF_LAST_EMAIL, it).apply() },
                            onClose = { finish() },
                        )
                    }
                }
            }
        }
    }

    private var openedAt = 0L

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_OPENED_AT, openedAt)
    }

    companion object {
        private const val STATE_OPENED_AT = "opened_at"
        private const val PREF_LAST_EMAIL = "pd_feedback_last_email"

        /** From the keyboard (a service): a task of its own, so it opens over any app. */
        fun start(context: Context) {
            val intent = Intent(context, FeedbackActivity::class.java)
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

private enum class SendState { EDITING, SENDING, SENT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedbackScreen(initialEmail: String, formMs: () -> Long, onEmailUsed: (String) -> Unit, onClose: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(FeedbackSender.Kind.BUG) }
    var message by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var state by rememberSaveable { mutableStateOf(SendState.EDITING) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var emailInvalid by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val errNetwork = stringResource(R.string.pd_feedback_error_network)
    val errBusy = stringResource(R.string.pd_feedback_error_busy)
    val errServer = stringResource(R.string.pd_feedback_error_server)

    if (state == SendState.SENT) {
        LaunchedEffect(Unit) {
            delay(2500)
            onClose()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pd_feedback_title)) },
                navigationIcon = { IconButton(onClick = onClose) { CloseIcon(R.string.pd_feedback_close) } },
            )
        },
    ) { innerPadding ->
        if (state == SendState.SENT) {
            Column(
                Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("✓", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(12.dp))
                Text(
                    stringResource(R.string.pd_feedback_sent),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
            }
            return@Scaffold
        }
        val editing = state == SendState.EDITING
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((k, label) in listOf(
                    FeedbackSender.Kind.BUG to R.string.pd_feedback_kind_bug,
                    FeedbackSender.Kind.IDEA to R.string.pd_feedback_kind_idea,
                    FeedbackSender.Kind.OTHER to R.string.pd_feedback_kind_other,
                )) {
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k },
                        label = { Text(stringResource(label)) },
                        enabled = editing,
                    )
                }
            }
            OutlinedTextField(
                value = message,
                onValueChange = { message = it.take(FeedbackSender.MAX_MESSAGE); error = null },
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
                enabled = editing,
                label = { Text(stringResource(R.string.pd_feedback_message)) },
                placeholder = { Text(stringResource(R.string.pd_feedback_message_hint)) },
                supportingText = {
                    Text(
                        persianDigits("${message.length} / ${FeedbackSender.MAX_MESSAGE}"),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.End,
                    )
                },
                // each line reads in the direction of its own first letter (English text was laid out right to left)
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = 5,
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it.take(200); emailInvalid = false },
                modifier = Modifier.fillMaxWidth(),
                enabled = editing,
                singleLine = true,
                label = { Text(stringResource(R.string.pd_feedback_email)) },
                supportingText = {
                    Text(stringResource(if (emailInvalid) R.string.pd_feedback_email_invalid else R.string.pd_feedback_email_help))
                },
                isError = emailInvalid,
                // an address reads left to right inside the right-to-left form
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
            )
            Text(
                stringResource(R.string.pd_feedback_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp), // lined up with the fields' helper lines
            )
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 16.dp))
            }
            Button(
                onClick = {
                    val mail = email.trim()
                    if (mail.isNotEmpty() && !Patterns.EMAIL_ADDRESS.matcher(mail).matches()) {
                        emailInvalid = true
                        return@Button
                    }
                    onEmailUsed(mail)
                    error = null
                    state = SendState.SENDING
                    val ms = formMs()
                    scope.launch {
                        val result = FeedbackSender.send(kind, message.trim(), mail.ifEmpty { null }, ms)
                        if (result is FeedbackSender.Result.Ok) state = SendState.SENT
                        else {
                            error = when (result) {
                                is FeedbackSender.Result.Http ->
                                    if (result.code == 429) errBusy else errServer.format(persianDigits(result.code.toString()))
                                else -> errNetwork
                            }
                            state = SendState.EDITING
                        }
                    }
                },
                enabled = editing && message.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state == SendState.SENDING) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.pd_feedback_sending))
                } else Text(stringResource(R.string.pd_feedback_send))
            }
        }
    }
}

internal fun persianDigits(s: String) = buildString(s.length) {
    for (c in s) append(if (c in '0'..'9') '۰' + (c - '0') else c)
}
