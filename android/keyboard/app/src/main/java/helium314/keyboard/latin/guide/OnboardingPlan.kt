// SPDX-License-Identifier: GPL-3.0-only
// Parnevis: which pages the one onboarding flow shows (setup steps, then the "what's new" pages), and where it goes
// next when the system state changes. Pure, so it can be tested without a device.
package helium314.keyboard.latin.guide

object OnboardingPlan {
    enum class Page(val isSetupStep: Boolean = false, val isFeature: Boolean = false) {
        WELCOME,
        ENABLE(isSetupStep = true),
        SELECT(isSetupStep = true),
        SPELL(isSetupStep = true),
        VOICE(isFeature = true),
        SWIPE(isFeature = true),
        LANGUAGES(isFeature = true),
        SUGGEST(isFeature = true),
        DONE,
    }

    /** Set once the welcome page was shown: opening the app again mid-setup goes straight to the next step. */
    const val PREF_WELCOME_SEEN = "pd_onboarding_welcome_seen"

    val FEATURES = listOf(Page.VOICE, Page.SWIPE, Page.LANGUAGES, Page.SUGGEST)

    /** What the system says now: keyboard enabled, keyboard the current one, our spell checker set (or confirmed). */
    data class Status(val imeEnabled: Boolean, val imeCurrent: Boolean, val spellDone: Boolean)

    /**
     * The pages shown when the settings app opens; empty when nothing is due.
     * The flow opens while the keyboard is not enabled or not the current one, or while the guide is pending
     * ([GuideState.shouldShowGuide]: once after a fresh install or an update from an earlier version). Steps already
     * done are left out; the welcome page only comes before enabling the keyboard (a new user), and only until seen.
     */
    fun forSettings(status: Status, guidePending: Boolean, welcomeSeen: Boolean = false): List<Page> {
        val keyboardMissing = !status.imeEnabled || !status.imeCurrent
        if (!keyboardMissing && !guidePending) return emptyList()
        val pages = ArrayList<Page>()
        if (!status.imeEnabled) {
            if (!welcomeSeen) pages += Page.WELCOME
            pages += Page.ENABLE
        }
        if (!status.imeCurrent) pages += Page.SELECT
        if (!status.spellDone) pages += Page.SPELL
        if (guidePending) pages += FEATURES
        pages += Page.DONE
        return pages
    }

    /** The guide opened from About or from the keyboard's chip: only the feature pages. */
    fun forGuide(): List<Page> = FEATURES + Page.DONE

    fun isDone(page: Page, status: Status): Boolean = when (page) {
        Page.ENABLE -> status.imeEnabled
        Page.SELECT -> status.imeCurrent
        Page.SPELL -> status.spellDone
        else -> false
    }

    /** The index after [from], skipping setup steps done meanwhile; [pages].size when the flow is over. */
    fun next(pages: List<Page>, from: Int, status: Status): Int {
        var i = from + 1
        while (i < pages.size && isDone(pages[i], status)) i++
        return i
    }

    /** The index before [from], skipping setup steps already done (they would only move on again); -1 if none. */
    fun previous(pages: List<Page>, from: Int, status: Status): Int {
        var i = from - 1
        while (i >= 0 && isDone(pages[i], status)) i--
        return i
    }

    /** Where «رد کردن» on a feature page goes: the last page. */
    fun skipTarget(pages: List<Page>): Int = pages.lastIndex

    /** "Step n of m" for a setup step: its position among the setup steps of [pages], 1-based, and their count
     *  (null for other pages, and when there is only one step). */
    fun stepNumber(pages: List<Page>, index: Int): Pair<Int, Int>? {
        if (!pages[index].isSetupStep) return null
        val steps = pages.filter { it.isSetupStep }
        if (steps.size < 2) return null
        return steps.indexOf(pages[index]) + 1 to steps.size
    }
}
