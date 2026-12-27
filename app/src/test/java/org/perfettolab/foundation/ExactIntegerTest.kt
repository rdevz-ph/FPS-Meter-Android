package org.perfettolab.foundation

import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import perfettolab.toIntExact
import perfettolab.toLongExact

class ExactIntegerTest {
    @Test fun preservesSignedBoundsAndRejectsOverflow() {
        for (v in listOf(Long.MIN_VALUE, Long.MAX_VALUE, 0L, 9007199254740993L)) {
            assertEquals(v, BigInteger.valueOf(v).toLongExact())
        }
        for (v in listOf(Int.MIN_VALUE, Int.MAX_VALUE, 0)) {
            assertEquals(v, BigInteger.valueOf(v.toLong()).toIntExact())
        }
        for (shift in listOf(31, 63)) {
            val above = BigInteger.ONE.shiftLeft(shift)
            val below = above.negate().subtract(BigInteger.ONE)
            for (value in listOf(above, below)) {
                assertThrows(ArithmeticException::class.java) {
                    if (shift == 31) value.toIntExact() else value.toLongExact()
                }
            }
        }
    }
}
