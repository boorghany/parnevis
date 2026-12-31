// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the paste suggestion on number and phone fields.
package helium314.keyboard.latin

import android.text.InputType.TYPE_CLASS_NUMBER
import android.text.InputType.TYPE_CLASS_PHONE
import android.text.InputType.TYPE_CLASS_TEXT
import android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
import android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
import android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
import helium314.keyboard.latin.common.clipTextForField
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NumberClipTest {
    private val number = TYPE_CLASS_NUMBER
    private val decimal = TYPE_CLASS_NUMBER or TYPE_NUMBER_FLAG_DECIMAL
    private val signed = TYPE_CLASS_NUMBER or TYPE_NUMBER_FLAG_SIGNED

    @Test fun persianAndArabicDigits() {
        assertEquals("123456", clipTextForField("۱۲۳۴۵۶", number))
        assertEquals("123456", clipTextForField("١٢٣٤٥٦", number))
        assertEquals("123456", clipTextForField(" 123456\n", number))
        assertEquals("1234", clipTextForField("۱۲۳۴", TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD))
    }

    @Test fun separatorsAreDropped() {
        assertEquals("6037991812345678", clipTextForField("6037 9918 1234 5678", number))
        assertEquals("6037991812345678", clipTextForField("۶۰۳۷-۹۹۱۸-۱۲۳۴-۵۶۷۸", number))
        assertEquals("1250000", clipTextForField("۱٬۲۵۰٬۰۰۰", number))
        assertEquals("1250000", clipTextForField("1,250,000", number))
        assertEquals("1250000", clipTextForField("1.250.000", number))
        assertEquals("123456", clipTextForField("\u200E۱۲۳ ۴۵۶\u200F", number))
    }

    @Test fun decimalAndSign() {
        assertEquals("12.5", clipTextForField("۱۲٫۵", decimal))
        assertEquals("12.5", clipTextForField("12.5", decimal))
        assertNull(clipTextForField("12.5", number))
        assertEquals("-42", clipTextForField("-۴۲", signed))
        assertNull(clipTextForField("-42", number))
    }

    @Test fun notANumber() {
        assertNull(clipTextForField("کد شما ۱۲۳۴۵", number))
        assertNull(clipTextForField("abc", number))
        assertNull(clipTextForField("- , .", number))
        assertNull(clipTextForField("", number))
        assertNull(clipTextForField("1".repeat(65), number))
    }

    @Test fun phone() {
        assertEquals("09123456789", clipTextForField("۰۹۱۲ ۳۴۵ ۶۷۸۹", TYPE_CLASS_PHONE))
        assertEquals("+989123456789", clipTextForField("+98 (912) 345-6789", TYPE_CLASS_PHONE))
        assertEquals("*123#", clipTextForField("*۱۲۳#", TYPE_CLASS_PHONE))
        assertNull(clipTextForField("Ali 0912", TYPE_CLASS_PHONE))
    }

    @Test fun textFieldsUnchanged() {
        assertEquals("سلام ۱۲۳", clipTextForField("سلام ۱۲۳", TYPE_CLASS_TEXT))
    }
}
