// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: Enter types a new line in multi-line fields even when the app also asks for an action.
package helium314.keyboard.latin

import android.text.InputType
import android.view.inputmethod.EditorInfo
import helium314.keyboard.latin.utils.InputTypeUtils
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class EnterKeyActionTest {
    private fun editor(multiLine: Boolean, imeOptions: Int, pkg: String = "ir.nasim") = EditorInfo().apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                (if (multiLine) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        this.imeOptions = imeOptions
        packageName = pkg
    }

    @Test fun multiLineWithSendIsNewLineAndSendOnLongPress() {
        val e = editor(true, EditorInfo.IME_ACTION_SEND)
        assertEquals(EditorInfo.IME_ACTION_NONE, InputTypeUtils.getImeOptionsActionIdFromEditorInfo(e))
        assertEquals(EditorInfo.IME_ACTION_SEND, InputTypeUtils.getEditorActionIdIgnoringMultiLine(e))
    }

    @Test fun imeMultiLineFlagCountsToo() {
        val e = editor(false, EditorInfo.IME_ACTION_SEND).apply { inputType = inputType or InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE }
        assertEquals(EditorInfo.IME_ACTION_NONE, InputTypeUtils.getImeOptionsActionIdFromEditorInfo(e))
    }

    @Test fun singleLineWithSendSends() {
        val e = editor(false, EditorInfo.IME_ACTION_SEND)
        assertEquals(EditorInfo.IME_ACTION_SEND, InputTypeUtils.getImeOptionsActionIdFromEditorInfo(e))
    }

    @Test fun multiLineWithNoEnterActionIsNewLine() {
        val e = editor(true, EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION)
        assertEquals(EditorInfo.IME_ACTION_NONE, InputTypeUtils.getImeOptionsActionIdFromEditorInfo(e))
        assertEquals(EditorInfo.IME_ACTION_NONE, InputTypeUtils.getEditorActionIdIgnoringMultiLine(e))
    }

    @Test fun pixelLauncherSearchKeepsItsAction() {
        val e = editor(true, EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION, "com.google.android.apps.nexuslauncher")
        assertEquals(EditorInfo.IME_ACTION_SEARCH, InputTypeUtils.getImeOptionsActionIdFromEditorInfo(e))
    }
}
