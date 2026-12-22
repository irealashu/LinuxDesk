package com.example.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.linux.LinuxFilesystem
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private data class CalendarEventItem(
    val id: Long,
    val dateKey: String,
    val timeLabel: String,
    val title: String
)

private fun eventsStoreFile(filesystem: LinuxFilesystem): File {
    val configDir = File(filesystem.homeDir, ".config")
    if (!configDir.exists()) configDir.mkdirs()
    return File(configDir, "linuxdesk_events.json")
}

private fun loadEvents(file: File): List<CalendarEventItem> {
    if (!file.exists()) return emptyList()
    return runCatching {
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            CalendarEventItem(
                id = obj.optLong("id", i.toLong()),
                dateKey = obj.optString("dateKey"),
                timeLabel = obj.optString("timeLabel", "09:00"),
                title = obj.optString("title")
            )
        }
    }.getOrDefault(emptyList())
}

private fun saveEvents(file: File, events: List<CalendarEventItem>) {
    val arr = JSONArray()
    events.forEach { ev ->
        arr.put(
            JSONObject().apply {
                put("id", ev.id)
                put("dateKey", ev.dateKey)
                put("timeLabel", ev.timeLabel)
                put("title", ev.title)
            }
        )
    }
    runCatching { file.writeText(arr.toString(2)) }
}

private fun formatDateKey(year: Int, monthZeroBased: Int, day: Int): String =
    String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, day)

@Composable
fun CalendarClockApp(
    filesystem: LinuxFilesystem,
    use24HourClock: Boolean,
    onTimerFinished: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "Calendar" to Icons.Rounded.CalendarMonth,
        "World Clock" to Icons.Rounded.Public,
        "Timer & Stopwatch" to Icons.Rounded.Timer
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("calendar_clock_app")
    ) {
        TabRow(selectedTabIndex = activeTab, containerColor = MaterialTheme.colorScheme.surface) {
            tabs.forEachIndexed { idx, (label, icon) ->
                Tab(
                    selected = activeTab == idx,
                    onClick = { activeTab = idx },
                    text = { Text(label, maxLines = 1, fontSize = 12.sp) },
                    icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }
        }

        when (activeTab) {
            0 -> CalendarTab(filesystem = filesystem, modifier = Modifier.weight(1f))
            1 -> WorldClockTab(use24HourClock = use24HourClock, modifier = Modifier.weight(1f))
            else -> TimerStopwatchTab(onTimerFinished = onTimerFinished, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CalendarTab(filesystem: LinuxFilesystem, modifier: Modifier = Modifier) {
    val storeFile = remember(filesystem) { eventsStoreFile(filesystem) }
    val today = remember { Calendar.getInstance() }
    var displayYear by remember { mutableIntStateOf(today.get(Calendar.YEAR)) }
    var displayMonth by remember { mutableIntStateOf(today.get(Calendar.MONTH)) }
    var selectedDateKey by remember {
        mutableStateOf(formatDateKey(today.get(Calendar.YEAR), today.get(Calendar.MONTH), today.get(Calendar.DAY_OF_MONTH)))
    }
    var events by remember { mutableStateOf(loadEvents(storeFile)) }
    var showAddDialog by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newTime by remember { mutableStateOf("09:00") }

    val accent = MaterialTheme.colorScheme.primary
    val todayKey = formatDateKey(today.get(Calendar.YEAR), today.get(Calendar.MONTH), today.get(Calendar.DAY_OF_MONTH))

    val monthCal = remember(displayYear, displayMonth) {
        Calendar.getInstance().apply {
            set(Calendar.YEAR, displayYear)
            set(Calendar.MONTH, displayMonth)
            set(Calendar.DAY_OF_MONTH, 1)
        }
    }
    val monthHeader = remember(displayYear, displayMonth) {
        SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(monthCal.time)
    }
    val daysInMonth = monthCal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val leadingBlanks = (monthCal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY).coerceIn(0, 6)
    val dayCells = remember(displayYear, displayMonth) {
        List(leadingBlanks) { 0 } + (1..daysInMonth).toList()
    }
    val eventDates = remember(events) { events.map { it.dateKey }.toSet() }
    val selectedEvents = remember(events, selectedDateKey) {
        events.filter { it.dateKey == selectedDateKey }.sortedBy { it.timeLabel }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (displayMonth == 0) {
                        displayMonth = 11; displayYear -= 1
                    } else displayMonth -= 1
                }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous Month")
                }
                Text(monthHeader, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = {
                    if (displayMonth == 11) {
                        displayMonth = 0; displayYear += 1
                    } else displayMonth += 1
                }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next Month")
                }
            }
            OutlinedButton(
                onClick = {
                    displayYear = today.get(Calendar.YEAR)
                    displayMonth = today.get(Calendar.MONTH)
                    selectedDateKey = todayKey
                },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("Today", fontSize = 12.sp)
            }
        }

        // Weekday headers
        Row(modifier = Modifier.fillMaxWidth()) {
            listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").forEach { wd ->
                Text(
                    text = wd,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Month grid
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            dayCells.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (col in 0 until 7) {
                        val day = week.getOrNull(col) ?: 0
                        if (day == 0) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            val key = formatDateKey(displayYear, displayMonth, day)
                            val isSelected = key == selectedDateKey
                            val isToday = key == todayKey
                            val hasEvents = key in eventDates
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1.1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            isSelected -> accent
                                            isToday -> accent.copy(alpha = 0.16f)
                                            else -> MaterialTheme.colorScheme.surface
                                        }
                                    )
                                    .border(
                                        width = if (isToday && !isSelected) 1.dp else 0.5.dp,
                                        color = if (isToday) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { selectedDateKey = key },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "$day",
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                                if (hasEvents) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) MaterialTheme.colorScheme.onPrimary else accent)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Schedule • $selectedDateKey", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Button(
                onClick = { showAddDialog = true },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("calendar_add_event_btn")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Event", fontSize = 12.sp)
            }
        }

        if (selectedEvents.isEmpty()) {
            Text(
                text = "No events scheduled for $selectedDateKey.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            selectedEvents.forEach { ev ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(ev.timeLabel, fontFamily = MonoFontFamily, fontSize = 12.sp, color = accent, fontWeight = FontWeight.Bold)
                    Text(ev.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = {
                        val updated = events.filterNot { it.id == ev.id }
                        events = updated
                        saveEvents(storeFile, updated)
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Event", tint = Color(0xFFEF5350), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("New Event ($selectedDateKey)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Event title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newTime,
                        onValueChange = { newTime = it },
                        label = { Text("Time (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newTitle.isNotBlank()) {
                        val updated = events + CalendarEventItem(
                            id = System.currentTimeMillis(),
                            dateKey = selectedDateKey,
                            timeLabel = newTime.trim().ifBlank { "09:00" },
                            title = newTitle.trim()
                        )
                        events = updated
                        saveEvents(storeFile, updated)
                    }
                    newTitle = ""
                    showAddDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun WorldClockTab(use24HourClock: Boolean, modifier: Modifier = Modifier) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val zones = remember {
        listOf(
            "Local (${TimeZone.getDefault().id})" to TimeZone.getDefault().id,
            "UTC / GMT" to "UTC",
            "New York" to "America/New_York",
            "London" to "Europe/London",
            "Berlin" to "Europe/Berlin",
            "New Delhi" to "Asia/Kolkata",
            "Tokyo" to "Asia/Tokyo",
            "Sydney" to "Australia/Sydney"
        )
    }
    val timePattern = if (use24HourClock) "HH:mm:ss" else "hh:mm:ss a"
    val accent = MaterialTheme.colorScheme.primary

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(zones) { (city, tzId) ->
            val tz = remember(tzId) { TimeZone.getTimeZone(tzId) }
            val timeFmt = remember(tzId, timePattern) {
                SimpleDateFormat(timePattern, Locale.getDefault()).apply { timeZone = tz }
            }
            val dateFmt = remember(tzId) {
                SimpleDateFormat("EEE, MMM d", Locale.getDefault()).apply { timeZone = tz }
            }
            val offsetHrs = tz.getOffset(nowMs) / 3600000.0
            val offsetText = String.format(Locale.US, "UTC%+.1f", offsetHrs).removeSuffix(".0")

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(city, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "${dateFmt.format(Date(nowMs))} • $offsetText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = timeFmt.format(Date(nowMs)),
                    fontFamily = MonoFontFamily,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
        }
    }
}

@Composable
private fun TimerStopwatchTab(
    onTimerFinished: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary

    // Stopwatch state
    var swRunning by remember { mutableStateOf(false) }
    var swElapsedMs by remember { mutableLongStateOf(0L) }
    val laps = remember { mutableStateListOf<String>() }

    LaunchedEffect(swRunning) {
        var last = System.currentTimeMillis()
        while (swRunning) {
            delay(50L)
            val now = System.currentTimeMillis()
            swElapsedMs += (now - last)
            last = now
        }
    }

    // Countdown / Pomodoro timer state
    var timerTotalSec by remember { mutableIntStateOf(25 * 60) }
    var timerRemainingSec by remember { mutableIntStateOf(25 * 60) }
    var timerRunning by remember { mutableStateOf(false) }

    LaunchedEffect(timerRunning) {
        while (timerRunning && timerRemainingSec > 0) {
            delay(1000L)
            timerRemainingSec = (timerRemainingSec - 1).coerceAtLeast(0)
            if (timerRemainingSec == 0) {
                timerRunning = false
                onTimerFinished("Countdown timer finished!")
            }
        }
    }

    fun formatSw(ms: Long): String {
        val mins = (ms / 60000L) % 60
        val secs = (ms / 1000L) % 60
        val centis = (ms % 1000L) / 10
        return String.format(Locale.US, "%02d:%02d.%02d", mins, secs, centis)
    }

    fun formatSec(total: Int): String {
        val m = total / 60
        val s = total % 60
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Focus / Pomodoro Countdown Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Focus & Pomodoro Timer", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                text = formatSec(timerRemainingSec),
                fontFamily = MonoFontFamily,
                fontSize = 38.sp,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            LinearProgressIndicator(
                progress = { if (timerTotalSec > 0) timerRemainingSec.toFloat() / timerTotalSec else 0f },
                color = accent,
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 5, 15, 25).forEach { mins ->
                    FilterChip(
                        selected = timerTotalSec == mins * 60 && !timerRunning,
                        onClick = {
                            timerRunning = false
                            timerTotalSec = mins * 60
                            timerRemainingSec = mins * 60
                        },
                        label = { Text("${mins}m", fontSize = 11.sp) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        if (timerRemainingSec == 0) timerRemainingSec = timerTotalSec
                        timerRunning = !timerRunning
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(if (timerRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (timerRunning) "Pause" else "Start")
                }
                OutlinedButton(
                    onClick = {
                        timerRunning = false
                        timerRemainingSec = timerTotalSec
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset")
                }
            }
        }

        // Stopwatch Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Stopwatch", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                text = formatSw(swElapsedMs),
                fontFamily = MonoFontFamily,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { swRunning = !swRunning }, shape = RoundedCornerShape(10.dp)) {
                    Icon(if (swRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (swRunning) "Stop" else "Start")
                }
                OutlinedButton(
                    onClick = { if (swElapsedMs > 0) laps.add(0, "Lap ${laps.size + 1}: ${formatSw(swElapsedMs)}") },
                    enabled = swElapsedMs > 0,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Lap")
                }
                OutlinedButton(
                    onClick = { swRunning = false; swElapsedMs = 0L; laps.clear() },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Reset")
                }
            }
            if (laps.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                laps.take(8).forEach { lap ->
                    Text(lap, fontFamily = MonoFontFamily, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
