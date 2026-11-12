package com.osmanit.screenrecorder.licence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The unlock code is produced in three places - this app, `tools/licence/Make-Code.ps1` and
 * `tools/licence/web/index.php`. They must agree exactly, or codes issued by the generators stop opening the
 * app. These are the fixed answers all three are checked against; if a change here makes them fail, the two
 * generators have to change with it.
 */
class LicenceTest {

    private val secret = "test-secret-do-not-use-in-a-build"

    @Test
    fun `code for a known device id is fixed`() {
        assertEquals("HJVG-MKVP-DG", Licence.codeFor("7K4M-92XB", secret))
    }

    @Test
    fun `how the customer typed it makes no difference`() {
        val expected = Licence.codeFor("7K4M-92XB", secret)
        assertEquals(expected, Licence.codeFor("7k4m-92xb", secret))
        assertEquals(expected, Licence.codeFor("7K4M92XB", secret))
        assertEquals(expected, Licence.codeFor(" 7K4M - 92XB ", secret))
    }

    @Test
    fun `a different phone gets a different code`() {
        assertNotEquals(Licence.codeFor("7K4M-92XB", secret), Licence.codeFor("3B9P-X1QD", secret))
    }

    @Test
    fun `a different secret gets a different code`() {
        assertNotEquals(Licence.codeFor("7K4M-92XB", secret), Licence.codeFor("7K4M-92XB", "another secret"))
    }

    /** Also pinned in the website's buy/lib.php (BUY_TIMED_VECTOR), Make-Code.ps1 and licence/index.php. */
    @Test
    fun `timed code for a known device id and day is fixed`() {
        assertEquals("MA0T-RX87-N1WA", Licence.timedCodeFor("7K4M-92XB", 20800, secret))
    }

    @Test
    fun `a timed code carries its last day in the first three characters`() {
        // 20800 = 20*1024 + 10*32 + 0 -> M, A, 0
        assertEquals("MA0", Licence.timedCodeFor("7K4M-92XB", 20800, secret).take(3))
    }

    @Test
    fun `a later day gets a different signature, so the day can't be edited`() {
        val a = Licence.timedCodeFor("7K4M-92XB", 20800, secret).drop(3)
        val b = Licence.timedCodeFor("7K4M-92XB", 20801, secret).drop(3)
        assertNotEquals(a, b)
    }

    @Test
    fun `timed and lifetime codes differ in length`() {
        assertEquals(12, Licence.timedCodeFor("7K4M-92XB", 20800, secret).replace("-", "").length)
        assertEquals(10, Licence.codeFor("7K4M-92XB", secret).replace("-", "").length)
    }

    @Test
    fun `the code avoids letters that are misread`() {
        val code = Licence.codeFor("7K4M-92XB", secret).replace("-", "")
        assertEquals(10, code.length)
        assertEquals("", code.filter { it in "ILOU" })
    }
}
