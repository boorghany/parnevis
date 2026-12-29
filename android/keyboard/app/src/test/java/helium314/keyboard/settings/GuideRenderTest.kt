// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: draws the onboarding's pages (setup steps and the guide) to PNG for review (only with RENDER_DIR set; Robolectric native graphics).
package helium314.keyboard.settings

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.guide.OnboardingPlan
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fa-rIR-w400dp-h860dp-xxhdpi")
class GuideRenderTest {
    // the whole flow of a fresh install, as the settings app shows it; the guide is its pages from VOICE on
    private val pages = OnboardingPlan.forSettings(OnboardingPlan.Status(false, false, false), guidePending = true)

    private fun render(name: String) {
        val dir = System.getenv("RENDER_DIR")
        assumeTrue(dir != null)
        for (page in pages.indices) renderPage(dir!!, "onboarding-$name-${page + 1}.png", page, legacySpell = false)
        // the spell checker step below Android 12, with «انجام دادم»
        renderPage(dir!!, "onboarding-$name-${pages.indexOf(OnboardingPlan.Page.SPELL) + 1}-android11.png",
            pages.indexOf(OnboardingPlan.Page.SPELL), legacySpell = true)
    }

    private fun renderPage(dir: String, file: String, page: Int, legacySpell: Boolean) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), GuideActivity::class.java)
            .putExtra(GuideActivity.EXTRA_STATIC, true).putExtra(GuideActivity.EXTRA_PAGE, page)
            .putExtra(GuideActivity.EXTRA_RENDER_PAGES, pages.map { it.name }.toTypedArray())
            .putExtra(GuideActivity.EXTRA_RENDER_LEGACY_SPELL, legacySpell)
        val controller = Robolectric.buildActivity(GuideActivity::class.java, intent).setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        val view = controller.get().window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(dir, file).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        controller.pause().stop().destroy()
    }

    @Test fun light() = render("light")

    @Test fun dark() {
        RuntimeEnvironment.setQualifiers("+night")
        render("dark")
    }
}
