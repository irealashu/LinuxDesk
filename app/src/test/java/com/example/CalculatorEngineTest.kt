package com.example

import com.example.ui.apps.CalculatorEngine
import com.example.ui.apps.ProgrammerBase
import com.example.ui.apps.UnitCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorEngineTest {

    @Test
    fun evaluatesOperatorPrecedenceAndParentheses() {
        val r1 = CalculatorEngine.evaluateExpression("2+3×4").getOrThrow()
        assertEquals(14.0, r1, 1e-9)

        val r2 = CalculatorEngine.evaluateExpression("(2+3)×4").getOrThrow()
        assertEquals(20.0, r2, 1e-9)

        val r3 = CalculatorEngine.evaluateExpression("3(4+5)").getOrThrow()
        assertEquals(27.0, r3, 1e-9)
    }

    @Test
    fun evaluatesScientificFunctionsAndFactorial() {
        val sin30 = CalculatorEngine.evaluateExpression("sin(30)", angleInDegrees = true).getOrThrow()
        assertEquals(0.5, sin30, 1e-9)

        val fact5 = CalculatorEngine.evaluateExpression("5!").getOrThrow()
        assertEquals(120.0, fact5, 1e-9)

        val pow = CalculatorEngine.evaluateExpression("2^10").getOrThrow()
        assertEquals(1024.0, pow, 1e-9)

        val root = CalculatorEngine.evaluateExpression("√(144)").getOrThrow()
        assertEquals(12.0, root, 1e-9)
    }

    @Test
    fun formatsHugeNumbersInScientificNotationWithoutOverflow() {
        val huge = 984770902183611300000.0 * 9.0
        val formatted = CalculatorEngine.formatResult(huge)
        assertTrue("Expected scientific notation for huge number, got: $formatted", formatted.contains("e"))
        assertTrue("Formatted length should stay compact, got: $formatted", formatted.length <= 16)
    }

    @Test
    fun cleansFloatingPointPrecisionArtifacts() {
        val sum = CalculatorEngine.evaluateExpression("0.1+0.2").getOrThrow()
        assertEquals("0.3", CalculatorEngine.formatResult(sum))
    }

    @Test
    fun programmerBaseFormattingAndBitwiseOps() {
        assertEquals("FF", CalculatorEngine.formatInBase(255L, ProgrammerBase.HEX))
        assertEquals("377", CalculatorEngine.formatInBase(255L, ProgrammerBase.OCT))
        assertEquals("1111 1111", CalculatorEngine.formatInBase(255L, ProgrammerBase.BIN))
        assertEquals(0L, CalculatorEngine.applyBitwiseOp("AND", 0xF0L, 0x0FL))
        assertEquals(0xFFL, CalculatorEngine.applyBitwiseOp("OR", 0xF0L, 0x0FL))
        assertEquals(16L, CalculatorEngine.applyBitwiseOp("<<", 4L, 2L))
    }

    @Test
    fun unitConversionsAreAccurate() {
        val tempUnits = CalculatorEngine.unitsFor(UnitCategory.TEMP)
        val boilingF = CalculatorEngine.convertUnit(100.0, UnitCategory.TEMP, tempUnits[0], tempUnits[1])
        assertEquals(212.0, boilingF, 1e-6)

        val dataUnits = CalculatorEngine.unitsFor(UnitCategory.DATA)
        val gib = dataUnits.first { it.id == "gib" }
        val mib = dataUnits.first { it.id == "mib" }
        val gibToMib = CalculatorEngine.convertUnit(1.0, UnitCategory.DATA, gib, mib)
        assertEquals(1024.0, gibToMib, 1e-6)

        val lengthUnits = CalculatorEngine.unitsFor(UnitCategory.LENGTH)
        val km = lengthUnits.first { it.id == "km" }
        val m = lengthUnits.first { it.id == "m" }
        val kmToM = CalculatorEngine.convertUnit(1.0, UnitCategory.LENGTH, km, m)
        assertEquals(1000.0, kmToM, 1e-6)
    }
}
