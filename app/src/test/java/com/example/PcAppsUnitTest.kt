package com.example

import com.example.desktop.DesktopSettings
import com.example.desktop.DesktopUiState
import com.example.desktop.LinuxAppId
import com.example.linux.SystemTelemetry
import com.example.ui.apps.CellNumberFormat
import com.example.ui.apps.CellStyle
import com.example.ui.apps.SheetData
import com.example.ui.apps.SpreadsheetEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcAppsUnitTest {

    @Test
    fun defaultBrowserIsGoogleAndTaskbarIsTransparent() {
        val state = DesktopUiState(
            telemetry = SystemTelemetry(
                architecture = "arm64-v8a",
                deviceModel = "Realme GT 7",
                androidVersion = "Android 17"
            )
        )
        assertEquals("https://www.google.com", state.browserUrl)
        assertEquals(0.0f, DesktopSettings().dockOpacity, 0.0001f)
    }

    @Test
    fun builtInPcSuiteHasSixteenUniqueAppsWithNoDuplicates() {
        val apps = LinuxAppId.entries
        assertEquals(16, apps.size)
        val distinctNames = apps.map { it.displayName.lowercase() }.toSet()
        assertEquals(apps.size, distinctNames.size)
        assertTrue(LinuxAppId.NOTES in apps)
        assertTrue(LinuxAppId.CALENDAR in apps)
        assertTrue(LinuxAppId.SPREADSHEET in apps)
        assertTrue(LinuxAppId.MEDIA_PLAYER in apps)
        assertTrue(LinuxAppId.PAINT in apps)
        assertTrue(LinuxAppId.NETWORK_TOOLS in apps)
    }

    @Test
    fun spreadsheetStartsCompletelyBlankWithFull26x100Bounds() {
        val blank = SheetData("Sheet1")
        assertTrue(blank.cells.isEmpty())
        assertTrue(blank.styles.isEmpty())
        assertEquals("", SpreadsheetEngine.evaluateDisplay("A1", blank.cells))
        assertEquals(26, SpreadsheetEngine.MAX_COLS)
        assertEquals(100, SpreadsheetEngine.MAX_ROWS)
        assertEquals(99 to 25, SpreadsheetEngine.parseCellId("Z100"))
    }

    @Test
    fun spreadsheetEngineEvaluatesExcelFormulasCrossSheetAndErrors() {
        val sheet1 = mutableMapOf(
            "A1" to "10",
            "A2" to "25",
            "A3" to "40",
            "B1" to "=SUM(A1:A3)",
            "B2" to "=AVERAGE(A1:A3)",
            "B3" to "=MIN(A1:A3)",
            "B4" to "=MAX(A1:A3)",
            "B5" to "=COUNT(A1:A3)",
            "C1" to "=IF(B1>50, \"Pass\", \"Fail\")",
            "C2" to "=IFERROR(A1/0, 99)",
            "C3" to "=SUMIF(A1:A3, \">15\")",
            "C4" to "=COUNTIF(A1:A3, \">=25\")",
            "C5" to "=ROUND(3.14159, 2)",
            "D1" to "=CONCAT(\"Row: \", B1)",
            "D2" to "=\"Total=\" & B1",
            "D3" to "=Sheet2!A1*2",
            "E1" to "=A1/0",
            "F1" to "=F2+1",
            "F2" to "=F1+1"
        )
        val sheet2 = mapOf("A1" to "15")
        val allSheets = mapOf("Sheet1" to sheet1, "Sheet2" to sheet2)

        assertEquals("75", SpreadsheetEngine.evaluateDisplay("B1", sheet1, allSheets = allSheets))
        assertEquals("25", SpreadsheetEngine.evaluateDisplay("B2", sheet1, allSheets = allSheets))
        assertEquals("10", SpreadsheetEngine.evaluateDisplay("B3", sheet1, allSheets = allSheets))
        assertEquals("40", SpreadsheetEngine.evaluateDisplay("B4", sheet1, allSheets = allSheets))
        assertEquals("3", SpreadsheetEngine.evaluateDisplay("B5", sheet1, allSheets = allSheets))
        assertEquals("Pass", SpreadsheetEngine.evaluateDisplay("C1", sheet1, allSheets = allSheets))
        assertEquals("99", SpreadsheetEngine.evaluateDisplay("C2", sheet1, allSheets = allSheets))
        assertEquals("65", SpreadsheetEngine.evaluateDisplay("C3", sheet1, allSheets = allSheets))
        assertEquals("2", SpreadsheetEngine.evaluateDisplay("C4", sheet1, allSheets = allSheets))
        assertEquals("3.14", SpreadsheetEngine.evaluateDisplay("C5", sheet1, allSheets = allSheets))
        assertEquals("Row: 75", SpreadsheetEngine.evaluateDisplay("D1", sheet1, allSheets = allSheets))
        assertEquals("Total=75", SpreadsheetEngine.evaluateDisplay("D2", sheet1, allSheets = allSheets))
        assertEquals("30", SpreadsheetEngine.evaluateDisplay("D3", sheet1, allSheets = allSheets))
        assertEquals("#DIV/0!", SpreadsheetEngine.evaluateDisplay("E1", sheet1, allSheets = allSheets))
        assertEquals("#CYCLE!", SpreadsheetEngine.evaluateDisplay("F1", sheet1, allSheets = allSheets))

        assertEquals(
            "$75.00",
            SpreadsheetEngine.evaluateDisplay(
                "B1",
                sheet1,
                style = CellStyle(numberFormat = CellNumberFormat.CURRENCY),
                allSheets = allSheets
            )
        )
        assertEquals(
            "25.0%",
            SpreadsheetEngine.evaluateDisplay(
                "A1",
                mapOf("A1" to "0.25"),
                style = CellStyle(numberFormat = CellNumberFormat.PERCENT)
            )
        )
    }

    @Test
    fun spreadsheetStructuralOpsAutoSumAndSortingWork() {
        val base = SheetData(
            name = "Sheet1",
            cells = mapOf(
                "A1" to "Item", "B1" to "Score",
                "A2" to "Beta", "B2" to "30",
                "A3" to "Alpha", "B3" to "10",
                "A4" to "Gamma", "B4" to "20"
            ),
            frozenHeaderRow = true
        )

        // AutoSum below B2:B4 should detect B2:B4
        assertEquals("=SUM(B2:B4)", SpreadsheetEngine.buildAutoSumFormula("B5", base.cells))

        // Sort by column B ascending preserves frozen header row 1
        val sortedAsc = SpreadsheetEngine.sortByColumn(base, colIndex = 1, ascending = true)
        assertEquals("Item", sortedAsc.cells["A1"])
        assertEquals("Alpha", sortedAsc.cells["A2"])
        assertEquals("10", sortedAsc.cells["B2"])
        assertEquals("Gamma", sortedAsc.cells["A3"])
        assertEquals("Beta", sortedAsc.cells["A4"])

        // Insert & delete row
        val insertedRow = SpreadsheetEngine.insertRow(sortedAsc, atRow = 1)
        assertNull(insertedRow.cells["A2"])
        assertEquals("Alpha", insertedRow.cells["A3"])
        val deletedRow = SpreadsheetEngine.deleteRow(insertedRow, atRow = 1)
        assertEquals("Alpha", deletedRow.cells["A2"])

        // Insert & delete column
        val insertedCol = SpreadsheetEngine.insertColumn(deletedRow, atCol = 1)
        assertNull(insertedCol.cells["B1"])
        assertEquals("Score", insertedCol.cells["C1"])
        val deletedCol = SpreadsheetEngine.deleteColumn(insertedCol, atCol = 1)
        assertEquals("Score", deletedCol.cells["B1"])
    }

    @Test
    fun spreadsheetCsvRoundTripPreservesCellsAndQuotes() {
        val original = mapOf(
            "A1" to "Product, Inc.",
            "B1" to "100",
            "C1" to "=B1*2"
        )
        val csv = SpreadsheetEngine.toCsv(original, rows = 2, cols = 3)
        val parsed = SpreadsheetEngine.fromCsv(csv)
        assertEquals("Product, Inc.", parsed["A1"])
        assertEquals("100", parsed["B1"])
        assertEquals("=B1*2", parsed["C1"])
    }

    @Test
    fun paintExportSizeScalesHighDpiCanvasPreservingAspectRatio() {
        val (w1, h1) = com.example.ui.apps.PaintExportEngine.computeExportSize(1080, 1920)
        assertEquals(1080, w1)
        assertEquals(1920, h1)

        val (w2, h2) = com.example.ui.apps.PaintExportEngine.computeExportSize(1264, 2528, maxDim = 2048)
        assertEquals(1024, w2)
        assertEquals(2048, h2)
    }
}
