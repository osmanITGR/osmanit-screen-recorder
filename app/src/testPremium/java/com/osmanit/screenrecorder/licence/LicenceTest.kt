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

    @Test
    fun `the code avoids letters that are misread`() {
        val code = Licence.codeFor("7K4M-92XB", secret).replace("-", "")
        assertEquals(10, code.length)
        assertEquals("", code.filter { it in "ILOU" })
    }
}
