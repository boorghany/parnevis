// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import helium314.keyboard.latin.utils.prefs
import androidx.core.content.edit
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import helium314.keyboard.latin.utils.localDigits
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.UncachedInputMethodManagerUtils
import helium314.keyboard.latin.utils.previewDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WelcomeWizard(
    close: () -> Unit,
    finish: () -> Unit
) {
    val ctx = LocalContext.current
    val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    fun determineStep(): Int = when {
        !UncachedInputMethodManagerUtils.isThisImeEnabled(ctx, imm) -> 0
        !UncachedInputMethodManagerUtils.isThisImeCurrent(ctx, imm) -> 2
        // Persian Dictation: step 3 = make our spell checker the default, step 4 = done
        !SpellCheckerDefault.stepDone(ctx) -> 3
        else -> 4
    }
    var step by rememberSaveable { mutableIntStateOf(determineStep()) }
    val scope = rememberCoroutineScope { Dispatchers.IO }
    // Persian Dictation: step 2 shows what each "is this keyboard selected" check says, since on the user's HyperOS
    // phone it never moved on. (Swipe needs no download any more: the internal engine.)
    var imeDiagnostics by remember { mutableStateOf("") }
    LaunchedEffect(step) {
        while (step == 2) {
            imeDiagnostics = UncachedInputMethodManagerUtils.currentImeDiagnostics(ctx, imm)
            delay(1000)
        }
    }
    LaunchedEffect(step) {
        if (step == 2)
            scope.launch {
                while (step == 2 && !UncachedInputMethodManagerUtils.isThisImeCurrent(ctx, imm)) {
                    delay(50)
                }
                step = determineStep() // Persian Dictation: 3 or, if the spell checker is already ours, 4
            }
    }
    val useWideLayout = isWideScreen()
    val stepBackgroundColor = Color(ContextCompat.getColor(ctx, R.color.setup_step_background))
    val textColor = Color(ContextCompat.getColor(ctx, R.color.setup_text_action))
    val textColorDim = textColor.copy(alpha = 0.5f)
    val titleColor = Color(ContextCompat.getColor(ctx, R.color.setup_text_title))
    // Persian Dictation: text on the filled primary button and the current step's circle
    val onTitleColor = if (titleColor.luminance() > 0.4f) Color(0xFF202124) else Color.White
    val appName = stringResource(R.string.pd_app_name) // Persian Dictation: the product name, without "(preview)"
    // Persian Dictation: a smaller title (headlineMedium, was displayMedium); only the title is centred
    @Composable fun bigText() {
        val resource = if (step == 0) R.string.setup_welcome_title else R.string.setup_steps_title
        Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
            Text(
                stringResource(resource, appName),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                color = titleColor,
                modifier = Modifier.fillMaxWidth()
            )
            // Persian Dictation: swipe always works now (internal engine), so this line is always true
            Text(
                    stringResource(R.string.setup_welcome_additional_description),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = titleColor,
                    modifier = Modifier.fillMaxWidth()
                )
        }
    }
    // Persian Dictation: three numbered circles joined by lines (right to left in Persian), done steps checked
    @Composable fun StepIndicator(current: Int) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(Modifier.width(220.dp), verticalAlignment = Alignment.CenterVertically) {
                for (i in 1..4) { // Persian Dictation: four steps (spell checker added)
                    val done = i < current
                    val active = i == current
                    Box(
                        Modifier.size(28.dp).clip(CircleShape)
                            .background(if (active || done) titleColor else stepBackgroundColor),
                        contentAlignment = Alignment.Center
                    ) {
                        if (done)
                            Icon(painterResource(R.drawable.ic_setup_check), null, Modifier.size(18.dp), tint = onTitleColor)
                        else
                            Text(
                                i.localDigits(),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) onTitleColor else textColorDim
                            )
                    }
                    if (i < 4)
                        Box(Modifier.weight(1f).height(2.dp).background(if (done) titleColor else stepBackgroundColor))
                }
            }
        }
    }
    @Composable
    fun Step(step: Int, title: String, instruction: String) {
        StepIndicator(step)
        Column(Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color = stepBackgroundColor)
            .padding(20.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge.merge(color = textColor))
            Spacer(Modifier.height(8.dp))
            Text(instruction, style = MaterialTheme.typography.bodyLarge.merge(color = textColor), textAlign = TextAlign.Start)
        }
    }
    // Persian Dictation: the step's main action is one filled button
    @Composable fun PrimaryButton(text: String, icon: Painter?, action: () -> Unit) {
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = action,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = titleColor, contentColor = onTitleColor)
        ) {
            if (icon != null)
                Icon(icon, null, Modifier.padding(end = 8.dp).size(22.dp))
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
    // Persian Dictation: secondary actions stay tonal cards, now rounded
    @Composable fun SecondaryRow(text: String, icon: Painter, action: () -> Unit) {
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable { action() }
                .background(color = stepBackgroundColor)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, Modifier.padding(end = 12.dp).size(24.dp), tint = textColor)
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.merge(color = textColor))
        }
    }
    @Composable fun steps() {
        if (step == 0)
            Step0(titleColor, onTitleColor) { step = 1 }
        else
            Column {
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                    step = determineStep()
                }
                if (step == 1) {
                    Step(
                        step,
                        stringResource(R.string.setup_step1_title, appName),
                        stringResource(R.string.setup_step1_instruction, appName),
                    )
                    PrimaryButton(stringResource(R.string.setup_step1_action), painterResource(R.drawable.ic_setup_key)) {
                        val intent = Intent()
                        intent.action = Settings.ACTION_INPUT_METHOD_SETTINGS
                        intent.addCategory(Intent.CATEGORY_DEFAULT)
                        launcher.launch(intent)
                    }
                } else if (step == 2) {
                    Step(
                        step,
                        stringResource(R.string.setup_step2_title, appName),
                        stringResource(R.string.setup_step2_instruction, appName),
                    )
                    PrimaryButton(stringResource(R.string.setup_step2_action), painterResource(R.drawable.ic_setup_select),
                        imm::showInputMethodPicker)
                    SecondaryRow(stringResource(R.string.setup_step3_action), painterResource(R.drawable.ic_settings_preferences)) { close() }
                    // Persian Dictation: the diagnostics line stays visible; left to right in a mono-space font
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(imeDiagnostics, style = MaterialTheme.typography.bodySmall.merge(fontFamily = FontFamily.Monospace),
                            color = textColorDim, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                } else if (step == 3) {
                    // Persian Dictation: make this keyboard's spell checker the system default
                    OnResume { if (step == 3 && SpellCheckerDefault.isOursDefault(ctx) == true) step = 4 }
                    Step(
                        step,
                        stringResource(R.string.pd_spell_title),
                        stringResource(R.string.pd_spell_why) + "\n\n" +
                            stringResource(R.string.pd_spell_how, stringResource(R.string.spell_checker_service_name)),
                    )
                    PrimaryButton(stringResource(R.string.pd_spell_open), painterResource(R.drawable.ic_settings_correction)) {
                        SpellCheckerDefault.openSystemSettings(ctx)
                    }
                    fun markDone() {
                        ctx.prefs().edit { putBoolean(SpellCheckerDefault.PREF_STEP_DONE, true) }
                        step = 4
                    }
                    if (SpellCheckerDefault.isOursDefault(ctx) == null) // below Android 12 it can't be checked
                        SecondaryRow(stringResource(R.string.pd_spell_did_it), painterResource(R.drawable.ic_setup_check)) { markDone() }
                    SecondaryRow(stringResource(R.string.pd_spell_skip), painterResource(R.drawable.ic_settings_preferences)) { markDone() }
                } else { // step 4 (HeliBoard's step 3)
                    Step(
                        step,
                        stringResource(R.string.setup_step3_title),
                        stringResource(R.string.setup_step3_instruction, appName),
                    )
                    PrimaryButton(stringResource(R.string.setup_finish_action), painterResource(R.drawable.ic_setup_check)) { finish() }
                    SecondaryRow(stringResource(R.string.setup_step3_action), painterResource(R.drawable.ic_settings_preferences), close)
                }
            }
    }
    Surface {
        CompositionLocalProvider(
            LocalContentColor provides textColor,
            LocalTextStyle provides MaterialTheme.typography.titleLarge.merge(color = textColor),
        ) {
            Box(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                if (useWideLayout)
                    Row {
                        Box(Modifier.weight(0.4f)) {
                            bigText()
                        }
                        Box(Modifier.weight(0.6f)) {
                            steps()
                        }
                    }
                else
                    // Persian Dictation: scrolls when the steps don't fit (the swipe row and diagnostics line),
                    // centred as before when they do
                    BoxWithConstraints {
                        val minHeight = maxHeight
                        Column(
                            Modifier.verticalScroll(rememberScrollState()).heightIn(min = minHeight),
                            verticalArrangement = Arrangement.Center
                        ) {
                            bigText()
                            steps()
                        }
                    }
            }
        }
    }
}

// Persian Dictation: centred content and a full-width filled «شروع» button
@Composable
fun Step0(buttonColor: Color, onButtonColor: Color, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.setup_welcome_image), null)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = buttonColor, contentColor = onButtonColor)
        ) {
            Text(stringResource(R.string.setup_start_action), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Preview
@Composable
private fun Preview() {
    Theme(previewDark) {
        Surface {
            WelcomeWizard({}) {  }
        }
    }
}

@Preview(
    // content cut off on real device, but not here... great?
    device = "spec:orientation=landscape,width=400dp,height=780dp"
)
@Composable
private fun WidePreview() {
    Theme(previewDark) {
        Surface {
            WelcomeWizard({}) {  }
        }
    }
}
