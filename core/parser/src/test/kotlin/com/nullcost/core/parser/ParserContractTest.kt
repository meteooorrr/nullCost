package com.nullcost.core.parser

import com.nullcost.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParserContractTest {
    @Test
    fun parsesValidIntegerYuanToExactCents() {
        val parsed = ParserHealthCheck.parseIntegerYuan(" 35 ")
        assertEquals(Money(3500L), parsed?.amount)
    }

    @Test
    fun returnsNullForNonNumericInput() {
        assertNull(ParserHealthCheck.parseIntegerYuan("abc"))
    }
}
