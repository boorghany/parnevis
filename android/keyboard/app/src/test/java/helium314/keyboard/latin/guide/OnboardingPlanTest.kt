// SPDX-License-Identifier: GPL-3.0-only
// Parnevis: the onboarding shows only the steps still missing, and the what's-new pages only while pending.
package helium314.keyboard.latin.guide

import helium314.keyboard.latin.guide.OnboardingPlan.Page
import helium314.keyboard.latin.guide.OnboardingPlan.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnboardingPlanTest {
    private val nothingDone = Status(imeEnabled = false, imeCurrent = false, spellDone = false)
    private val allDone = Status(imeEnabled = true, imeCurrent = true, spellDone = true)

    @Test fun freshInstallSeesEverythingOnce() {
        assertEquals(
            listOf(Page.WELCOME, Page.ENABLE, Page.SELECT, Page.SPELL, Page.VOICE, Page.SWIPE, Page.LANGUAGES,
                Page.SUGGEST, Page.DONE),
            OnboardingPlan.forSettings(nothingDone, guidePending = true),
        )
    }

    @Test fun updateWithKeyboardSetUpSeesSpellCheckerAndWhatsNew() {
        assertEquals(
            listOf(Page.SPELL) + OnboardingPlan.FEATURES + Page.DONE,
            OnboardingPlan.forSettings(Status(true, true, false), guidePending = true),
        )
    }

    @Test fun updateWithEverythingSetUpSeesOnlyWhatsNew() {
        assertEquals(OnboardingPlan.FEATURES + Page.DONE, OnboardingPlan.forSettings(allDone, guidePending = true))
    }

    @Test fun everythingDoneAndSeenShowsNothing() {
        assertTrue(OnboardingPlan.forSettings(allDone, guidePending = false).isEmpty())
        // the spell checker alone does not open the flow (the settings screen has its reminder card)
        assertTrue(OnboardingPlan.forSettings(Status(true, true, false), guidePending = false).isEmpty())
    }

    @Test fun keyboardSwitchedAwayLaterSeesOnlySetup() {
        assertEquals(listOf(Page.SELECT, Page.DONE), OnboardingPlan.forSettings(Status(true, false, true), false))
        assertEquals(listOf(Page.WELCOME, Page.ENABLE, Page.SELECT, Page.DONE),
            OnboardingPlan.forSettings(Status(false, false, true), false))
    }

    @Test fun openedAgainMidSetupSkipsWelcome() {
        assertEquals(listOf(Page.ENABLE, Page.SELECT, Page.SPELL) + OnboardingPlan.FEATURES + Page.DONE,
            OnboardingPlan.forSettings(nothingDone, guidePending = true, welcomeSeen = true))
    }

    @Test fun guideShowsOnlyFeaturePages() {
        assertEquals(listOf(Page.VOICE, Page.SWIPE, Page.LANGUAGES, Page.SUGGEST, Page.DONE), OnboardingPlan.forGuide())
        assertTrue(OnboardingPlan.forGuide().none { it.isSetupStep || it == Page.WELCOME })
    }

    @Test fun nextSkipsStepsDoneMeanwhile() {
        val pages = OnboardingPlan.forSettings(nothingDone, guidePending = true)
        val enable = pages.indexOf(Page.ENABLE)
        // enabling alone: on to selecting
        assertEquals(pages.indexOf(Page.SELECT), OnboardingPlan.next(pages, enable, Status(true, false, false)))
        // enabled and selected at once (some phones ask right away), spell checker already ours: straight to what's new
        assertEquals(pages.indexOf(Page.VOICE), OnboardingPlan.next(pages, enable, allDone))
        // the last page ends the flow
        assertEquals(pages.size, OnboardingPlan.next(pages, pages.lastIndex, allDone))
    }

    @Test fun previousSkipsDoneStepsAndStopsAtStart() {
        val pages = OnboardingPlan.forSettings(nothingDone, guidePending = true)
        val voice = pages.indexOf(Page.VOICE)
        assertEquals(pages.indexOf(Page.SPELL), OnboardingPlan.previous(pages, voice, Status(true, true, false)))
        assertEquals(pages.indexOf(Page.WELCOME), OnboardingPlan.previous(pages, voice, allDone))
        assertEquals(-1, OnboardingPlan.previous(pages, 0, allDone))
    }

    @Test fun stepNumbersCountOnlySetupSteps() {
        val pages = OnboardingPlan.forSettings(nothingDone, guidePending = true)
        assertNull(OnboardingPlan.stepNumber(pages, 0))
        assertEquals(1 to 3, OnboardingPlan.stepNumber(pages, pages.indexOf(Page.ENABLE)))
        assertEquals(3 to 3, OnboardingPlan.stepNumber(pages, pages.indexOf(Page.SPELL)))
        val update = OnboardingPlan.forSettings(Status(true, true, false), guidePending = true)
        assertNull(OnboardingPlan.stepNumber(update, 0)) // one step: no "step 1 of 1"
        assertEquals(update.lastIndex, OnboardingPlan.skipTarget(update))
    }
}
