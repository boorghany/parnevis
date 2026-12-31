// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the Gboard-like layouts — Persian symbols page with @ and ﷼, the 🌐 key and number row on by
// default. With RENDER_DIR set, the four pages are also drawn to PNG (key geometry and labels from HeliBoard's
// KeyboardBuilder, drawn with Java2D in the dark theme's colours; icons as symbols), to show what they look like.
package helium314.keyboard

import android.view.inputmethod.EditorInfo
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardId
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.UniqueKeysCache
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.RichInputMethodSubtype
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.utils.SubtypeUtilsAdditional
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class GboardLikeLayoutTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    private fun build(locale: Locale, layout: String, element: KeyboardElement, extra: String? = null): Keyboard {
        val subtype = if (extra != null) SubtypeUtilsAdditional.createAdditionalSubtype(locale, extra, true, true)
            else SubtypeUtilsAdditional.createEmojiCapableAdditionalSubtype(locale, layout, true)
        val p = KeyboardLayoutSet.Params()
        fun set(name: String, value: Any) = KeyboardLayoutSet.Params::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.set(p, value)
        set("editorInfo", EditorInfo())
        set("subtype", RichInputMethodSubtype.get(subtype))
        set("keyboardWidth", 1220)
        set("keyboardHeight", 800)
        // as with the default settings: number row and language key on (the IMM stub can't report two languages)
        val id = KeyboardId(element, p).copy(numberRowEnabled = Defaults.PREF_SHOW_NUMBER_ROW,
            numberRowInSymbols = true, languageSwitchKeyEnabled = Defaults.PREF_SHOW_LANGUAGE_SWITCH_KEY)
        id.editorInfo = EditorInfo()
        val builder = KeyboardBuilder(latinIME, KeyboardParams(UniqueKeysCache.NO_CACHE))
        builder.load(id)
        return builder.build()
    }

    private val persianExtra = "KeyboardLayoutSet=MAIN:farsi|SYMBOLS:symbols_farsi,NoShiftKey,EmojiCapable"

    @Test fun persianSymbolsPageHasAtAndRial() {
        val kb = build(Locale.forLanguageTag("fa"), "farsi", KeyboardElement.SYMBOLS, persianExtra)
        val labels = kb.sortedKeys.mapNotNull { it.label }
        assertTrue("@" in labels, "labels: $labels")
        // number row, two symbol rows and the bottom row, like Gboard (the first symbols row is on the digits' long press)
        assertEquals(4, kb.sortedKeys.map { it.y }.distinct().size) // number row, 2 symbol rows, bottom row
        assertTrue("﷼" in labels && "#" in labels && "«" in labels && "؟" in labels && "؛" in labels, "labels: $labels")
    }

    @Test fun persianLettersHaveLanguageKeyHalfSpaceAndNumberRow() {
        assertTrue(Defaults.PREF_SHOW_LANGUAGE_SWITCH_KEY && Defaults.PREF_SHOW_NUMBER_ROW)
        val kb = build(Locale.forLanguageTag("fa"), "farsi", KeyboardElement.ALPHABET, persianExtra)
        val codes = kb.sortedKeys.map { it.code }
        assertTrue(KeyCode.LANGUAGE_SWITCH in codes, "no 🌐 key")
        assertTrue(KeyCode.ZWNJ in codes, "no half-space key")
        assertTrue("۱".codePointAt(0) in codes && "۰".codePointAt(0) in codes, "no Persian number row")
        // bottom row order like Gboard (visual, right to left in Persian is mirrored by HeliBoard): symbols, comma,
        // 🌐, space, half-space, period, enter
        val bottom = kb.sortedKeys.filter { it.y == kb.sortedKeys.maxOf { k -> k.y } }.sortedBy { it.x }.map { it.code }
        val expected = listOf(KeyCode.SYMBOL_ALPHA, "،".codePointAt(0), KeyCode.LANGUAGE_SWITCH, Constants.CODE_SPACE,
            KeyCode.ZWNJ, ".".codePointAt(0), Constants.CODE_ENTER)
        assertEquals(expected, bottom)
    }

    @Test fun englishLettersHaveLanguageKey() {
        val kb = build(Locale.US, "qwerty", KeyboardElement.ALPHABET)
        assertTrue(KeyCode.LANGUAGE_SWITCH in kb.sortedKeys.map { it.code })
        val labels = build(Locale.US, "qwerty", KeyboardElement.SYMBOLS).sortedKeys.mapNotNull { it.label }
        assertTrue("@" in labels && "$" in labels)
    }

    @Test fun renderPages() {
        val dir = System.getenv("RENDER_DIR") ?: return
        File(dir).mkdirs()
        render(build(Locale.forLanguageTag("fa"), "farsi", KeyboardElement.ALPHABET, persianExtra), File(dir, "persian-letters.png"))
        render(build(Locale.forLanguageTag("fa"), "farsi", KeyboardElement.SYMBOLS, persianExtra), File(dir, "persian-symbols.png"))
        render(build(Locale.US, "qwerty", KeyboardElement.ALPHABET), File(dir, "english-letters.png"))
        render(build(Locale.US, "qwerty", KeyboardElement.SYMBOLS), File(dir, "english-symbols.png"))
    }

    private fun render(kb: Keyboard, file: File) {
        val fontFile = File("src/main/assets/fonts/Vazirmatn-Regular.ttf")
        val base = Font.createFont(Font.TRUETYPE_FONT, fontFile)
        val img = BufferedImage(kb.mOccupiedWidth, kb.mOccupiedHeight + 20, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0x1F, 0x1F, 0x1F); g.fillRect(0, 0, img.width, img.height)
        for (key in kb.sortedKeys) {
            if (key.width <= 0) continue
            val functional = key.code < 0 || key.code == Constants.CODE_ENTER || key.code == Constants.CODE_SPACE && false
            val gap = 8f
            val shape = RoundRectangle2D.Float(key.x + gap / 2, key.y + gap / 2 + 10, key.width - gap, key.height - gap, 26f, 26f)
            g.color = when {
                key.code == Constants.CODE_ENTER -> Color(0x8A, 0xB4, 0xF8)
                functional -> Color(0x3C, 0x40, 0x43)
                else -> Color(0x4A, 0x4C, 0x50)
            }
            g.fill(shape)
            val text = key.label ?: iconText(key.code, key.iconName)
            val arabicScript = text.any { it.code in 0x0600..0x06FF }
            val size = if (text.length > 2) 30f else if (arabicScript) 46f else 40f
            g.font = if (key.label == null) Font("DejaVu Sans", Font.PLAIN, 40) else base.deriveFont(size)
            g.color = if (key.code == Constants.CODE_ENTER) Color(0x20, 0x21, 0x24) else Color(0xE8, 0xEA, 0xED)
            val fm = g.fontMetrics
            val w = fm.stringWidth(text)
            g.drawString(text, key.x + (key.width - w) / 2f, key.y + 10 + (key.height + fm.ascent - fm.descent) / 2f)
            key.hintLabel?.let { hint ->
                g.font = base.deriveFont(20f); g.color = Color(0x9A, 0xA0, 0xA6)
                g.drawString(hint, key.x + key.width - 26f, key.y + 38f)
            }
        }
        g.dispose()
        ImageIO.write(img, "png", file)
        println("rendered ${file.absolutePath}")
    }

    private fun iconText(code: Int, icon: String?) = when {
        code == KeyCode.SHIFT -> "⇧"
        code == KeyCode.DELETE -> "⌫"
        code == Constants.CODE_ENTER -> "↵"
        code == KeyCode.LANGUAGE_SWITCH -> "◍"
        code == KeyCode.NUMPAD -> "#"
        code == KeyCode.SYMBOL_ALPHA -> "?123"
        code == KeyCode.ZWNJ -> "‹|›"
        code == Constants.CODE_SPACE -> ""
        code == KeyCode.EMOJI -> "☺"
        else -> icon ?: ""
    }
}
