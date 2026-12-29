// SPDX-License-Identifier: GPL-3.0-only
// Parnevis: the one onboarding flow. A new user sees welcome → enable → select → spell checker → what's new → done;
// someone updating sees only the steps still missing and the what's-new pages; the guide from About or the keyboard
// chip shows only the what's-new pages. All pages share one look: brand line, illustration, title, text, dots and a
// full-width button. Which pages, and where to go next, is decided in [OnboardingPlan].
package helium314.keyboard.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.content.Intent
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.guide.OnboardingPlan
import helium314.keyboard.latin.guide.OnboardingPlan.Page
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.UncachedInputMethodManagerUtils
import helium314.keyboard.latin.utils.localDigits
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.delay

private const val TAG = "Onboarding"

/** Brings the activity showing the onboarding back over the system screen it opened (once the step is done there). */
private fun bringToFront(context: Context) {
    val activity = context.findActivity() ?: return
    try {
        activity.startActivity(Intent(activity, activity.javaClass)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    } catch (e: Exception) {
        Log.w(TAG, "could not come back to the onboarding: $e")
    }
}

fun onboardingStatus(context: Context): OnboardingPlan.Status {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    return OnboardingPlan.Status(
        imeEnabled = UncachedInputMethodManagerUtils.isThisImeEnabled(context, imm),
        imeCurrent = UncachedInputMethodManagerUtils.isThisImeCurrent(context, imm),
        spellDone = SpellCheckerDefault.stepDone(context),
    )
}

/**
 * @param live follow the system state (auto-advance when a step gets done); off only for rendering pages to images.
 * @param spellCheckable whether Android can tell if our spell checker is the default (12+); below, the person confirms.
 * @param showRenamed show the "Persian Dictation is now Parnevis" note on the voice page (updates, and the guide).
 * @param showSpellOnDone offer the spell checker on the last page (the guide, while ours is not the default).
 * @param onFeaturesSeen the what's-new pages were reached (the guide then counts as shown).
 * @param onLeave leave the flow for the settings screen («بعداً», «باز کردن تنظیمات»).
 * @param onFinish «شروع نوشتن».
 */
@Composable
fun OnboardingScreen(
    pages: List<Page>,
    startIndex: Int = 0,
    animated: Boolean = true,
    live: Boolean = true,
    spellCheckable: Boolean = true,
    showRenamed: Boolean = false,
    showSpellOnDone: Boolean = false,
    onFeaturesSeen: () -> Unit = {},
    onLeave: () -> Unit,
    onFinish: () -> Unit,
) {
    val ctx = LocalContext.current
    val imm = remember { ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager }
    var index by rememberSaveable { mutableIntStateOf(startIndex.coerceIn(0, pages.lastIndex)) }
    var forward by remember { mutableStateOf(true) }
    val page = pages[index]
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    fun goTo(target: Int) {
        if (target !in pages.indices) {
            if (target >= pages.size) onFinish()
            return
        }
        forward = target > index
        index = target
    }
    fun advance() = goTo(OnboardingPlan.next(pages, index, onboardingStatus(ctx)))
    /** Moves on from [from] only if it is still the page shown (several watchers may notice the same change). */
    fun advanceFrom(from: Page) { if (pages[index] == from) advance() }
    fun back() = goTo(OnboardingPlan.previous(pages, index, onboardingStatus(ctx)))
    val currentPage by rememberUpdatedState(page)
    // the person went to do the step (opened the system screen or the picker) and came back without it
    var attempted by remember(index) { mutableStateOf(false) }
    var notDoneHint by remember(index) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    if (live) {
        // a step done outside (system settings, the keyboard picker): move on
        OnResume {
            val p = currentPage
            if (OnboardingPlan.isDone(p, onboardingStatus(ctx))) advanceFrom(p)
            else if (attempted && p != Page.SELECT) notDoneHint = true
        }
        LaunchedEffect(page) {
            if (page != Page.ENABLE && page != Page.SELECT && !(page == Page.SPELL && spellCheckable)) return@LaunchedEffect
            var lastDiagnostics = ""
            var ticks = 0
            while (true) {
                delay(250)
                if (OnboardingPlan.isDone(page, onboardingStatus(ctx))) {
                    // done on the system's screen: come back here at once, no need to press back
                    if (page != Page.SELECT && !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                        bringToFront(ctx)
                    advanceFrom(page)
                    break
                }
                // diagnostics for phones where selecting never registers (HyperOS); logcat only
                if (page == Page.SELECT && ticks++ % 8 == 0) {
                    val d = UncachedInputMethodManagerUtils.currentImeDiagnostics(ctx, imm)
                    if (d != lastDiagnostics) Log.i(TAG, "select step: $d")
                    lastDiagnostics = d
                }
            }
        }
    }
    // the keyboard picker closed (our window has the focus again) without Parnevis chosen
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, attempted) {
        if (!live || page != Page.SELECT || !attempted || !focused) return@LaunchedEffect
        delay(700)
        if (!OnboardingPlan.isDone(Page.SELECT, onboardingStatus(ctx))) notDoneHint = true
    }
    LaunchedEffect(page) {
        if (page == Page.WELCOME) ctx.prefs().edit { putBoolean(OnboardingPlan.PREF_WELCOME_SEEN, true) }
        if (page.isFeature || (page == Page.DONE && pages.any { it.isFeature })) onFeaturesSeen()
    }
    BackHandler(enabled = OnboardingPlan.previous(pages, index, onboardingStatus(ctx)) >= 0) { back() }

    val enableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val p = currentPage
        if (live && OnboardingPlan.isDone(p, onboardingStatus(ctx))) advanceFrom(p)
    }
    fun spellConfirmed() {
        ctx.prefs().edit { putBoolean(SpellCheckerDefault.PREF_STEP_DONE, true) }
        advance()
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // back arrow (when there is a page to go back to), brand line; «رد کردن» on the what's-new pages only
        val canGoBack = OnboardingPlan.previous(pages, index, onboardingStatus(ctx)) >= 0
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (canGoBack)
                IconButton(onClick = { back() }) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.spoken_description_action_previous),
                        tint = MaterialTheme.colorScheme.primary)
                }
            Text(
                stringResource(R.string.pd_app_name),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = if (canGoBack) 4.dp else 20.dp).weight(1f),
            )
            if (page.isFeature)
                TextButton(onClick = { goTo(OnboardingPlan.skipTarget(pages)) }) { Text(stringResource(R.string.pd_guide_skip)) }
        }
        AnimatedContent(
            targetState = index,
            transitionSpec = {
                // the next page comes in from the reading direction's end: the left in Persian
                val sign = (if (forward) 1 else -1) * (if (rtl) -1 else 1)
                (slideInHorizontally(tween(320)) { sign * it / 3 } + fadeIn(tween(320))) togetherWith
                    (slideOutHorizontally(tween(320)) { -sign * it / 3 } + fadeOut(tween(200)))
            },
            label = "onboarding",
            modifier = Modifier.weight(1f).fillMaxWidth().pointerInput(index) {
                // swipe between the what's-new pages, as before
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        val towardsNext = if (rtl) total > 0 else total < 0
                        val far = kotlin.math.abs(total) > 48.dp.toPx()
                        if (far && towardsNext && pages[index].isFeature) goTo(index + 1)
                        else if (far && !towardsNext && index > 0 && pages[index - 1].isFeature) goTo(index - 1)
                    },
                ) { _, dx -> total += dx }
            },
        ) { i ->
            PageBody(pages, i, animated, showRenamed, notDoneHint = notDoneHint && i == index)
        }
        Dots(pages.size, index)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val wide = Modifier.fillMaxWidth().widthIn(max = 420.dp).heightIn(min = 52.dp)
            @Composable fun Primary(text: Int, onClick: () -> Unit) = Button(onClick = onClick, modifier = wide) {
                Text(stringResource(text), style = MaterialTheme.typography.titleMedium)
            }
            when (page) {
                Page.WELCOME -> Primary(R.string.pd_onb_start) { advance() }
                Page.ENABLE -> Primary(R.string.pd_onb_enable_action) {
                    attempted = true
                    notDoneHint = false
                    enableLauncher.launch(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)
                        .addCategory(Intent.CATEGORY_DEFAULT))
                }
                Page.SELECT -> Primary(R.string.pd_onb_select_action) {
                    attempted = true
                    notDoneHint = false
                    imm.showInputMethodPicker()
                }
                Page.SPELL -> Primary(R.string.pd_spell_open) {
                    attempted = spellCheckable // below Android 12 there is no telling whether it was done
                    notDoneHint = false
                    SpellCheckerDefault.openSystemSettings(ctx)
                }
                Page.DONE -> Primary(R.string.pd_guide_finish, onFinish)
                else -> Primary(R.string.pd_guide_next) { advance() }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                when (page) {
                    Page.ENABLE, Page.SELECT -> TextButton(onClick = onLeave) { Text(stringResource(R.string.pd_onb_later)) }
                    Page.SPELL -> {
                        if (!spellCheckable) // below Android 12 the default can't be read: the person says it's done
                            TextButton(onClick = { spellConfirmed() }) { Text(stringResource(R.string.pd_spell_did_it)) }
                        TextButton(onClick = { spellConfirmed() }) { Text(stringResource(R.string.pd_spell_skip)) }
                    }
                    Page.DONE -> {
                        if (showSpellOnDone)
                            TextButton(onClick = { SpellCheckerDefault.openSystemSettings(ctx) }) {
                                Text(stringResource(R.string.pd_guide_spell))
                            }
                        TextButton(onClick = onLeave) { Text(stringResource(R.string.pd_guide_open_settings)) }
                    }
                    else -> {}
                }
            }
        }
    }
}

@Composable
private fun Dots(count: Int, current: Int) {
    if (count < 2) return
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val selected = i == current
            Box(
                Modifier.padding(horizontal = 3.dp).height(8.dp).width(if (selected) 22.dp else 8.dp).clip(CircleShape)
                    .background(when {
                        selected -> MaterialTheme.colorScheme.primary
                        i < current -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        else -> MaterialTheme.colorScheme.outlineVariant
                    })
            )
        }
    }
}

@Composable
private fun PageBody(pages: List<Page>, index: Int, animated: Boolean, showRenamed: Boolean, notDoneHint: Boolean) {
    val page = pages[index]
    val (title, body) = when (page) {
        Page.WELCOME -> R.string.pd_onb_welcome_title to R.string.pd_onb_welcome_body
        Page.ENABLE -> R.string.pd_onb_enable_title to R.string.pd_onb_enable_body
        Page.SELECT -> R.string.pd_onb_select_title to R.string.pd_onb_select_body
        Page.SPELL -> R.string.pd_onb_spell_title to R.string.pd_onb_spell_body
        Page.VOICE -> R.string.pd_guide_voice_title to R.string.pd_guide_voice_body
        Page.SWIPE -> R.string.pd_guide_swipe_title to R.string.pd_guide_swipe_body
        Page.LANGUAGES -> R.string.pd_guide_lang_title to R.string.pd_guide_lang_body
        Page.SUGGEST -> R.string.pd_guide_suggest_title to R.string.pd_guide_suggest_body
        Page.DONE -> R.string.pd_guide_done_title to R.string.pd_guide_done_body
    }
    val illustration = @Composable {
        Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1.45f), contentAlignment = Alignment.Center) {
            when (page) {
                Page.WELCOME -> WelcomeIllustration(animated)
                Page.ENABLE -> EnableIllustration(animated)
                Page.SELECT -> SelectIllustration(animated)
                Page.SPELL -> SpellIllustration()
                Page.VOICE -> KeyboardIllustration(animated, IllustrationKind.VOICE)
                Page.SWIPE -> KeyboardIllustration(animated, IllustrationKind.SWIPE)
                Page.LANGUAGES -> KeyboardIllustration(animated, IllustrationKind.LANGUAGES)
                Page.SUGGEST -> KeyboardIllustration(animated, IllustrationKind.SUGGEST)
                Page.DONE -> DoneIllustration(animated)
            }
        }
    }
    val text = @Composable {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            OnboardingPlan.stepNumber(pages, index)?.let { (n, of) ->
                Text(
                    stringResource(R.string.pd_onb_step, n.localDigits(), of.localDigits()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(12.dp))
            }
            Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 480.dp))
            if (notDoneHint) {
                val hint = when (page) {
                    Page.ENABLE -> R.string.pd_onb_enable_retry
                    Page.SELECT -> R.string.pd_onb_select_retry
                    else -> R.string.pd_onb_spell_retry
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(hint),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.widthIn(max = 480.dp).clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            if (page == Page.DONE) {
                // try it right here
                Spacer(Modifier.height(20.dp))
                var text by rememberSaveable { mutableStateOf("") }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text(stringResource(R.string.pd_onb_try)) },
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                    minLines = 2,
                )
            }
            if (page == Page.VOICE && showRenamed) {
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.pd_guide_renamed),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
    // centred, and scrolling when a small or landscape screen can't hold it
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val minHeight = maxHeight
        if (isWideScreen())
            Row(
                Modifier.fillMaxSize().padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { illustration() }
                Box(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center) { text() }
            }
        else
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = minHeight)
                    .padding(horizontal = 28.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                illustration()
                Spacer(Modifier.height(28.dp))
                text()
            }
    }
}

// ---- illustrations of the setup steps, in the same colours as the drawn keyboard of the what's-new pages ----

/** The product's mark: «پ» on a rounded square in the primary colour. */
@Composable
private fun BrandMark(size: Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text("پ", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.52f).sp, lineHeight = (size.value * 0.6f).sp)
    }
}

/** The rounded panel every setup illustration sits on (as the keyboard's background on the other pages). */
@Composable
private fun Panel(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** 0..1 repeating, for the tap pulse; a fixed moment when not animated. */
@Composable
private fun pulse(animated: Boolean, still: Float = 0.35f): Float {
    if (!animated) return still
    val transition = rememberInfiniteTransition(label = "tap")
    val v by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "tap")
    return v
}

/** A ring that marks where to tap, growing and fading with [pulse]. */
private fun Modifier.tapRing(color: Color, pulse: Float, radius: Dp) = drawBehind {
    val r = radius.toPx()
    drawCircle(color.copy(alpha = 0.30f * (1f - pulse)), r * (1f + 0.6f * pulse))
    drawCircle(color.copy(alpha = 0.14f), r)
    drawCircle(color, r, style = Stroke(2.dp.toPx()))
}

/** A grey bar standing for another keyboard's name. */
@Composable
private fun Placeholder(widthFraction: Float, modifier: Modifier = Modifier) {
    Box(modifier) {
        Box(Modifier.fillMaxWidth(widthFraction).height(10.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.outlineVariant))
    }
}

@Composable
private fun WelcomeIllustration(animated: Boolean) {
    val c = MaterialTheme.colorScheme
    val glow = if (animated) {
        val transition = rememberInfiniteTransition(label = "welcome")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Reverse),
            label = "glow").value
    } else 0.5f
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(
            Modifier.size(84.dp).drawBehind {
                drawCircle(c.primary.copy(alpha = 0.06f + 0.05f * glow), size.minDimension * 0.82f)
                drawCircle(c.primary.copy(alpha = 0.12f), size.minDimension * 0.67f)
            },
            contentAlignment = Alignment.Center,
        ) { BrandMark(84.dp) }
        Spacer(Modifier.height(44.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf(
                R.drawable.sym_keyboard_voice_rounded to R.string.pd_onb_welcome_voice,
                R.drawable.ic_settings_gesture to R.string.pd_onb_welcome_swipe,
                R.drawable.ic_settings_correction to R.string.pd_onb_welcome_spell,
            ).forEach { (icon, label) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
                        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = c.onSecondaryContainer)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant,
                        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The system's list of keyboards, with the switch next to Parnevis being turned on. */
@Composable
private fun EnableIllustration(animated: Boolean) {
    val c = MaterialTheme.colorScheme
    val t = pulse(animated, still = 0.3f)
    val on = !animated || t > 0.25f
    Panel {
        Column(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pd_onb_enable_list), style = MaterialTheme.typography.titleSmall,
                color = c.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surface)) {
                @Composable fun row(highlight: Boolean, content: @Composable () -> Unit) = Row(
                    Modifier.fillMaxWidth().height(50.dp)
                        .background(if (highlight) c.primary.copy(alpha = 0.07f) else Color.Transparent)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) { content() }
                row(false) {
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(c.outlineVariant))
                    Placeholder(0.55f, Modifier.weight(1f))
                    // another keyboard, already on: the same switch in grey
                    Switch(checked = true, onCheckedChange = null, colors = SwitchDefaults.colors(
                        checkedTrackColor = c.outline, checkedThumbColor = c.surface, checkedBorderColor = c.outline))
                }
                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.5f))
                row(true) {
                    BrandMark(28.dp)
                    Text(stringResource(R.string.english_ime_name), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.tapRing(c.primary, t, 26.dp)) { Switch(checked = on, onCheckedChange = null) }
                }
                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.5f))
                row(false) {
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(c.outlineVariant))
                    Placeholder(0.4f, Modifier.weight(1f))
                    Switch(checked = false, onCheckedChange = null)
                }
            }
        }
    }
}

/** The system's keyboard picker, Parnevis being chosen. */
@Composable
private fun SelectIllustration(animated: Boolean) {
    val c = MaterialTheme.colorScheme
    val t = pulse(animated, still = 0.3f)
    Panel {
        Column(
            Modifier.fillMaxWidth(0.9f).clip(RoundedCornerShape(24.dp)).background(c.surface)
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Text(stringResource(R.string.pd_onb_select_sheet), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 6.dp))
            @Composable fun row(selected: Boolean, content: @Composable () -> Unit) = Row(
                Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(if (selected) Modifier.tapRing(c.primary, t, 20.dp) else Modifier) {
                    RadioButton(selected = selected, onClick = null, enabled = selected, modifier = Modifier.padding(10.dp))
                }
                Spacer(Modifier.width(6.dp))
                content()
            }
            row(false) { Placeholder(0.5f, Modifier.weight(1f)) }
            row(true) {
                Text(stringResource(R.string.english_ime_name), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            row(false) { Placeholder(0.35f, Modifier.weight(1f)) }
        }
    }
}

/** The default spell checker set to Parnevis, and a sentence where only the real mistake is underlined. */
@Composable
private fun SpellIllustration() {
    val c = MaterialTheme.colorScheme
    Panel {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BrandMark(32.dp)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.pd_onb_spell_setting), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.spell_checker_service_name), style = MaterialTheme.typography.bodyMedium,
                        color = c.primary)
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surface)) {
                val sample = stringResource(R.string.pd_onb_spell_sample)
                val wrong = stringResource(R.string.pd_onb_spell_sample_wrong)
                var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                val squiggle = c.error
                Text(
                    sample, style = MaterialTheme.typography.titleMedium, onTextLayout = { layout = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).drawBehind {
                        val l = layout ?: return@drawBehind
                        val start = sample.indexOf(wrong)
                        if (start < 0) return@drawBehind
                        val boxes = (start until start + wrong.length).map { l.getBoundingBox(it) }
                        val left = boxes.minOf { it.left }
                        val right = boxes.maxOf { it.right }
                        val y = l.getLineBottom(0) - 1.dp.toPx()
                        val step = 3.dp.toPx()
                        val path = Path().apply {
                            moveTo(left, y)
                            var x = left
                            var up = true
                            while (x < right) {
                                x += step
                                lineTo(x.coerceAtMost(right), if (up) y - step * 0.8f else y)
                                up = !up
                            }
                        }
                        drawPath(path, squiggle, style = Stroke(1.6.dp.toPx()))
                    },
                )
                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.5f))
                // the spell checker's suggestions for the mistake
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    listOf("خوب", "خوش", "خوبی").forEachIndexed { i, s ->
                        Text(s, style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                            color = if (i == 0) c.primary else c.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                    }
                }
            }
        }
    }
}

/** Below Android 12 the spell checker step has a «انجام دادم»; its value for previews and renders. */
@Composable
fun rememberSpellCheckable(): Boolean {
    val ctx = LocalContext.current
    return remember { SpellCheckerDefault.isOursDefault(ctx) != null }
}
