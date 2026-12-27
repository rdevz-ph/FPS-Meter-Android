package perfettolab

import java.math.BigInteger

// BigInteger.longValueExact() and intValueExact() require Android API 31.
internal fun BigInteger.toLongExact(): Long {
    if (bitLength() > 63) throw ArithmeticException("Integer does not fit in a Long")
    return toLong()
}

internal fun BigInteger.toIntExact(): Int {
    if (bitLength() > 31) throw ArithmeticException("Integer does not fit in an Int")
    return toInt()
}
