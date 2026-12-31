// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the "what's new" guide (the feature pages of the onboarding, see Onboarding.kt), opened from
// About and the keyboard's chip, and the drawn keyboard of those pages.
package helium314.keyboard.settings

import androidx.compose.runtime.getValue
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import helium314.keyboard.latin.R
import helium314.keyboard.latin.guide.GuideState
import helium314.keyboard.latin.guide.OnboardingPlan
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs

class GuideActivity : ComponentActivity() {
    // Parnevis: Persian only
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(helium314.keyboard.latin.common.AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GuideState.onGuideShown(prefs())
        val fromSettings = intent.getBooleanExtra(EXTRA_FROM_SETTINGS, false)
        val static = intent.getBooleanExtra(EXTRA_STATIC, false)
        // the guide shows the what's-new pages; renders may ask for any pages of the onboarding
        val pages = intent.getStringArrayExtra(EXTRA_RENDER_PAGES)?.map { OnboardingPlan.Page.valueOf(it) }
            ?: OnboardingPlan.forGuide()
        val startPage = intent.getIntExtra(EXTRA_PAGE, 0)
        val legacySpell = intent.getBooleanExtra(EXTRA_RENDER_LEGACY_SPELL, false)
        enableEdgeToEdge()
        setContent {
            Theme {
                Surface(Modifier.fillMaxSize()) {
                    OnboardingScreen(
                        pages = pages,
                        startIndex = startPage,
                        animated = !static,
                        live = !static,
                        spellCheckable = if (static) !legacySpell else rememberSpellCheckable(),
                        showRenamed = true,
                        showSpellOnDone = !static && SpellCheckerDefault.isOursDefault(this) == false,
                        onLeave = {
                            if (!fromSettings) startActivity(Intent(this, SettingsActivity::class.java))
                            finish()
                        },
                        onFinish = { finish() },
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_FROM_SETTINGS = "from_settings"
        const val EXTRA_PAGE = "page"
        /** Draws the pages without animation and without watching the system (for rendering them in tests). */
        const val EXTRA_STATIC = "static"
        /** Names of [OnboardingPlan.Page]s to show instead of the guide's pages (renders). */
        const val EXTRA_RENDER_PAGES = "render_pages"
        /** Draws the spell checker step as below Android 12, with «انجام دادم» (renders). */
        const val EXTRA_RENDER_LEGACY_SPELL = "render_legacy_spell"

        fun start(context: Context, fromSettings: Boolean) {
            val intent = Intent(context, GuideActivity::class.java).putExtra(EXTRA_FROM_SETTINGS, fromSettings)
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

internal enum class IllustrationKind { VOICE, SWIPE, LANGUAGES, SUGGEST }

// The Persian layout as the keyboard shows it (number row on, letters left to right as on screen).
private val NUMBER_ROW = listOf("۱", "۲", "۳", "۴", "۵", "۶", "۷", "۸", "۹", "۰")
private val LETTER_ROWS = listOf(
    listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج"),
    listOf("ش", "س", "ی", "ب", "ل", "ا", "ت", "ن", "م", "ک", "گ"),
    listOf("ظ", "ط", "ژ", "ز", "ر", "ذ", "د", "پ", "و", "چ"),
)
private const val SWIPE_WORD = "فردا" // over three rows, so the trail shows the shape

private class KeyboardColors(
    val background: Color, val key: Color, val functionalKey: Color, val text: Color,
    val accent: Color, val onAccent: Color, val stripText: Color,
)

@Composable
private fun keyboardColors(): KeyboardColors {
    val c = MaterialTheme.colorScheme
    return KeyboardColors(
        background = c.surfaceContainerHighest, key = c.surface, functionalKey = c.surfaceContainerHigh,
        text = c.onSurface, accent = c.primary, onAccent = c.onPrimary, stripText = c.onSurfaceVariant,
    )
}

@Composable
internal fun KeyboardIllustration(animated: Boolean, kind: IllustrationKind) {
    val colors = keyboardColors()
    val measurer = rememberTextMeasurer()
    val family = MaterialTheme.typography.bodyMedium.fontFamily
    val mic = painterResource(R.drawable.sym_keyboard_voice_rounded)
    val paste = painterResource(R.drawable.sym_keyboard_paste_rounded)
    val bubble = stringResource(R.string.pd_guide_lang_bubble)
    val transition = rememberInfiniteTransition(label = "guide")
    val pulse by if (animated) transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "pulse")
        else remember { androidx.compose.runtime.mutableFloatStateOf(0.45f) }
    val trail by if (animated) transition.animateFloat(0f, 1f, infiniteRepeatable(keyframes {
        durationMillis = 3200
        0f at 0
        1f at 1800
        1f at 3200
    }), label = "trail") else remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.45f).clip(MaterialTheme.shapes.large)) {
        drawKeyboard(colors, measurer, family, mic, paste, kind, pulse, trail, bubble)
    }
}

private fun DrawScope.drawKeyboard(
    colors: KeyboardColors, measurer: TextMeasurer, family: androidx.compose.ui.text.font.FontFamily?,
    mic: Painter, paste: Painter, kind: IllustrationKind, pulse: Float, trail: Float, bubble: String,
) {
    drawRect(colors.background)
    val pad = size.width * 0.035f
    val rowH = (size.height - pad) / 6f
    val gap = size.width * 0.012f
    val keyW = (size.width - 2 * pad) / 11f
    val corner = CornerRadius(keyW * 0.14f)
    val letterStyle = TextStyle(fontFamily = family, fontSize = (keyW * 0.36f).toSp(), color = colors.text)
    val smallStyle = TextStyle(fontFamily = family, fontSize = (keyW * 0.26f).toSp(), color = colors.text)
    val centers = HashMap<String, Offset>()

    fun key(rect: Rect, label: String?, color: Color = colors.key, style: TextStyle = letterStyle) {
        drawRoundRect(color, rect.topLeft, rect.size, corner)
        if (label != null) drawCentered(measurer, label, rect.center, style)
    }

    // the suggestion strip: the mic on the left as in Persian, the rest depends on the page
    val stripTop = pad
    val stripCenterY = stripTop + rowH / 2
    val micCenter = Offset(pad + keyW * 0.7f, stripCenterY)
    val micSize = rowH * 0.5f
    drawPainter(mic, micCenter, micSize, colors.stripText)
    when (kind) {
        IllustrationKind.VOICE -> {
            // pulsing spotlight around the mic
            val r = rowH * 0.42f
            drawCircle(colors.accent.copy(alpha = 0.35f * (1f - pulse)), r * (1f + 0.9f * pulse), micCenter)
            drawCircle(colors.accent.copy(alpha = 0.18f), r, micCenter)
            drawCircle(colors.accent, r, micCenter, style = Stroke(width = rowH * 0.07f))
            drawPainter(mic, micCenter, micSize, colors.accent)
        }
        IllustrationKind.SWIPE -> {
            drawCentered(measurer, SWIPE_WORD, Offset(size.width / 2, stripCenterY),
                smallStyle.copy(fontWeight = FontWeight.Bold, fontSize = (keyW * 0.32f).toSp()))
        }
        IllustrationKind.LANGUAGES -> {}
        IllustrationKind.SUGGEST -> {
            // a paste chip with a copied number, as shown after copying
            val chip = Rect(pad + keyW * 1.6f, stripTop + rowH * 0.16f, size.width - pad - keyW * 0.4f, stripTop + rowH * 0.84f)
            drawRoundRect(colors.accent.copy(alpha = 0.16f), chip.topLeft, chip.size, CornerRadius(chip.height / 2))
            drawPainter(paste, Offset(chip.right - chip.height * 0.75f, chip.center.y), chip.height * 0.55f, colors.accent)
            drawCentered(measurer, "۰۲۱ ۱۲۳۴ ۵۶۷۸", Offset(chip.center.x - chip.height * 0.3f, chip.center.y),
                smallStyle.copy(fontWeight = FontWeight.Medium, fontSize = (keyW * 0.3f).toSp(), color = colors.accent,
                    textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)) // a number reads left to right
        }
    }

    // number row and letters
    var top = pad + rowH
    NUMBER_ROW.forEachIndexed { i, label ->
        val w = (size.width - 2 * pad) / 10f
        key(Rect(pad + i * w + gap / 2, top + gap / 2, pad + (i + 1) * w - gap / 2, top + rowH - gap / 2), label)
    }
    top += rowH
    LETTER_ROWS.forEachIndexed { r, row ->
        row.forEachIndexed { i, label ->
            val rect = Rect(pad + i * keyW + gap / 2, top + gap / 2, pad + (i + 1) * keyW - gap / 2, top + rowH - gap / 2)
            key(rect, label)
            centers[label] = rect.center
        }
        if (r == 2) key(Rect(pad + 10 * keyW + gap / 2, top + gap / 2, size.width - pad - gap / 2, top + rowH - gap / 2),
            "⌫", colors.functionalKey, letterStyle)
        top += rowH
    }
    // bottom row: symbols, comma, globe, space, half-space, period, enter
    val units = listOf(1.5f to "؟۳۲۱", 1f to "،", 1f to "🌐", 4f to "فارسی", 1f to "‹|›", 1f to ".", 1.5f to "↵")
    val unit = (size.width - 2 * pad) / units.sumOf { it.first.toDouble() }.toFloat()
    var x = pad
    val bottomKeys = ArrayList<Rect>()
    units.forEachIndexed { i, (w, label) ->
        val rect = Rect(x + gap / 2, top + gap / 2, x + w * unit - gap / 2, top + rowH - gap / 2)
        val color = when (i) { 6 -> colors.accent; 0, 2 -> colors.functionalKey; else -> colors.key }
        val style = when (i) {
            6 -> letterStyle.copy(color = colors.onAccent, fontSize = (keyW * 0.5f).toSp())
            0 -> smallStyle.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr) // as on the key: ؟۳۲۱
            else -> smallStyle
        }
        bottomKeys += rect
        key(rect, if (i == 2) null else label, color, style)
        if (i == 2) drawGlobe(rect.center, rowH * 0.18f, colors.text)
        x += w * unit
    }

    if (kind == IllustrationKind.LANGUAGES) {
        // rings around the 🌐 and symbols keys, each with a bubble saying what it gives
        val bubbleStyle = smallStyle.copy(color = colors.onAccent, fontWeight = FontWeight.Bold, fontSize = (keyW * 0.3f).toSp())
        listOf(bottomKeys[2] to bubble, bottomKeys[0] to "@  #  ﷼").forEachIndexed { n, (rect, text) ->
            // the key itself, tinted and outlined (a ring outside would be cut off at the keyboard's edge)
            drawRoundRect(colors.accent.copy(alpha = 0.12f + 0.12f * (1f - pulse)), rect.topLeft, rect.size, corner)
            drawRoundRect(colors.accent, rect.topLeft, rect.size, corner, style = Stroke(rowH * 0.06f))
            val ring = rect
            val layout = measurer.measure(text, bubbleStyle.copy(
                textDirection = if (n == 1) androidx.compose.ui.text.style.TextDirection.Ltr else bubbleStyle.textDirection))
            val w = layout.size.width + keyW * 0.7f
            val h = layout.size.height + rowH * 0.22f
            // the symbols bubble sits over its key; the 🌐 bubble starts at its key and runs towards the middle,
            // so the two never overlap
            val cx = (if (n == 0) rect.center.x - h * 0.9f + w / 2 else rect.center.x).coerceIn(pad + w / 2, size.width - pad - w / 2)
            val bottom = ring.top - rowH * 0.22f
            val box = Rect(cx - w / 2, bottom - h, cx + w / 2, bottom)
            drawRoundRect(colors.accent, box.topLeft, box.size, CornerRadius(h / 2))
            val tail = Path().apply {
                moveTo(rect.center.x - rowH * 0.14f, bottom - 1f)
                lineTo(rect.center.x + rowH * 0.14f, bottom - 1f)
                lineTo(rect.center.x, bottom + rowH * 0.16f)
                close()
            }
            drawPath(tail, colors.accent)
            drawText(layout, topLeft = Offset(box.center.x - layout.size.width / 2f, box.center.y - layout.size.height / 2f))
        }
    }

    if (kind == IllustrationKind.SWIPE) {
        // the gesture trail over ف ر د ا, drawn up to [trail]
        val points = SWIPE_WORD.map { centers[it.toString()]!! }
        val path = Path()
        val steps = 60
        val drawn = (steps * trail).toInt()
        for (s in 0..drawn) {
            val p = pointOnPolyline(points, s / steps.toFloat())
            if (s == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        if (drawn > 0) {
            drawPath(path, colors.accent.copy(alpha = 0.25f), style = Stroke(rowH * 0.32f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, colors.accent, style = Stroke(rowH * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(colors.accent, rowH * 0.12f, pointOnPolyline(points, drawn / steps.toFloat()))
        }
    }
}

private fun pointOnPolyline(points: List<Offset>, t: Float): Offset {
    val lengths = points.zipWithNext { a, b -> (b - a).getDistance() }
    var remaining = lengths.sum() * t.coerceIn(0f, 1f)
    for (i in lengths.indices) {
        if (remaining <= lengths[i] || i == lengths.lastIndex) {
            val f = if (lengths[i] == 0f) 0f else (remaining / lengths[i]).coerceIn(0f, 1f)
            return points[i] + (points[i + 1] - points[i]) * f
        }
        remaining -= lengths[i]
    }
    return points.last()
}

private fun DrawScope.drawCentered(measurer: TextMeasurer, text: String, center: Offset, style: TextStyle) {
    val layout = measurer.measure(text, style)
    drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
}

private fun DrawScope.drawPainter(painter: Painter, center: Offset, side: Float, tint: Color) {
    translate(center.x - side / 2, center.y - side / 2) {
        with(painter) { draw(Size(side, side), colorFilter = ColorFilter.tint(tint)) }
    }
}

private fun DrawScope.drawGlobe(center: Offset, r: Float, color: Color) {
    val stroke = Stroke(r * 0.16f)
    drawCircle(color, r, center, style = stroke)
    drawOval(color, Offset(center.x - r * 0.45f, center.y - r), Size(r * 0.9f, 2 * r), style = stroke)
    drawLine(color, Offset(center.x - r, center.y), Offset(center.x + r, center.y), stroke.width)
}

@Composable
internal fun DoneIllustration(animated: Boolean) {
    val c = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "done")
    val glow by if (animated) transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Reverse), label = "glow")
        else remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.45f)) {
        val center = Offset(size.width / 2, size.height / 2)
        val r = size.height * 0.3f
        drawCircle(c.primary.copy(alpha = 0.08f + 0.06f * glow), r * 1.55f, center)
        drawCircle(c.primary.copy(alpha = 0.14f), r * 1.25f, center)
        drawCircle(c.primary, r, center)
        val check = Path().apply {
            moveTo(center.x - r * 0.42f, center.y + r * 0.02f)
            lineTo(center.x - r * 0.12f, center.y + r * 0.32f)
            lineTo(center.x + r * 0.45f, center.y - r * 0.3f)
        }
        drawPath(check, c.onPrimary, style = Stroke(r * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        // small sparkles around
        listOf(Offset(-1.7f, -0.9f), Offset(1.65f, -1.05f), Offset(1.9f, 0.7f), Offset(-1.85f, 0.85f)).forEachIndexed { i, o ->
            val p = center + Offset(o.x * r, o.y * r)
            drawCircle(if (i % 2 == 0) c.tertiary else c.secondary, r * (0.09f + 0.03f * glow), p)
        }
    }
}
