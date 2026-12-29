// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the guide's hints inside the keyboard: a coach mark pointing at the mic, then one chip that opens the guide.
package helium314.keyboard.latin.guide

import android.view.LayoutInflater
import android.view.View
import androidx.core.view.isGone
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.databinding.ClipboardSuggestionBinding
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.GuideActivity

object KeyboardHints {
    /** Shows the hint due for this keyboard opening in the suggestion strip, if any. Never blocks typing. */
    fun maybeShow(ime: LatinIME, strip: SuggestionStripView): Boolean {
        val prefs = ime.prefs()
        val mic = strip.visiblePinnedVoiceKey()
        return when (GuideState.nextHint(prefs, mic != null)) {
            GuideState.Hint.COACH_MARK -> {
                val rtl = strip.layoutDirection == View.LAYOUT_DIRECTION_RTL
                // the mic is at the strip's end: on the left in Persian, on the right otherwise
                val arrow = if (rtl) "  ←" else "  →"
                strip.setExternalSuggestionView(chip(ime, strip, ime.getString(R.string.pd_guide_coach) + arrow, null) {
                    GuideState.onCoachMarkDismissed(prefs)
                }, false)
                strip.pulseVoiceKey()
                true
            }
            GuideState.Hint.GUIDE_CHIP -> {
                strip.setExternalSuggestionView(chip(ime, strip, ime.getString(R.string.pd_guide_chip),
                    ToolbarKey.SETTINGS.name.lowercase()) {
                    GuideActivity.start(ime, fromSettings = false)
                }, false)
                true
            }
            GuideState.Hint.NONE -> false
        }
    }

    private fun chip(ime: LatinIME, strip: SuggestionStripView, text: String, iconName: String?, onTap: () -> Unit): View {
        val binding = ClipboardSuggestionBinding.inflate(LayoutInflater.from(ime), strip, false)
        val textView = binding.clipboardSuggestionText
        val colors = Settings.getValues().mColors
        textView.text = text
        textView.typeface = KeyboardTypeface.resolveMedium(text)
        textView.setTextColor(colors.get(ColorType.KEY_TEXT))
        iconName?.let { KeyboardIconsSet.instance.getIconDrawable(it) }?.let { icon ->
            icon.setBounds(0, 0, textView.lineHeight, textView.lineHeight)
            colors.setColor(icon, ColorType.CLIPBOARD_SUGGESTION_ICON)
            textView.setCompoundDrawablesRelative(icon, null, null, null)
        }
        fun remove() {
            if (binding.root.parent != null && !binding.root.isGone) {
                ime.setNeutralSuggestionStrip()
                ime.mHandler.postResumeSuggestions(false)
            }
            binding.root.isGone = true
        }
        textView.setOnClickListener { onTap(); remove() }
        val close = binding.clipboardSuggestionClose
        close.setImageDrawable(KeyboardIconsSet.instance.getIconDrawable(ToolbarKey.CLOSE_HISTORY.name.lowercase()))
        close.layoutParams.width = textView.lineHeight
        close.layoutParams.height = textView.lineHeight
        close.setOnClickListener {
            if (iconName == null) GuideState.onCoachMarkDismissed(ime.prefs())
            remove()
        }
        colors.setColor(close, ColorType.REMOVE_SUGGESTION_ICON)
        colors.setBackground(binding.root, ColorType.CLIPBOARD_SUGGESTION_BACKGROUND)
        return binding.root
    }
}
