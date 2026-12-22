package com.example.ui.apps

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

data class CalcHistoryItem(
    val id: Long,
    val expression: String,
    val result: String
)

enum class CalculatorMode(val label: String) {
    STANDARD("Standard"),
    SCIENTIFIC("Scientific"),
    PROGRAMMER("Programmer"),
    CONVERTER("Converter")
}

enum class ProgrammerBase(val label: String, val radix: Int) {
    HEX("HEX", 16),
    DEC("DEC", 10),
    OCT("OCT", 8),
    BIN("BIN", 2)
}

enum class UnitCategory(val label: String) {
    LENGTH("Length"),
    MASS("Mass"),
    TEMP("Temp"),
    DATA("Data"),
    TIME("Time"),
    SPEED("Speed"),
    AREA("Area")
}

data class UnitDef(
    val id: String,
    val symbol: String,
    val label: String,
    val factorToBase: Double // ignored for Temperature
)

object CalculatorEngine {

    private val usSymbols = DecimalFormatSymbols(Locale.US)

    /**
     * Formats floating-point results cleanly:
     * - Eliminates IEEE-754 rounding noise via 12-digit BigDecimal rounding
     * - Automatically switches to scientific notation for very large (>= 1e12) or tiny (< 1e-6) values
     *   so the display never overflows into 20+ overlapping digits.
     */
    fun formatResult(value: Double, groupThousands: Boolean = true): String {
        if (value.isNaN() || value.isInfinite()) return "Error"
        val cleanVal = if (abs(value) < 1e-14) 0.0 else value
        if (cleanVal == 0.0) return "0"

        val mag = abs(cleanVal)
        if (mag >= 1e12 || mag < 1e-6) {
            val sci = DecimalFormat("0.######E0", usSymbols).format(cleanVal)
            return sci.replace("E", "e")
        }

        val bd = runCatching {
            BigDecimal(cleanVal).round(MathContext(12, RoundingMode.HALF_UP)).stripTrailingZeros()
        }.getOrNull() ?: return cleanVal.toString()

        val plain = bd.toPlainString()
        if (!groupThousands) return plain

        val isNeg = plain.startsWith("-")
        val body = if (isNeg) plain.substring(1) else plain
        val dotIdx = body.indexOf('.')
        val intPart = if (dotIdx >= 0) body.substring(0, dotIdx) else body
        val fracPart = if (dotIdx >= 0) body.substring(dotIdx) else ""

        val grouped = buildString {
            val len = intPart.length
            for (i in 0 until len) {
                if (i > 0 && (len - i) % 3 == 0) append(',')
                append(intPart[i])
            }
        }
        return (if (isNeg) "-" else "") + grouped + fracPart
    }

    /**
     * Evaluates a mathematical expression supporting operator precedence, parentheses,
     * implicit multiplication (2π, 3(4+5), 2sin(30)), scientific functions, factorial, and modulo.
     */
    fun evaluateExpression(rawExpr: String, angleInDegrees: Boolean = true): Result<Double> = runCatching {
        val normalized = prepareExpression(rawExpr)
        if (normalized.isEmpty()) return@runCatching 0.0
        val parser = Parser(normalized, angleInDegrees)
        val value = parser.parseExpression()
        if (parser.pos < parser.input.length) {
            error("Unexpected '${parser.input[parser.pos]}'")
        }
        if (value.isNaN() || value.isInfinite()) error("Math Error")
        value
    }

    private fun prepareExpression(raw: String): String {
        var s = raw
            .replace(",", "")
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace("√", "sqrt")
            .replace("∛", "cbrt")
            .replace(" ", "")

        // Auto-close unmatched opening parentheses so live preview works cleanly while typing
        val opens = s.count { it == '(' }
        val closes = s.count { it == ')' }
        if (opens > closes) {
            s += ")".repeat(opens - closes)
        }
        return s
    }

    private class Parser(val input: String, val deg: Boolean) {
        var pos = 0

        fun parseExpression(): Double {
            var x = parseTerm()
            while (pos < input.length) {
                when (input[pos]) {
                    '+' -> { pos++; x += parseTerm() }
                    '-' -> { pos++; x -= parseTerm() }
                    else -> break
                }
            }
            return x
        }

        private fun parseTerm(): Double {
            var x = parsePower()
            while (pos < input.length) {
                when {
                    input[pos] == '*' -> { pos++; x *= parsePower() }
                    input[pos] == '/' -> {
                        pos++
                        val d = parsePower()
                        if (d == 0.0) error("Division by zero")
                        x /= d
                    }
                    input.startsWith("mod", pos) -> {
                        pos += 3
                        val d = parsePower()
                        if (d == 0.0) error("Division by zero")
                        x %= d
                    }
                    // Implicit multiplication: e.g. 2(3+4), 2π, 2sin(30), (1+2)(3+4)
                    isImplicitMulStart() -> {
                        x *= parsePower()
                    }
                    else -> break
                }
            }
            return x
        }

        private fun isImplicitMulStart(): Boolean {
            if (pos >= input.length) return false
            val c = input[pos]
            if (c == '(' || c == 'π') return true
            if (c.isLetter() && !input.startsWith("mod", pos) && !input.startsWith("e+", pos, true) && !input.startsWith("e-", pos, true)) {
                return true
            }
            return false
        }

        private fun parsePower(): Double {
            var base = parseUnary()
            if (pos < input.length && input[pos] == '^') {
                pos++
                val exponent = parsePower() // right-associative
                base = base.pow(exponent)
            }
            return base
        }

        private fun parseUnary(): Double {
            if (pos < input.length) {
                if (input[pos] == '+') { pos++; return parseUnary() }
                if (input[pos] == '-') { pos++; return -parseUnary() }
            }
            return parsePostfix()
        }

        private fun parsePostfix(): Double {
            var x = parsePrimary()
            while (pos < input.length) {
                when (input[pos]) {
                    '!' -> {
                        pos++
                        x = factorial(x)
                    }
                    '%' -> {
                        pos++
                        x /= 100.0
                    }
                    else -> break
                }
            }
            return x
        }

        private fun parsePrimary(): Double {
            if (pos >= input.length) error("Incomplete expression")
            val ch = input[pos]

            // Parentheses
            if (ch == '(') {
                pos++
                val v = parseExpression()
                if (pos < input.length && input[pos] == ')') pos++
                return v
            }

            // Pi constant
            if (ch == 'π') {
                pos++
                return Math.PI
            }

            // Number literal (supports scientific notation like 1.5e-4 or 8.86e20)
            if (ch.isDigit() || ch == '.') {
                val start = pos
                while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
                if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                    val save = pos
                    pos++
                    if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                    if (pos < input.length && input[pos].isDigit()) {
                        while (pos < input.length && input[pos].isDigit()) pos++
                    } else {
                        pos = save // 'e' was Euler's constant, not scientific exponent
                    }
                }
                return input.substring(start, pos).toDoubleOrNull()
                    ?: error("Invalid number")
            }

            // Identifiers (constants & functions)
            if (ch.isLetter()) {
                val start = pos
                while (pos < input.length && (input[pos].isLetterOrDigit())) pos++
                val name = input.substring(start, pos).lowercase(Locale.US)
                if (name == "e") return Math.E
                if (name == "pi") return Math.PI

                // Function call: parse parenthesized argument or unary argument
                val arg = if (pos < input.length && input[pos] == '(') {
                    pos++
                    val inner = parseExpression()
                    if (pos < input.length && input[pos] == ')') pos++
                    inner
                } else {
                    parseUnary()
                }
                return applyFunction(name, arg)
            }

            error("Unexpected character '$ch'")
        }

        private fun applyFunction(name: String, arg: Double): Double {
            val rad = if (deg) Math.toRadians(arg) else arg
            return when (name) {
                "sin" -> sin(rad)
                "cos" -> cos(rad)
                "tan" -> {
                    if (deg && abs((arg % 180.0) - 90.0) < 1e-9) error("Undefined")
                    tan(rad)
                }
                "asin" -> {
                    val r = asin(arg)
                    if (deg) Math.toDegrees(r) else r
                }
                "acos" -> {
                    val r = acos(arg)
                    if (deg) Math.toDegrees(r) else r
                }
                "atan" -> {
                    val r = atan(arg)
                    if (deg) Math.toDegrees(r) else r
                }
                "sinh" -> sinh(arg)
                "cosh" -> cosh(arg)
                "tanh" -> tanh(arg)
                "ln" -> if (arg <= 0.0) error("Domain error") else ln(arg)
                "log", "log10" -> if (arg <= 0.0) error("Domain error") else log10(arg)
                "log2" -> if (arg <= 0.0) error("Domain error") else log2(arg)
                "sqrt" -> if (arg < 0.0) error("Domain error") else sqrt(arg)
                "cbrt" -> cbrt(arg)
                "abs" -> abs(arg)
                "exp" -> exp(arg)
                else -> error("Unknown function '$name'")
            }
        }

        private fun factorial(n: Double): Double {
            if (n < 0.0 || n > 170.0 || n != kotlin.math.floor(n)) error("Factorial domain error")
            var acc = 1.0
            for (i in 2..n.toInt()) acc *= i
            return acc
        }
    }

    // =========================================================================
    // Programmer Mode (HEX / DEC / OCT / BIN + 64-bit Bitwise Ops)
    // =========================================================================

    fun formatInBase(value: Long, base: ProgrammerBase): String {
        return when (base) {
            ProgrammerBase.HEX -> java.lang.Long.toUnsignedString(value, 16).uppercase(Locale.US)
            ProgrammerBase.DEC -> value.toString()
            ProgrammerBase.OCT -> java.lang.Long.toUnsignedString(value, 8)
            ProgrammerBase.BIN -> {
                val raw = java.lang.Long.toUnsignedString(value, 2)
                raw.reversed().chunked(4).joinToString(" ").reversed()
            }
        }
    }

    fun parseFromBase(text: String, base: ProgrammerBase): Long? {
        val clean = text.replace(" ", "").trim()
        if (clean.isEmpty() || clean == "-") return 0L
        return runCatching {
            if (base == ProgrammerBase.DEC) clean.toLong()
            else java.lang.Long.parseUnsignedLong(clean, base.radix)
        }.getOrNull()
    }

    fun applyBitwiseOp(op: String, a: Long, b: Long): Long = when (op) {
        "+" -> a + b
        "-" -> a - b
        "×" -> a * b
        "÷" -> if (b == 0L) 0L else a / b
        "AND" -> a and b
        "OR" -> a or b
        "XOR" -> a xor b
        "<<" -> a shl (b.toInt().coerceIn(0, 63))
        ">>" -> a shr (b.toInt().coerceIn(0, 63))
        else -> b
    }

    // =========================================================================
    // Unit Converter Engine
    // =========================================================================

    fun unitsFor(category: UnitCategory): List<UnitDef> = when (category) {
        UnitCategory.LENGTH -> listOf(
            UnitDef("m", "m", "Meters", 1.0),
            UnitDef("km", "km", "Kilometers", 1000.0),
            UnitDef("cm", "cm", "Centimeters", 0.01),
            UnitDef("mm", "mm", "Millimeters", 0.001),
            UnitDef("mi", "mi", "Miles", 1609.344),
            UnitDef("ft", "ft", "Feet", 0.3048),
            UnitDef("in", "in", "Inches", 0.0254)
        )
        UnitCategory.MASS -> listOf(
            UnitDef("kg", "kg", "Kilograms", 1.0),
            UnitDef("g", "g", "Grams", 0.001),
            UnitDef("mg", "mg", "Milligrams", 1e-6),
            UnitDef("lb", "lb", "Pounds", 0.45359237),
            UnitDef("oz", "oz", "Ounces", 0.028349523125),
            UnitDef("t", "t", "Metric Tons", 1000.0)
        )
        UnitCategory.TEMP -> listOf(
            UnitDef("c", "°C", "Celsius", 1.0),
            UnitDef("f", "°F", "Fahrenheit", 1.0),
            UnitDef("k", "K", "Kelvin", 1.0)
        )
        UnitCategory.DATA -> listOf(
            UnitDef("b", "B", "Bytes", 1.0),
            UnitDef("kb", "KB", "Kilobytes (10³)", 1_000.0),
            UnitDef("mb", "MB", "Megabytes (10⁶)", 1_000_000.0),
            UnitDef("gb", "GB", "Gigabytes (10⁹)", 1_000_000_000.0),
            UnitDef("tb", "TB", "Terabytes (10¹²)", 1_000_000_000_000.0),
            UnitDef("kib", "KiB", "Kibibytes (2¹⁰)", 1024.0),
            UnitDef("mib", "MiB", "Mebibytes (2²⁰)", 1024.0 * 1024.0),
            UnitDef("gib", "GiB", "Gibibytes (2³⁰)", 1024.0 * 1024.0 * 1024.0)
        )
        UnitCategory.TIME -> listOf(
            UnitDef("s", "s", "Seconds", 1.0),
            UnitDef("ms", "ms", "Milliseconds", 0.001),
            UnitDef("min", "min", "Minutes", 60.0),
            UnitDef("hr", "hr", "Hours", 3600.0),
            UnitDef("day", "d", "Days", 86400.0),
            UnitDef("wk", "wk", "Weeks", 604800.0)
        )
        UnitCategory.SPEED -> listOf(
            UnitDef("mps", "m/s", "Meters/sec", 1.0),
            UnitDef("kph", "km/h", "Km/hour", 1.0 / 3.6),
            UnitDef("mph", "mph", "Miles/hour", 0.44704),
            UnitDef("kn", "kn", "Knots", 0.5144444444)
        )
        UnitCategory.AREA -> listOf(
            UnitDef("m2", "m²", "Square Meters", 1.0),
            UnitDef("km2", "km²", "Sq Kilometers", 1_000_000.0),
            UnitDef("ft2", "ft²", "Square Feet", 0.09290304),
            UnitDef("ac", "ac", "Acres", 4046.8564224),
            UnitDef("ha", "ha", "Hectares", 10_000.0)
        )
    }

    fun convertUnit(value: Double, category: UnitCategory, from: UnitDef, to: UnitDef): Double {
        if (from.id == to.id) return value
        if (category == UnitCategory.TEMP) {
            val celsius = when (from.id) {
                "f" -> (value - 32.0) * 5.0 / 9.0
                "k" -> value - 273.15
                else -> value
            }
            return when (to.id) {
                "f" -> celsius * 9.0 / 5.0 + 32.0
                "k" -> celsius + 273.15
                else -> celsius
            }
        }
        val inBase = value * from.factorToBase
        return inBase / to.factorToBase
    }
}
