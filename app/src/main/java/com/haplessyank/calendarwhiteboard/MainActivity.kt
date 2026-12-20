package com.haplessyank.calendarwhiteboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt
import java.util.UUID


@Composable
private fun keyboardDialogMaxContentHeight(): androidx.compose.ui.unit.Dp {
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val density = LocalDensity.current
    val keyboardHeight = with(density) { WindowInsets.ime.getBottom(this).toDp() }
    return (screenHeight - keyboardHeight - 200.dp).coerceAtLeast(120.dp)
}

private data class Event(val id: Long, val title: String, val start: LocalDate, val end: LocalDate, val color: Int)

// Shared calendar-space geometry: 40% photo column, a narrow divider gap,
// and 60% diary column. The photo bottom sits just above the highest event lane.
internal fun photoZoneBottomOffset(cellHeight: Float, stroke: Float, laneGap: Float, eventCount: Int): Float =
    (cellHeight - stroke - 0.35f - (eventCount - 1).coerceAtLeast(0) * laneGap - 0.8f).coerceAtLeast(16.5f)

private fun orderedEventsForDay(events: List<Event>, date: LocalDate): List<Event> {
    val active = events.filter { date >= it.start && date <= it.end }
    if (active.size != 3) return active.sortedBy { it.id }

    // With three simultaneous events: earliest start is the middle lane,
    // latest end is the bottom lane, and the remaining event is at the top.
    val earliest = active.minWithOrNull(compareBy<Event> { it.start }.thenBy { it.id })!!
    val latest = active.maxWithOrNull(compareBy<Event> { it.end }.thenByDescending { it.id })!!
    if (earliest.id == latest.id) {
        return active.sortedWith(compareBy<Event> { it.end }.thenBy { it.start }.thenBy { it.id })
    }
    val top = active.first { it.id != earliest.id && it.id != latest.id }
    return listOf(latest, earliest, top)
}

private fun firstEventCapacityViolation(events: List<Event>, start: LocalDate, end: LocalDate, editingId: Long?): LocalDate? {
    var date = start
    while (!date.isAfter(end)) {
        val count = events.count { it.id != editingId && date >= it.start && date <= it.end }
        if (count >= 3) return date
        date = date.plusDays(1)
    }
    return null
}
private data class MonthPictureKey(val month: YearMonth, val contentLevel: Int)
private data class MonthTileKey(val month: YearMonth, val lod: Int, val x: Int, val y: Int)

private class MonthRenderCache {
    private val pictures = java.util.LinkedHashMap<MonthPictureKey, android.graphics.Picture>(8,0.75f,true)
    private val tiles = java.util.LinkedHashMap<MonthTileKey, Bitmap>(40,0.75f,true)
    fun getPicture(month: YearMonth, contentLevel: Int): android.graphics.Picture? = pictures[MonthPictureKey(month,contentLevel)]
    fun putPicture(month: YearMonth, contentLevel: Int, picture: android.graphics.Picture) {
        pictures[MonthPictureKey(month,contentLevel)]=picture
        while(pictures.size>6) {
            val first=pictures.entries.iterator()
            if(first.hasNext()) { first.next(); first.remove() } else break
        }
    }
    fun getTile(key: MonthTileKey): Bitmap? = tiles[key]
    fun putTile(key: MonthTileKey, bitmap: Bitmap) {
        tiles.put(key,bitmap)?.let { if(it!==bitmap&&!it.isRecycled)it.recycle() }
        while(tiles.size>36) {
            val first=tiles.entries.iterator()
            if(first.hasNext()) {
                val old=first.next().value
                first.remove()
                if(!old.isRecycled)old.recycle()
            } else break
        }
    }
    fun invalidate(month: YearMonth) {
        pictures.keys.filter { it.month == month }.forEach { pictures.remove(it) }
        tiles.keys.filter { it.month == month }.forEach { key ->
            val bitmap=tiles.remove(key)
            if(bitmap!=null && !bitmap.isRecycled) bitmap.recycle()
        }
    }
    fun clear() {
        tiles.values.forEach { if(!it.isRecycled)it.recycle() }
        tiles.clear()
        pictures.clear()
    }
}
private data class Timeline(val id: String, val name: String, val first: String, val last: String, val columns: Int, val color: Int = 0xFF7350B4.toInt(), val lastEdited: Long = System.currentTimeMillis(), val createdAt: Long? = id.toLongOrNull(), val importedAt: Long? = null)
private fun uniqueTimelineId(existing: List<Timeline>): String {
    val used = existing.map { it.id }.toHashSet()
    var candidate = System.currentTimeMillis()
    while (candidate.toString() in used) candidate++
    return candidate.toString()
}
private fun randomTimelineColor(): Int = listOf(0xFF2878B8.toInt(),0xFF27845A.toInt(),0xFFB96B27.toInt(),0xFFB94350.toInt(),0xFF454B57.toInt(),0xFFE05A5A.toInt(),0xFFFF8A65.toInt(),0xFF8BC34A.toInt(),0xFF4DB6AC.toInt(),0xFF4FC3F7.toInt(),0xFF7986CB.toInt(),0xFFBA68C8.toInt(),0xFFF48FB1.toInt(),0xFF4D718A.toInt()).random()

// Combined Group 1 final corrections and Group 2 validation/rotation test build.
// Import duplicate handling is limited to one (B) copy; batch cancellation restores the pre-import list.
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize(), color = Color.Black) { AppRoot() } } }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }
}

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val homePrefs = remember {
        context.getSharedPreferences("calendar_home", Context.MODE_PRIVATE).also { prefs ->
            if (!prefs.getBoolean("dark_mode_default_applied_v1", false)) {
                prefs.edit().putString("app_theme", "dark").putBoolean("dark_mode_default_applied_v1", true).apply()
            }
        }
    }
    var timelines by remember { mutableStateOf<List<Timeline>>(emptyList()) }
    // In-memory screen state: cold launches start at Home; background/foreground keeps the current screen.
    var activeTimelineId by rememberSaveable { mutableStateOf<String?>(null) }
    val active = timelines.firstOrNull { it.id == activeTimelineId }
    var appTheme by remember { mutableStateOf(homePrefs.getString("app_theme", "dark") ?: "dark") }
    var splashVisible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        timelines = withContext(Dispatchers.IO) { loadTimelines(context) }
        delay(250)
        splashVisible = false
    }

    if (splashVisible) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            val transition = rememberInfiniteTransition(label = "startup-spinner")
            val angle by transition.animateFloat(initialValue = 0f, targetValue = 360f, animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "startup-spinner-angle")
            Canvas(Modifier.size(54.dp)) {
                rotate(angle) {
                    repeat(12) { i ->
                        val alpha = 0.18f + (i + 1) / 12f * 0.82f
                        val radius = size.minDimension * 0.38f
                        val theta = (i * 30.0) * Math.PI / 180.0
                        drawCircle(Color(0xFF168BFF).copy(alpha = alpha), radius = size.minDimension * 0.055f,
                            center = Offset(center.x + kotlin.math.cos(theta).toFloat() * radius, center.y + kotlin.math.sin(theta).toFloat() * radius))
                    }
                }
            }
        }
    } else if (active == null) {
        TimelineHome(
            timelines = timelines,
            appTheme = appTheme,
            onThemeChange = { appTheme = it; homePrefs.edit().putString("app_theme", it).commit() },
            lastId = homePrefs.getString("last_timeline", null),
            onOpen = { timeline ->
                activeTimelineId = timeline.id
                homePrefs.edit().putString("last_timeline", timeline.id).commit()
            },
            onCreate = { name, first, last, columns, color ->
                val created = System.currentTimeMillis()
                val item = Timeline(created.toString(), name, first.toString(), last.toString(), columns, color, lastEdited = created, createdAt = created)
                context.getSharedPreferences("timeline_data_${item.id}", Context.MODE_PRIVATE).edit()
                    .putString("first_month", item.first).putString("last_month", item.last)
                    .putInt("months_per_row", item.columns).commit()
                timelines = timelines + item
                saveTimelines(homePrefs, timelines)
                // Creating a timeline must not change Open Last Timeline.
            },
            onOpenLast = {
                val last = timelines.firstOrNull { it.id == homePrefs.getString("last_timeline", null) }
                if (last != null) { activeTimelineId = last.id }
            },
            onUpdate = { changed ->
                timelines = timelines.map { if (it.id == changed.id) changed else it }
                saveTimelines(homePrefs, timelines)
            },
            onReorder = { id, targetIndex -> val ordered=timelines.toMutableList();val from=ordered.indexOfFirst{it.id==id};if(from>=0){val moving=ordered.removeAt(from);ordered.add(targetIndex.coerceIn(0,ordered.size),moving);timelines=ordered;saveTimelines(homePrefs,ordered)} },
            onReplaceOrder = { ordered -> timelines=ordered;saveTimelines(homePrefs,ordered) },
            onDelete = { target ->
                timelines = timelines.filterNot { it.id == target.id }
                saveTimelines(homePrefs, timelines)
                if(homePrefs.getString("last_timeline",null)==target.id) homePrefs.edit().remove("last_timeline").apply()
                TimelineBackup.deleteTimelineStorage(context, target.id)
            },
            onImportTimeline = { imported, replaced ->
                val updated = if (replaced == null) timelines + imported
                    else timelines.mapNotNull { if (it.id == replaced.id) imported else it }
                timelines = updated
                saveTimelines(homePrefs, updated)
                if (replaced != null) {
                    if (homePrefs.getString("last_timeline", null) == replaced.id) {
                        homePrefs.edit().putString("last_timeline", imported.id).apply()
                    }
                    TimelineBackup.deleteTimelineStorage(context, replaced.id)
                }
            }
        )
    } else {
        CalendarWorkspace(
            timeline = active!!,
            existingTimelineNames = timelines.filter { it.id != active!!.id }.map { it.name },
            appTheme = appTheme,
            onThemeChange = { appTheme = it; homePrefs.edit().putString("app_theme", it).commit() },
            onBack = { activeTimelineId = null },
            onRename = { newName ->
                val updated = timelines.map { if (it.id == active!!.id) it.copy(name = newName) else it }
                timelines = updated
                saveTimelines(homePrefs, updated)
                val renamed = active!!.copy(name = newName, lastEdited = System.currentTimeMillis())
                timelines = timelines.map { if (it.id == renamed.id) renamed else it }
                saveTimelines(homePrefs, timelines)
            },
            onTouched = {
                val updated = timelines.map { if (it.id == active!!.id) it.copy(lastEdited = System.currentTimeMillis()) else it }
                timelines = updated; saveTimelines(homePrefs, updated)
                val touched = active!!.copy(lastEdited = System.currentTimeMillis())
                timelines = timelines.map { if (it.id == touched.id) touched else it }
                saveTimelines(homePrefs, timelines)
            },
            onColumnsChanged = { newColumns ->
                val updated = timelines.map { if (it.id == active!!.id) it.copy(columns = newColumns) else it }
                timelines = updated
                saveTimelines(homePrefs, updated)
                val changed = active!!.copy(columns = newColumns, lastEdited = System.currentTimeMillis())
                timelines = timelines.map { if (it.id == changed.id) changed else it }
                saveTimelines(homePrefs, timelines)
            }
        )
    }
}

@Composable
private fun TimelineHome(
    timelines: List<Timeline>, lastId: String?, appTheme: String, onThemeChange: (String) -> Unit, onOpen: (Timeline) -> Unit,
    onCreate: (String, YearMonth, YearMonth, Int, Int) -> Unit, onOpenLast: () -> Unit,
    onUpdate: (Timeline) -> Unit, onDelete: (Timeline) -> Unit, onReorder: (String, Int) -> Unit, onReplaceOrder: (List<Timeline>) -> Unit,
    onImportTimeline: (Timeline, Timeline?) -> Unit
) {
    val context = LocalContext.current
    val backupScope = rememberCoroutineScope()
    var pendingBackup by remember { mutableStateOf<BackupImportBundle?>(null) }
    var pendingImportIndex by remember { mutableIntStateOf(0) }
    var importWorkingTimelines by remember { mutableStateOf(timelines) }
    var pendingOverwrite by remember { mutableStateOf<Timeline?>(null) }
    var pendingOverwriteData by remember { mutableStateOf<ImportedTimelineBackup?>(null) }
    var showOverwritePrompt by remember { mutableStateOf(false) }
    var importingBackup by remember { mutableStateOf(false) }
    var importedCount by remember { mutableIntStateOf(0) }
    var skippedCount by remember { mutableIntStateOf(0) }
    var importErrorCount by remember { mutableIntStateOf(0) }
    var importReport by remember { mutableStateOf(listOf<String>()) }
    var importAllRemaining by remember { mutableStateOf(false) }
    var importOriginalTimelines by remember { mutableStateOf(timelines) }
    var importedThisBatch by remember { mutableStateOf<List<String>>(emptyList()) }
    var showCancelImportPrompt by remember { mutableStateOf(false) }
    var backupNotice by remember { mutableStateOf<String?>(null) }
    var showBackupNotice by remember { mutableStateOf(false) }

    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (uri != null) {
            backupScope.launch {
                try {
                    val bundle = withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openInputStream(uri)
                            ?: error("The selected backup could not be opened.")
                        stream.use { TimelineBackup.read(context, it) }
                    }
                    pendingBackup = bundle
                    pendingImportIndex = 0
                    importWorkingTimelines = timelines
                    importOriginalTimelines = timelines
                    importedThisBatch = emptyList()
                    importedCount = 0
                    skippedCount = 0
                    importErrorCount = 0
                    importReport = emptyList()
                    importAllRemaining = false
                } catch (error: Exception) {
                    backupNotice = "Import failed: ${error.message ?: "The backup could not be read."}"
                    showBackupNotice = true
                }
            }
        }
    }

    val exportMasterLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (uri != null) {
            val snapshot = timelines.map { BackupTimelineInfo(it.id, it.name, it.first, it.last, it.columns, it.color, it.lastEdited, it.createdAt) }
            backupScope.launch {
                try {
                    withContext(Dispatchers.IO) { TimelineBackup.exportToUri(context, snapshot, uri, master = true) }
                    backupNotice = "Master Backup exported successfully."
                } catch (error: Exception) {
                    backupNotice = "Export failed: ${error.message ?: "The backup could not be written."}"
                }
                showBackupNotice = true
            }
        }
    }

    LaunchedEffect(pendingBackup, pendingImportIndex, showOverwritePrompt, importWorkingTimelines, importAllRemaining) {
        val bundle = pendingBackup ?: return@LaunchedEffect
        if (showOverwritePrompt || importingBackup) return@LaunchedEffect
        if (pendingImportIndex >= bundle.timelines.size) {
            bundle.cleanUp()
            pendingBackup = null
            backupNotice = buildString {
                append("Import finished. Imported: $importedCount. Skipped: $skippedCount. Failed: $importErrorCount.")
                if (importReport.isNotEmpty()) append("\n\nDetails:\n").append(importReport.joinToString("\n"))
            }
            showBackupNotice = true
            return@LaunchedEffect
        }
        val candidate = bundle.timelines[pendingImportIndex]
        val desiredImportedName = "${candidate.name} (B)"
        val copyCollision = importWorkingTimelines.firstOrNull { it.name.equals(desiredImportedName, ignoreCase = true) }
        val originalCollision = importWorkingTimelines.firstOrNull { it.name.equals(candidate.name, ignoreCase = true) }
        if (copyCollision != null && !importAllRemaining) {
            pendingOverwrite = copyCollision
            pendingOverwriteData = candidate
            showOverwritePrompt = true
        } else if (copyCollision != null) {
            skippedCount++
            importReport = importReport + "Skipped: ${candidate.name} — the required copy title “(B)” is already in use."
            pendingImportIndex++
        } else if (originalCollision != null && !importAllRemaining) {
            pendingOverwrite = originalCollision
            pendingOverwriteData = candidate
            showOverwritePrompt = true
        } else {
            importingBackup = true
            val importedName = desiredImportedName
            try {
                val newId = uniqueTimelineId(importWorkingTimelines)
                val installed = withContext(Dispatchers.IO) {
                    TimelineBackup.install(context, candidate, newId, importedName)
                }
                val importedNow = System.currentTimeMillis()
                val newTimeline = Timeline(installed.id, installed.name, installed.first, installed.last, installed.columns, installed.color, installed.lastEdited, installed.createdAt, importedNow)
                onImportTimeline(newTimeline, null)
                importWorkingTimelines = importWorkingTimelines + newTimeline
                importedThisBatch = importedThisBatch + newTimeline.id
                importedCount++
            } catch (error: Exception) {
                importErrorCount++
                importReport = importReport + "Failed: ${candidate.name} — ${error.message ?: "Unknown installation error."}"
            } finally {
                pendingImportIndex++
                importingBackup = false
            }
        }
    }

    var showCreate by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var themeChoice by remember { mutableStateOf(appTheme) }
    var editTarget by remember { mutableStateOf<Timeline?>(null) }
    var name by remember { mutableStateOf("") }
    var first by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("2026-01")) }
    var last by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("2026-12")) }
    var wholeYear by remember { mutableStateOf(false) }
    var yearInput by remember { mutableStateOf("2026") }
    var sortMode by remember { mutableStateOf(context.getSharedPreferences("calendar_home",Context.MODE_PRIVATE).getString("timeline_sort","manual") ?: "manual") }
    var sortExpanded by remember { mutableStateOf(false) }
    var manualUnlocked by remember { mutableStateOf(false) }
    var draggedTimelineId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var dragTargetIndex by remember { mutableIntStateOf(-1) }
    var pendingSortMode by remember { mutableStateOf<String?>(null) }
    var showSortWarning by remember { mutableStateOf(false) }
    var columns by remember { mutableIntStateOf(3) }
    var columnsManuallySet by remember { mutableStateOf(false) }
    val editTitleFocusRequester = remember { FocusRequester() }
    val editTitleKeyboard = LocalSoftwareKeyboardController.current
    var reopenEditTitleKeyboard by remember { mutableStateOf(false) }
    var createColor by remember { mutableIntStateOf(0xFF7350B4.toInt()) }
    var error by remember { mutableStateOf("") }
    var showCreateLimitWarning by remember { mutableStateOf(false) }
    var showCreateValidation by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf("") }
    var editColor by remember { mutableIntStateOf(0xFF7350B4.toInt()) }
    var showEditValidation by remember { mutableStateOf(false) }
    var editValidationField by remember { mutableStateOf("Timeline title") }
    var confirmDelete by remember { mutableStateOf<Timeline?>(null) }
    val palette = listOf(0xFF7350B4.toInt(),0xFF2878B8.toInt(),0xFF27845A.toInt(),0xFFB96B27.toInt(),0xFFB94350.toInt(),0xFF454B57.toInt(),0xFFE05A5A.toInt(),0xFFFF8A65.toInt(),0xFFFFC857.toInt(),0xFF8BC34A.toInt(),0xFF4DB6AC.toInt(),0xFF4FC3F7.toInt(),0xFF7986CB.toInt(),0xFFBA68C8.toInt(),0xFFF48FB1.toInt(),0xFFFFCDD2.toInt(),0xFFFFE0B2.toInt(),0xFFFFF9C4.toInt(),0xFFDCEDC8.toInt(),0xFFB2DFDB.toInt(),0xFFB3E5FC.toInt(),0xFFC5CAE9.toInt(),0xFFE1BEE7.toInt(),0xFFF8BBD0.toInt())
    val createRangeCount = if (wholeYear) {
        if (yearInput.toIntOrNull()?.let { it in 1..9999 } == true) 12 else 1
    } else {
        val a = runCatching { YearMonth.parse(first.text.trim()) }.getOrNull()
        val b = runCatching { YearMonth.parse(last.text.trim()) }.getOrNull()
        if (a != null && b != null && a.year in 1..9999 && b.year in 1..9999 && !b.isBefore(a)) ((b.year-a.year)*12+b.monthValue-a.monthValue+1).coerceAtLeast(1) else 1
    }
    val maxCreateColumns = createRangeCount.coerceAtMost(6)
    LaunchedEffect(createRangeCount) {
        if (!columnsManuallySet) columns = if (createRangeCount <= 2) createRangeCount.coerceAtLeast(1) else 3
    }
    LaunchedEffect(reopenEditTitleKeyboard) {
        if (reopenEditTitleKeyboard) {
            delay(120)
            editTitleFocusRequester.requestFocus()
            editTitleKeyboard?.show()
            reopenEditTitleKeyboard = false
        }
    }
    val lastTimeline = timelines.firstOrNull { it.id == lastId }
    val chronologicalOrder: (List<Timeline>) -> List<Timeline> = { list -> list.sortedWith(compareBy<Timeline>{it.first}.thenBy{it.last}.thenBy{it.name.lowercase(Locale.getDefault())}) }
    val displayedTimelines = when(sortMode) { "chronological" -> chronologicalOrder(timelines); "last" -> timelines.sortedByDescending{it.lastEdited}; "created" -> timelines.sortedByDescending{it.createdAt ?: Long.MIN_VALUE}; "alphabetical" -> timelines.sortedBy{it.name.lowercase(Locale.getDefault())}; else -> timelines }

    Column(Modifier.fillMaxSize().background(if(appTheme=="dark") Color(0xFF55585D) else Color(0xFFFAFAFA)).padding(horizontal=22.dp, vertical=18.dp), horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(104.dp), contentAlignment=Alignment.Center) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text("VIRTUAL",fontSize=13.sp,color=if(appTheme=="dark") Color.White else Color(0xFF777777),letterSpacing=4.sp)
                Text("Calendar Diary 2",fontSize=34.sp,fontWeight=FontWeight.Light,color=if(appTheme=="dark") Color.White else Color(0xFF202020))
            }
            Row(Modifier.align(Alignment.TopEnd),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.size(42.dp).background(if(appTheme=="dark")Color(0xFF414449) else Color.White,RoundedCornerShape(50)).clickable{themeChoice=appTheme;showSettings=true},contentAlignment=Alignment.Center){Text("⚙",fontSize=23.sp,color=if(appTheme=="dark")Color.White else Color(0xFF444444))}
/* Exit is available from Settings only. */
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
            if(lastTimeline!=null) {
                Box(Modifier.size(width=252.dp,height=192.dp).background(Color(lastTimeline.color),RoundedCornerShape(14.dp)).clickable { onOpenLast() },contentAlignment=Alignment.Center) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Text("↗",fontSize=34.sp,color=Color.White)
                        Text("Open Last Timeline",fontSize=19.sp,fontWeight=FontWeight.SemiBold,color=Color.White,textAlign=TextAlign.Center)
                        Text(lastTimeline.name,fontSize=15.sp,color=Color.White,maxLines=2,textAlign=TextAlign.Center)
                    }
                }
                Spacer(Modifier.width(16.dp))
            }
            Surface(Modifier.size(width=252.dp,height=192.dp).clickable { name="";first=TextFieldValue("2026-01");last=TextFieldValue("2026-12");wholeYear=false;yearInput="2026";columns=3;createColor=randomTimelineColor();error="";showCreateValidation=false;showCreateLimitWarning=false;columnsManuallySet=false;showCreate=true },shape=RoundedCornerShape(18.dp),color=Color.Transparent,border=androidx.compose.foundation.BorderStroke(1.5.dp,if(appTheme=="dark")Color(0xFFB0B4BA) else Color(0xFF777777))) {
                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    Text("+",fontSize=36.sp,fontWeight=FontWeight.Light,color=if(appTheme=="dark")Color.White else Color(0xFF555555))
                    Text("Create New Timeline",fontSize=19.sp,fontWeight=FontWeight.SemiBold,color=if(appTheme=="dark")Color.White else Color(0xFF333333),textAlign=TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(27.dp))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("YOUR TIMELINES",fontSize=13.sp,fontWeight=FontWeight.SemiBold,color=if(appTheme=="dark")Color(0xFFE0E0E0) else Color(0xFF777777),letterSpacing=1.6.sp)
            Text("${timelines.size}",fontSize=12.sp,color=if(appTheme=="dark")Color(0xFFE0E0E0) else Color.Gray)
            Spacer(Modifier.weight(1f))
            if(sortMode=="manual") IconButton(onClick={manualUnlocked=!manualUnlocked;draggedTimelineId=null;dragOffset=Offset.Zero;dragTargetIndex=-1}) { Text(if(manualUnlocked)"🔓" else "🔒",fontSize=20.sp) }
            Box {
                OutlinedButton(onClick={sortExpanded=true},contentPadding=PaddingValues(horizontal=9.dp,vertical=4.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=if(appTheme=="dark")Color.White else Color(0xFF333333)),border=androidx.compose.foundation.BorderStroke(1.dp,if(appTheme=="dark")Color(0xFFD0D3D7) else Color(0xFF666666))) { Text("Sort: "+when(sortMode){"chronological"->"Chronological";"last"->"Last edited";"created"->"Creation date";"alphabetical"->"Alphabetical";else->"Manual"},fontSize=11.sp,maxLines=1);Text(" ▾",fontSize=10.sp) }
                DropdownMenu(expanded=sortExpanded,onDismissRequest={sortExpanded=false}) {
                    listOf("chronological" to "Chronological","last" to "Last edited","created" to "Creation date","alphabetical" to "Alphabetical","manual" to "Manual").forEach{(value,label)->DropdownMenuItem(text={Text(label)},onClick={
                        sortExpanded=false
                        if(sortMode=="manual"&&value!="manual"&&timelines.isNotEmpty()){pendingSortMode=value;showSortWarning=true}
                        else{sortMode=value;manualUnlocked=false;context.getSharedPreferences("calendar_home",Context.MODE_PRIVATE).edit().putString("timeline_sort",value).apply()}
                    })}
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if(timelines.isEmpty()) Text("Your created timelines will appear here.",color=Color.Gray,modifier=Modifier.padding(vertical=28.dp))
        else BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            val density=androidx.compose.ui.platform.LocalDensity.current
            val strideX=(maxWidth-20.dp)/3+10.dp;val strideY=100.dp
            Column {
                displayedTimelines.chunked(3).forEach { items ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        items.forEach { item ->
                            val absoluteIndex=displayedTimelines.indexOfFirst{it.id==item.id}
                            val isDragged=draggedTimelineId==item.id
                            val draggedIndex=displayedTimelines.indexOfFirst{it.id==draggedTimelineId}
                            val isDropTarget=draggedTimelineId!=null&&dragTargetIndex==absoluteIndex&&draggedTimelineId!=item.id
                            Box(Modifier.weight(1f).height(90.dp).background(Color(item.color),RoundedCornerShape(12.dp))
                                .pointerInput(item.id,manualUnlocked,displayedTimelines) {
                                    if(manualUnlocked) detectDragGesturesAfterLongPress(onDragStart={draggedTimelineId=item.id;dragOffset=Offset.Zero;dragTargetIndex=absoluteIndex},onDrag={change,amount->change.consume();dragOffset+=amount;val dx=(dragOffset.x/with(density){strideX.toPx()}).roundToInt();val dy=(dragOffset.y/with(density){strideY.toPx()}).roundToInt();dragTargetIndex=(absoluteIndex+dy*3+dx).coerceIn(0,displayedTimelines.lastIndex)},onDragEnd={
                                        onReorder(item.id,dragTargetIndex.coerceIn(0,displayedTimelines.lastIndex));draggedTimelineId=null;dragOffset=Offset.Zero;dragTargetIndex=-1
                                    },onDragCancel={draggedTimelineId=null;dragOffset=Offset.Zero;dragTargetIndex=-1})
                                    else detectTapGestures(onTap={onOpen(item)},onLongPress={editTarget=item;editName=item.name;editColor=item.color})
                                }.graphicsLayer { translationX=if(isDragged)dragOffset.x else 0f;translationY=if(isDragged)dragOffset.y else 0f;scaleX=if(isDragged)1.04f else 1f;scaleY=if(isDragged)1.04f else 1f;alpha=if(isDragged).72f else 1f }.border(if(isDragged)2.dp else 0.dp,Color.White,RoundedCornerShape(12.dp)).padding(10.dp),contentAlignment=Alignment.Center) {
                                if(isDropTarget) Box(Modifier.align(if(draggedIndex>=0&&draggedIndex<absoluteIndex)Alignment.CenterEnd else Alignment.CenterStart).width(3.dp).fillMaxHeight().background(Color(0xFFFFD54F)))
                                if(manualUnlocked) Text("⠿",fontSize=18.sp,color=Color.White.copy(alpha=.9f),modifier=Modifier.align(Alignment.TopEnd))
                                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                                    Text(item.name,fontSize=13.sp,fontWeight=FontWeight.SemiBold,color=Color.White,maxLines=1)
                                    Spacer(Modifier.height(7.dp))
                                    Text("${YearMonth.parse(item.first).format(DateTimeFormatter.ofPattern("MMM yyyy"))} – ${YearMonth.parse(item.last).format(DateTimeFormatter.ofPattern("MMM yyyy"))}",fontSize=9.sp,color=Color.White.copy(alpha=.92f),maxLines=1)
                                    Spacer(Modifier.height(7.dp))
                                    Text(formatCreated(item.createdAt).replace("Created ", "Created: "),fontSize=7.sp,color=Color.White.copy(alpha=.95f),maxLines=1,textAlign=TextAlign.Center)
                                    Text(formatEdited(item.lastEdited).replace("Edited ", "Edited: "),fontSize=7.sp,color=Color.White.copy(alpha=.95f),maxLines=1,textAlign=TextAlign.Center)
                                    if(item.importedAt != null) Text(formatImported(item.importedAt),fontSize=7.sp,color=Color.White.copy(alpha=.95f),maxLines=1,textAlign=TextAlign.Center)
                                }
                            }
                        }
                        repeat(3-items.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
    if(showSortWarning) AlertDialog(onDismissRequest={showSortWarning=false;pendingSortMode=null},title={Text("Replace manual timeline order?")},text={Text("Switching to another sort order will replace your manually arranged order. You can still choose Manual later, but the current manual arrangement will not be kept.")},confirmButton={TextButton(onClick={
        val mode=pendingSortMode
        if(mode!=null){val ordered=when(mode){"chronological"->chronologicalOrder(timelines);"last"->timelines.sortedByDescending{it.lastEdited};"created"->timelines.sortedByDescending{it.createdAt ?: Long.MIN_VALUE};"alphabetical"->timelines.sortedBy{it.name.lowercase(Locale.getDefault())};else->timelines};onReplaceOrder(ordered);sortMode=mode;manualUnlocked=false;context.getSharedPreferences("calendar_home",Context.MODE_PRIVATE).edit().putString("timeline_sort",mode).apply()}
        showSortWarning=false;pendingSortMode=null
    }){Text("Switch sort")}},dismissButton={TextButton(onClick={showSortWarning=false;pendingSortMode=null}){Text("Keep manual order")}})
    if(showCreate) AlertDialog(onDismissRequest={showCreate=false},properties=DialogProperties(usePlatformDefaultWidth=false),title={Text("Create New Timeline")},text={
        Column(Modifier.fillMaxWidth(0.94f).heightIn(max=keyboardDialogMaxContentHeight()).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(name,{name=it},label={Text("Timeline name")},singleLine=true)
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=wholeYear,onCheckedChange={wholeYear=it});Text("Create whole year")}
            if(wholeYear) OutlinedTextField(yearInput,{yearInput=it.filter{ch->ch.isDigit()}.take(4)},label={Text("Year (YYYY)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            else { OutlinedTextField(first,{first=monthFieldChange(it)},label={Text("First month (YYYY-MM)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));OutlinedTextField(last,{last=monthFieldChange(it)},label={Text("Last month (YYYY-MM)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number)) }
            Text("Timeline color",fontSize=13.sp,color=Color.Gray)
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){palette.chunked(6).forEach{row->Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){row.forEach{color->Box(Modifier.size(29.dp).background(Color(color),RoundedCornerShape(50.dp)).clickable{createColor=color},contentAlignment=Alignment.Center){if(createColor==color)Text("✓",color=Color.White)}}}}}
            Text("Months per row",fontSize=13.sp,color=Color.Gray)
            Row(verticalAlignment=Alignment.CenterVertically) {(1..6).forEach { n->FilterChip(selected=columns==n,enabled=n<=maxCreateColumns,onClick={if(n<=maxCreateColumns){columns=n;columnsManuallySet=true}},label={Text(n.toString())},modifier=Modifier.padding(end=3.dp))}}
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
        }
    },confirmButton={TextButton(onClick={
        val y=yearInput.toIntOrNull()?.takeIf{it in 1..9999}
        val a:YearMonth?=if(wholeYear)y?.let{YearMonth.of(it,1)}else runCatching{YearMonth.parse(first.text.trim())}.getOrNull()
        val b:YearMonth?=if(wholeYear)y?.let{YearMonth.of(it,12)}else runCatching{YearMonth.parse(last.text.trim())}.getOrNull()
        val count=if(a!=null&&b!=null)(b.year-a.year)*12+b.monthValue-a.monthValue+1 else 0
        error = when {
            name.isBlank() -> "Timeline name is required. Please enter a name."
            timelines.any { it.name.equals(name.trim(), ignoreCase = true) } -> "A timeline with this name already exists. Choose a different name."
            wholeYear && y == null -> "Year is invalid. Enter a four-digit year from 0001 to 9999."
            !wholeYear && a == null -> "First month is invalid. Enter a valid month using YYYY-MM."
            !wholeYear && b == null -> "Last month is invalid. Enter a valid month using YYYY-MM."
            a == null || b == null || b.isBefore(a) -> "The date range is invalid. The last month must not be earlier than the first month."
            a.year !in 1..9999 || b.year !in 1..9999 -> "Timeline dates must be between January 0001 and December 9999."
            else -> ""
        }
        if (count > 24 && a != null && b != null && !b.isBefore(a) && error.isBlank()) showCreateLimitWarning = true
        else if (error.isNotBlank()) showCreateValidation = true
        else { onCreate(name.trim(), a!!, b!!, columns, createColor); showCreate = false }
    }){Text("Create")}},dismissButton={TextButton(onClick={showCreate=false}){Text("Cancel")}})
    if(showCreateLimitWarning) AlertDialog(onDismissRequest={showCreateLimitWarning=false},title={Text("Timeline too long")},text={Text("A timeline can contain no more than 24 months. Shorten the date range before creating it.")},confirmButton={TextButton(onClick={showCreateLimitWarning=false}){Text("OK")}})
    if(showCreateValidation) AlertDialog(onDismissRequest={showCreateValidation=false},title={Text("Check required information")},text={Text(error)},confirmButton={TextButton(onClick={showCreateValidation=false}){Text("OK")}})
    if(editTarget!=null) AlertDialog(onDismissRequest={editTarget=null},properties=DialogProperties(usePlatformDefaultWidth=false),title={Text("Edit Timeline")},text={
        Column(Modifier.fillMaxWidth(0.94f).heightIn(max=keyboardDialogMaxContentHeight()).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(editName,{editName=it},label={Text("Timeline title")},singleLine=true,modifier=Modifier.fillMaxWidth().focusRequester(editTitleFocusRequester))
            Text(formatCreated(editTarget?.createdAt),fontSize=12.sp,color=Color.Gray)
            Text(formatEdited(editTarget?.lastEdited ?: 0L),fontSize=12.sp,color=Color.Gray)
            if(editTarget?.importedAt != null) Text(formatImported(editTarget?.importedAt ?: 0L),fontSize=12.sp,color=Color.Gray)
            Text("Tile color",fontSize=13.sp,color=Color.Gray)
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){palette.chunked(6).forEach{row->Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){row.forEach{color->Box(Modifier.size(29.dp).background(Color(color),RoundedCornerShape(50.dp)).clickable{editColor=color},contentAlignment=Alignment.Center){if(editColor==color)Text("✓",color=Color.White)}}}}}
            TextButton(onClick={confirmDelete=editTarget;editTarget=null}) { Text("🗑 Delete timeline",color=MaterialTheme.colorScheme.error) }
        }
    },confirmButton={TextButton(onClick={
        val target=editTarget
        if(target!=null&&editName.isNotBlank()) {
            val cleaned=editName.trim()
            if(timelines.any { it.id!=target.id && it.name.equals(cleaned,ignoreCase=true) }) {
                error="A timeline with this name already exists. Choose a different name."
                showEditValidation=true
                editValidationField="Timeline title"
            } else {
                val changedName=cleaned!=target.name
                onUpdate(target.copy(name=cleaned,color=editColor,lastEdited=if(changedName)System.currentTimeMillis() else target.lastEdited))
                editTarget=null
            }
        } else { error="Timeline title is required.";editValidationField="Timeline title";showEditValidation=true }
    }){Text("Save")}},dismissButton={TextButton(onClick={editTarget=null}){Text("Cancel")}})
    if(showEditValidation) AlertDialog(onDismissRequest={showEditValidation=false},title={Text("Invalid timeline title")},text={Text(error)},confirmButton={TextButton(onClick={showEditValidation=false;reopenEditTitleKeyboard=true}){Text("Continue editing")}},dismissButton={TextButton(onClick={showEditValidation=false;editTarget=null}){Text("Cancel edit")}})
    if(confirmDelete!=null) AlertDialog(onDismissRequest={confirmDelete=null},title={Text("Delete timeline?")},text={Text("Delete “${confirmDelete?.name}” and all its diary entries, photos, and events? This cannot be undone.")},confirmButton={TextButton(onClick={
        val target=confirmDelete
        if(target!=null){onDelete(target)}
        confirmDelete=null
    }){Text("Delete",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(onClick={confirmDelete=null}){Text("Cancel")}})
    if(showSettings) AlertDialog(
        onDismissRequest={showSettings=false},
        title={Row(verticalAlignment=Alignment.CenterVertically){Text("Settings",fontWeight=FontWeight.SemiBold);Spacer(Modifier.weight(1f));Button(onClick={context.getSharedPreferences("calendar_home",Context.MODE_PRIVATE).edit().putString("app_theme",themeChoice).commit();showSettings=false;context.findActivity()?.finish()},colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFB3261E),contentColor=Color.White),contentPadding=PaddingValues(horizontal=10.dp,vertical=6.dp)){Text("Save and exit app",fontSize=11.sp,maxLines=1)}}},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("App theme")
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FilterChip(selected=themeChoice=="light",onClick={themeChoice="light";onThemeChange("light")},label={Text(if(themeChoice=="light")"✓ Light" else "Light")},colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Color(0xFF1565C0),selectedLabelColor=Color.White))
                    FilterChip(selected=themeChoice=="dark",onClick={themeChoice="dark";onThemeChange("dark")},label={Text(if(themeChoice=="dark")"✓ Dark" else "Dark")},colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Color(0xFF1565C0),selectedLabelColor=Color.White))
                }
                Divider()
                OutlinedButton(onClick={showSettings=false;importBackupLauncher.launch(openBackupDocumentIntent())},modifier=Modifier.fillMaxWidth()) {
                    Text("Import Timeline")
                }
                OutlinedButton(onClick={showSettings=false;exportMasterLauncher.launch(createBackupDocumentIntent(TimelineBackup.suggestedFileName()))},modifier=Modifier.fillMaxWidth()) {
                    Text("Export All Timelines — Master Backup")
                }
            }
        },
        confirmButton = {}
    )

    if(showOverwritePrompt) {
        val candidate=pendingOverwriteData
        val copyAlreadyExists=candidate!=null && importWorkingTimelines.any { it.name.equals("${candidate.name} (B)",ignoreCase=true) }
        AlertDialog(
            onDismissRequest={showCancelImportPrompt=true},
            title={Text("Imported timeline already exists")},
            text={Text(if(copyAlreadyExists) "The required copy title “${candidate?.name} (B)” is already in use. Importing another timeline with that title would create a duplicate, so this one must be skipped." else "A timeline named “${candidate?.name}” already exists. You can import a separate copy named “${candidate?.name} (B)” or skip this timeline.")},
            confirmButton={Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                if ((pendingBackup?.timelines?.size ?: 0) > 1) TextButton(onClick={showOverwritePrompt=false;importAllRemaining=true;pendingOverwrite=null;pendingOverwriteData=null}){Text("Import all")}
                if(!copyAlreadyExists) TextButton(onClick={
                    val item=pendingOverwriteData
                    showOverwritePrompt=false
                    if(item!=null){
                        importingBackup=true
                        backupScope.launch {
                            try {
                                val newId=uniqueTimelineId(importWorkingTimelines)
                                val installed=withContext(Dispatchers.IO){TimelineBackup.install(context,item,newId,"${item.name} (B)")}
                                val importedNow=System.currentTimeMillis()
                                val newTimeline=Timeline(installed.id,installed.name,installed.first,installed.last,installed.columns,installed.color,installed.lastEdited,installed.createdAt,importedNow)
                                onImportTimeline(newTimeline,null)
                                importWorkingTimelines=importWorkingTimelines+newTimeline
                                importedThisBatch=importedThisBatch+newTimeline.id
                                importedCount++
                            } catch(error:Exception) {
                                importErrorCount++
                                importReport=importReport+"Failed: ${item.name} — ${error.message ?: "Unknown installation error."}"
                            } finally {
                                pendingImportIndex++
                                pendingOverwrite=null
                                pendingOverwriteData=null
                                importingBackup=false
                            }
                        }
                    }
                }){Text("Import as copy")}
                TextButton(onClick={
                    val name=pendingOverwriteData?.name ?: "Unknown timeline"
                    showOverwritePrompt=false
                    skippedCount++
                    importReport=importReport+"Skipped: $name — a duplicate title or “(B)” copy already exists."
                    pendingImportIndex++
                    pendingOverwrite=null
                    pendingOverwriteData=null
                }){Text("Skip this timeline")}
            }}
        )
    }

    if(showCancelImportPrompt) AlertDialog(
        onDismissRequest={showCancelImportPrompt=false},
        title={Text("Cancel entire import?")},
        text={Text("Canceling will remove every timeline imported during this operation and restore the timeline list to exactly how it was before you selected the backup.")},
        confirmButton={TextButton(onClick={
            showCancelImportPrompt=false
            val ids=importedThisBatch
            ids.forEach { id -> runCatching { TimelineBackup.deleteTimelineStorage(context,id) } }
            onReplaceOrder(importOriginalTimelines)
            pendingBackup?.cleanUp()
            pendingBackup=null
            pendingOverwrite=null
            pendingOverwriteData=null
            showOverwritePrompt=false
            importingBackup=false
            importAllRemaining=false
            backupNotice="Import cancelled. The original timeline list has been restored."
            showBackupNotice=true
        }){Text("Cancel import",color=MaterialTheme.colorScheme.error)}},
        dismissButton={TextButton(onClick={showCancelImportPrompt=false}){Text("Continue importing")}}
    )

    if(showBackupNotice) AlertDialog(
        onDismissRequest={showBackupNotice=false},
        title={Text(if(backupNotice?.startsWith("Import")==true) "Import report" else "Backup")},
        text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())){Text(backupNotice ?: "")}},
        confirmButton={TextButton(onClick={showBackupNotice=false}){Text("OK")}}
    )

}
private fun backupDocumentsUri(): Uri =
    DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

private fun createBackupDocumentIntent(fileName: String): Intent =
    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "application/zip"
        putExtra(Intent.EXTRA_TITLE, fileName)
        putExtra(DocumentsContract.EXTRA_INITIAL_URI, backupDocumentsUri())
    }

private fun createPngDocumentIntent(fileName: String): Intent =
    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "image/png"
        putExtra(Intent.EXTRA_TITLE, fileName)
        putExtra(DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"))
    }

private fun openBackupDocumentIntent(): Intent =
    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/octet-stream"))
        putExtra(DocumentsContract.EXTRA_INITIAL_URI, backupDocumentsUri())
    }

private fun Context.findActivity(): android.app.Activity? {
    var current: Context = this
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current
        current = current.baseContext
    }
    return current as? android.app.Activity
}

private class DateInputTransformation:VisualTransformation {
    override fun filter(text:AnnotatedString):TransformedText {
        val digits=text.text.filter{it.isDigit()}.take(8);val formatted=formatDateDigits(digits)
        val mapping=object:OffsetMapping {
            override fun originalToTransformed(offset:Int):Int { val n=offset.coerceIn(0,digits.length);return (n+(if(n>=4)1 else 0)+(if(n>=6)1 else 0)).coerceAtMost(formatted.length) }
            override fun transformedToOriginal(offset:Int):Int { val p=offset.coerceIn(0,formatted.length);return formatted.take(p).count{it.isDigit()}.coerceIn(0,digits.length) }
        }
        return TransformedText(AnnotatedString(formatted),mapping)
    }
}
private val dateInputTransformation=DateInputTransformation()
private fun dateFieldChange(value:TextFieldValue):TextFieldValue { val digits=value.text.filter{it.isDigit()}.take(8);val cursor=value.text.take(value.selection.start).count{it.isDigit()}.coerceIn(0,digits.length);return TextFieldValue(digits,selection=TextRange(cursor)) }

private fun monthFieldChange(value: TextFieldValue): TextFieldValue {
    val digits=value.text.filter{it.isDigit()}.take(6)
    val cursorDigits=value.text.take(value.selection.start).count{it.isDigit()}.coerceIn(0,digits.length)
    val formatted=if(digits.length>4)digits.take(4)+"-"+digits.drop(4) else digits
    val cursor=(cursorDigits+if(cursorDigits>4)1 else 0).coerceIn(0,formatted.length)
    return TextFieldValue(formatted,selection=TextRange(cursor))
}
private fun formatDateDigits(value: String): String { val digits=value.filter{it.isDigit()}.take(8); return when { digits.length>6->digits.take(4)+"-"+digits.substring(4,6)+"-"+digits.drop(6); digits.length>4->digits.take(4)+"-"+digits.drop(4); else->digits } }

private fun formatEdited(millis: Long): String {
    val d=java.text.SimpleDateFormat("MMM d, yyyy",Locale.getDefault()).format(java.util.Date(millis))
    val t=java.text.SimpleDateFormat("h:mm a",Locale.getDefault()).format(java.util.Date(millis))
    return "Edited $d · $t"
}

private fun formatImported(importedAt: Long?): String {
    if (importedAt == null || importedAt <= 0L) return "Imported date unavailable"
    val d=java.text.SimpleDateFormat("MMM d, yyyy",Locale.getDefault()).format(java.util.Date(importedAt))
    val t=java.text.SimpleDateFormat("h:mm a",Locale.getDefault()).format(java.util.Date(importedAt))
    return "Imported $d · $t"
}

private fun formatCreated(createdAt: Long?): String {
    if (createdAt == null || createdAt <= 0L) return "Creation date unavailable"
    val d=java.text.SimpleDateFormat("MMM d, yyyy",Locale.getDefault()).format(java.util.Date(createdAt))
    val t=java.text.SimpleDateFormat("h:mm a",Locale.getDefault()).format(java.util.Date(createdAt))
    return "Created $d · $t"
}

@Composable
private fun CalendarWorkspace(
    timeline: Timeline,
    existingTimelineNames: List<String>,
    appTheme: String,
    onThemeChange: (String) -> Unit,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onTouched: () -> Unit,
    onColumnsChanged: (Int) -> Unit
) {
    val context = LocalContext.current
    SideEffect { context.findActivity()?.window?.let { window ->
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor=android.graphics.Color.parseColor(if(appTheme=="dark")"#30343A" else "#34495E")
        window.navigationBarColor=android.graphics.Color.parseColor(if(appTheme=="dark")"#30343A" else "#34495E")
        window.decorView.systemUiVisibility=0
    } }
    val prefs = remember(timeline.id) { context.getSharedPreferences("timeline_data_${timeline.id}", Context.MODE_PRIVATE) }
    val backupScope = rememberCoroutineScope()
    var backupNotice by remember { mutableStateOf<String?>(null) }
    var showBackupNotice by remember { mutableStateOf(false) }
    val exportTimelineBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (uri != null) {
            val descriptor = BackupTimelineInfo(timeline.id, timeline.name, timeline.first, timeline.last, timeline.columns, timeline.color, timeline.lastEdited, timeline.createdAt)
            backupScope.launch {
                try {
                    withContext(Dispatchers.IO) { TimelineBackup.exportToUri(context, listOf(descriptor), uri, master = false) }
                    backupNotice = "Timeline backup exported successfully."
                } catch (error: Exception) {
                    backupNotice = "Export failed: ${error.message ?: "The backup could not be written."}"
                }
                showBackupNotice = true
            }
        }
    }


    var scale by remember(timeline.id) { mutableFloatStateOf(1f) }
    var offset by remember(timeline.id) { mutableStateOf(Offset.Zero) }
    var selectedDateText by rememberSaveable(timeline.id) { mutableStateOf<String?>(null) }
    val selectedDate = selectedDateText?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    var selectedMonthText by rememberSaveable(timeline.id) { mutableStateOf<String?>(null) }
    val selectedMonth = selectedMonthText?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
    var columns by remember(timeline.id) { mutableIntStateOf(timeline.columns.coerceIn(1, 6)) }
    val first = YearMonth.parse(timeline.first)
    val last = YearMonth.parse(timeline.last)
    val count = (((last.year - first.year) * 12) + last.monthValue - first.monthValue + 1).coerceIn(1, 240)
    val holidayCache = remember(timeline.first,timeline.last) { (0 until count).flatMap { i -> val month=first.plusMonths(i.toLong()); (1..month.lengthOfMonth()).map { month.atDay(it) } }.associateWith { holidayLabels(it) } }
    var noteDates by remember(timeline.id) { mutableStateOf(noteDateSet(prefs)) }
    var noteContent by remember(timeline.id) { mutableStateOf(loadNoteContent(prefs)) }
    var photoContent by remember(timeline.id) { mutableStateOf(loadPhotoContent(prefs)) }
    var photoBitmaps by remember(timeline.id) { mutableStateOf<Map<LocalDate,Bitmap>>(emptyMap()) }
    var photoIndexByDate by remember(timeline.id) { mutableStateOf<Map<LocalDate,Int>>(emptyMap()) }

    var pngExporting by remember { mutableStateOf(false) }
    var pngProgress by remember { mutableIntStateOf(0) }
    var pngExportJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var showPngQualityWarning by remember { mutableStateOf(false) }
    val exportTimelinePngLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (uri != null) {
            pngExportJob = backupScope.launch {
                pngExporting = true
                pngProgress = 0
                try {
                    withContext(Dispatchers.IO) {
                        TimelinePngExporter.export(
                            context,
                            TimelinePngExporter.ExportTimeline(timeline.id,timeline.name,timeline.first,timeline.last,columns),
                            uri,
                            photoIndexByDate.mapKeys { it.key.toString() }
                        ) { progress ->
                            android.os.Handler(android.os.Looper.getMainLooper()).post { pngProgress = progress }
                        }
                    }
                    backupNotice = "Timeline PNG exported successfully."
                    showBackupNotice = true
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                    backupNotice = "PNG export cancelled. No image was written."
                    showBackupNotice = true
                } catch (error: Exception) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                    backupNotice = "PNG export failed: ${error.message ?: "The image could not be written."}"
                    showBackupNotice = true
                } finally {
                    pngExporting = false
                    pngExportJob = null
                }
            }
        }
    }
    val monthRenderCache = remember(timeline.id) { MonthRenderCache() }
    var renderRevision by remember(timeline.id) { mutableIntStateOf(0) }
    var photoRefreshRequest by remember(timeline.id) { mutableStateOf<Pair<LocalDate,Int>?>(null) }
    var showDayOptions by remember { mutableStateOf(false) }
    var showDayCellEdit by rememberSaveable(timeline.id) { mutableStateOf(false) }
    var editingEventId by remember { mutableStateOf<Long?>(null) }
    var confirmDeleteEvent by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var themeChoice by remember { mutableStateOf(appTheme) }
    var titleSize by remember(timeline.id) { mutableFloatStateOf(prefs.getFloat("title_size", 30f)) }
    var showTitleOptions by remember { mutableStateOf(false) }
    var titleSizeMenu by remember { mutableStateOf(false) }
    var dateShape by remember { mutableStateOf("none") }
    var dateShapeColor by remember { mutableIntStateOf(0xFFD63B35.toInt()) }
    var dateShapeFill by remember { mutableStateOf(false) }
    var dateBackgroundColor by remember { mutableIntStateOf(0) }
    var dayOptionsTab by remember { mutableIntStateOf(0) }
    var cfgCols by remember { mutableStateOf(columns.toString()) }
    var renameDraft by remember { mutableStateOf(timeline.name) }
    var showRenameValidation by remember { mutableStateOf(false) }
    var renameValidationMessage by remember { mutableStateOf("") }
    var events by remember(timeline.id) { mutableStateOf(readEvents(prefs.getString("events", "[]") ?: "[]")) }
    var showEvent by rememberSaveable(timeline.id) { mutableStateOf(false) }
    var eventName by rememberSaveable(timeline.id) { mutableStateOf("") }
    var eventStart by remember { mutableStateOf("") }
    var eventEnd by remember { mutableStateOf("") }
    var eventStartField by remember { mutableStateOf(TextFieldValue("")) }
    var eventEndField by remember { mutableStateOf(TextFieldValue("")) }
    var showEventValidation by remember { mutableStateOf(false) }
    var eventValidationMessage by remember { mutableStateOf("") }
    fun setEventDates(start:String,end:String) { val sd=start.filter{it.isDigit()}.take(8);val ed=end.filter{it.isDigit()}.take(8);eventStart=formatDateDigits(sd);eventEnd=formatDateDigits(ed);eventStartField=TextFieldValue(sd,selection=TextRange(sd.length));eventEndField=TextFieldValue(ed,selection=TextRange(ed.length)) }
    var eventColor by remember { mutableIntStateOf(0) }
    LaunchedEffect(noteContent,noteDates,photoContent,photoBitmaps,events,appTheme) {
        // Month content is cached independently from the transient selected-day outline.
        // Clear synchronously when actual rendered content changes, then invalidate Canvas.
        monthRenderCache.clear()
        renderRevision++
    }
    val colors = (listOf(0xFF7350B4.toInt(),0xFF237DBE.toInt(),0xFF28915A.toInt(),0xFFD27D23.toInt(),0xFFC3414B.toInt(),0xFF202020.toInt(),0xFF777777.toInt(),0xFFE05A5A.toInt(),0xFFFF8A65.toInt(),0xFFFFC857.toInt(),0xFF8BC34A.toInt(),0xFF4DB6AC.toInt(),0xFF4FC3F7.toInt(),0xFF7986CB.toInt(),0xFFBA68C8.toInt(),0xFFF48FB1.toInt(),0xFFFFCDD2.toInt(),0xFFFFE0B2.toInt(),0xFFFFF9C4.toInt(),0xFFDCEDC8.toInt(),0xFFB2DFDB.toInt(),0xFFB3E5FC.toInt(),0xFFC5CAE9.toInt(),0xFFE1BEE7.toInt(),0xFFF8BBD0.toInt())+events.map{it.color}).distinct()

    var viewportSize by remember(timeline.id) { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var scrollbarSize by remember(timeline.id) { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var verticalScrollbarSize by remember(timeline.id) { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val density=androidx.compose.ui.platform.LocalDensity.current
    val barMonthHeight=38f*7f+34f
    val barRows=(count+columns-1)/columns
    val gridWidth=columns*(44f*7f+48f)-48f
    val gridHeight=barRows*(barMonthHeight+24f)-24f
    val gridLeft=44f*7f
    val gridTop=barMonthHeight/2f+72f
    val topMarginY=110f
    val bottomMarginY=38f
    val verticalContent=(gridHeight+topMarginY+bottomMarginY)*scale
    val horizontalContent=(gridWidth+88f)*scale
    val minOffsetX=viewportSize.width.toFloat()-(gridLeft+gridWidth+44f)*scale
    val maxOffsetX=-(gridLeft-44f)*scale
    val minOffsetY=viewportSize.height.toFloat()-(gridTop+gridHeight+bottomMarginY)*scale
    val maxOffsetY=-(gridTop-topMarginY)*scale
    val horizontalRange=(maxOffsetX-minOffsetX).coerceAtLeast(0f)
    val verticalRange=(maxOffsetY-minOffsetY).coerceAtLeast(0f)
    val verticalThumb=if(verticalScrollbarSize.height>0&&verticalContent.isFinite()&&verticalContent>0f)(verticalScrollbarSize.height.toFloat()/verticalContent).coerceIn(0.035f,1f) else 1f
    val horizontalTrackWidth=scrollbarSize.width.toFloat().coerceAtLeast(1f)
    val minThumbFraction=(48f*density.density/horizontalTrackWidth).coerceIn(0f,1f)
    val horizontalThumb=if(scrollbarSize.width>0&&horizontalContent.isFinite()&&horizontalContent>0f)(scrollbarSize.width.toFloat()/horizontalContent).coerceIn(minThumbFraction,1f) else 1f
    val verticalThumbPos=if(verticalRange.isFinite()&&verticalRange>0f&&offset.y.isFinite())((maxOffsetY-offset.y)/verticalRange).coerceIn(0f,1f) else 0f
    val horizontalThumbPos=if(horizontalRange.isFinite()&&horizontalRange>0f&&offset.x.isFinite())((maxOffsetX-offset.x)/horizontalRange).coerceIn(0f,1f) else 0f
    LaunchedEffect(photoContent) {
        val loaded=withContext(Dispatchers.IO) { photoContent.mapNotNull { (date,uris) -> val index=(photoIndexByDate[date]?:0).coerceIn(0,uris.lastIndex); decodePhotoThumbnail(context,uris[index])?.let { date to it } }.toMap() }
        photoBitmaps=loaded
    }
    LaunchedEffect(photoRefreshRequest) {
        val request=photoRefreshRequest
        if(request!=null){
            val uri=photoContent[request.first]?.getOrNull(request.second)
            val bitmap=withContext(Dispatchers.IO){uri?.let{decodePhotoThumbnail(context,it)}}
            photoBitmaps=if(bitmap==null)photoBitmaps-request.first else photoBitmaps+(request.first to bitmap)
        }
    }
    var dirty by remember(timeline.id) { mutableStateOf(false) }
    var showLeavePrompt by remember { mutableStateOf(false) }
    var saveStatus by remember { mutableStateOf("All edits saved") }
    fun saveNow() { prefs.edit().commit(); dirty=false; saveStatus="All edits saved" }
    LaunchedEffect(dirty) { if(dirty) { delay(30_000); prefs.edit().commit(); dirty=false; saveStatus="All edits saved" } }
    fun requestLeave() { saveNow(); showLeavePrompt=false; onBack() }
    fun shiftBoard(dx:Float,dy:Float) {
        val mw=44f*7f;val mh=38f*7f+34f;val gap=48f;val rows=(count+columns-1)/columns
        val gridW=(columns*(mw+gap)-gap)*scale;val gridH=(rows*(mh+24f)-24f)*scale
        val left=mw*scale;val top=(mh/2f+72f)*scale
        val borderX=44f*scale;val topBorderY=110f*scale;val bottomBorderY=38f*scale
        val minX=viewportSize.width-(left+gridW+borderX);val maxX=-(left-borderX)
        val minY=viewportSize.height-(top+gridH+bottomBorderY);val maxY=-(top-topBorderY)
        offset=Offset(if(gridW+2f*borderX<=viewportSize.width)(viewportSize.width-(gridW+2f*borderX))/2f-(left-borderX) else (offset.x+dx).coerceIn(minX,maxX),if(gridH+topBorderY+bottomBorderY<=viewportSize.height)(viewportSize.height-(gridH+topBorderY+bottomBorderY))/2f-(top-topBorderY) else (offset.y+dy).coerceIn(minY,maxY))
    }
    fun zoomBoardAt(factor:Float, center:Offset) {
        if (viewportSize.width <= 0 || viewportSize.height <= 0 || scale <= 0f) return
        val oldScale=scale
        val newScale=(oldScale*factor).coerceIn(0.75f,48f)
        var next=center-(center-offset)*(newScale/oldScale)
        val mw=44f*7f;val mh=38f*7f+34f;val gap=48f;val heading=72f
        val rows=(count+columns-1)/columns
        val sw=columns*(mw+gap)-gap;val sh=rows*(mh+24f)-24f
        val vw=viewportSize.width.toFloat();val vh=viewportSize.height.toFloat()
        val left=mw;val top=mh/2f+heading
        val borderX=44f;val topBorderY=110f;val bottomBorderY=38f
        next=Offset(
            if((sw+2f*borderX)*newScale<=vw)(vw-(sw+2f*borderX)*newScale)/2f-(left-borderX)*newScale
            else next.x.coerceIn(vw-(left+sw+borderX)*newScale,-(left-borderX)*newScale),
            if((sh+topBorderY+bottomBorderY)*newScale<=vh)(vh-(sh+topBorderY+bottomBorderY)*newScale)/2f-(top-topBorderY)*newScale
            else next.y.coerceIn(vh-(top+sh+bottomBorderY)*newScale,-(top-topBorderY)*newScale)
        )
        offset=next
        scale=newScale
    }
    BackHandler { requestLeave() }
    val boardBg = if(appTheme=="dark") Color(0xFF55585D) else Color.White
    val deadSpaceBg = if(appTheme=="dark") Color(0xFF35383D) else Color(0xFFE3E6E9)
    val barBg = if(appTheme=="dark") Color(0xFF30343A) else Color(0xFF34495E)
    val gridColor = if(appTheme=="dark") android.graphics.Color.rgb(160,165,171) else android.graphics.Color.LTGRAY
    Column(Modifier.fillMaxSize().background(boardBg)) {
        Surface(color=barBg, modifier=Modifier.fillMaxWidth().height(54.dp).zIndex(5f).clipToBounds(), tonalElevation=4.dp) {
        Row(Modifier.fillMaxSize().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick={requestLeave()},contentPadding=PaddingValues(horizontal=8.dp)){Text("‹ Back",fontSize=17.sp,color=Color.White)}
            Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Text(timeline.name,fontSize=16.sp,fontWeight=FontWeight.SemiBold,color=Color.White,maxLines=1)}
            TextButton(onClick={eventName="";setEventDates((selectedDate?:first.atDay(1)).toString(),(selectedDate?:first.atDay(1)).toString());eventColor=0;editingEventId=null;showEvent=true},contentPadding=PaddingValues(horizontal=8.dp)){Text("+ Event",fontSize=16.sp,color=Color.White)}
            TextButton(onClick={themeChoice=appTheme;cfgCols=columns.toString();showSettings=true},contentPadding=PaddingValues(horizontal=6.dp)){Text("⚙",fontSize=22.sp,color=Color.White)}
        }
        }

        Row(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
        Box(Modifier.weight(1f).fillMaxHeight().background(deadSpaceBg).clipToBounds()
            .onSizeChanged { viewportSize=it }
            .pointerInput(columns,count) {
                detectTransformGestures { center,pan,zoom,_ ->
                    val s=(scale*zoom).coerceIn(0.75f,48f)
                    var next=center-(center-offset)*(s/scale)+pan
                    val mw=44f*7f;val mh=38f*7f+34f;val gap=48f;val heading=72f
                    val rows=(count+columns-1)/columns
                    val sw=columns*(mw+gap)-gap;val sh=rows*(mh+24f)-24f;val vw=viewportSize.width.toFloat();val vh=viewportSize.height.toFloat()
                    val left=mw;val top=mh/2f+heading
                    val borderX=44f;val topBorderY=110f;val bottomBorderY=38f
                    next=Offset(if((sw+2f*borderX)*s<=vw)(vw-(sw+2f*borderX)*s)/2f-(left-borderX)*s else next.x.coerceIn(vw-(left+sw+borderX)*s,-(left-borderX)*s),if((sh+topBorderY+bottomBorderY)*s<=vh)(vh-(sh+topBorderY+bottomBorderY)*s)/2f-(top-topBorderY)*s else next.y.coerceIn(vh-(top+sh+bottomBorderY)*s,-(top-topBorderY)*s))
                    offset=next;scale=s
                }
            }
            .pointerInput(scale,offset,columns,selectedDate,events){
                detectTapGestures(onDoubleTap={tap->zoomBoardAt(1.5f,tap)},onTap={tap->
                    val xm=44f*7f;val ym=(38f*7f+34f)/2f;val heading=72f;val pt=(tap-offset)/scale-Offset(xm,ym)
                    if(pt.y in 0f..heading)return@detectTapGestures
                    val cw=44f;val ch=38f;val mw=cw*7;val mh=ch*7+34f;val gap=48f
                    val ly=pt.y-heading;val col=floor(pt.x/(mw+gap)).toInt();val row=floor(ly/(mh+24f)).toInt();val idx=row*columns+col
                    if(idx in 0 until count&&col in 0 until columns&&row>=0){
                        val x=pt.x-col*(mw+gap);val y=ly-row*(mh+24f);val month=first.plusMonths(idx.toLong())
                        if(x>=0&&x<mw&&y>=0&&y<34f){selectedMonthText=month.toString();selectedDateText=null}
                        else{val gy=y-34f;val day=floor(gy/ch).toInt()*7+floor(x/cw).toInt()-(month.atDay(1).dayOfWeek.value%7)+1
                            if(x>=0&&x<mw&&gy>=0&&gy<ch*6&&day in 1..month.lengthOfMonth()){
                                val date=month.atDay(day)
                                selectedDateText=date.toString();selectedMonthText=null
                                renderRevision++
                                val dayPhotos=photoContent[date].orEmpty()
                                val tapCellY=gy%ch
                                val tapEventCount=events.count{date>=it.start&&date<=it.end}
                                val tapScale=when{scale<1.25f->1f;scale<2.4f->2f;scale<3f->3f;scale<=4f->4f;scale<=8f->8f;scale<=16f->16f;scale<=32f->32f;else->48f}
                                val tapStroke=4.5f/tapScale.pow(.35f)
                                val tapGap=tapStroke+0.15f/tapScale.pow(.15f)
                                val photoBottom=photoZoneBottomOffset(ch,tapStroke,tapGap,tapEventCount)
                                if(x%cw in 2f..17.2f&&tapCellY>=16f&&tapCellY<photoBottom&&dayPhotos.size>1){val current=photoIndexByDate[date]?:0;val next=(current+1)%dayPhotos.size;photoIndexByDate=photoIndexByDate+(date to next);photoRefreshRequest=date to next}
                            }
                        }
                    }
                },onLongPress={press->
                    val xm=44f*7f;val ym=(38f*7f+34f)/2f;val heading=72f;val pt=(press-offset)/scale-Offset(xm,ym)
                    if(pt.y in 0f..heading){showTitleOptions=true;return@detectTapGestures}
                    val cw=44f;val ch=38f;val mw=cw*7;val mh=ch*7+34f;val gap=48f
                    val ly=pt.y-heading;val col=floor(pt.x/(mw+gap)).toInt();val row=floor(ly/(mh+24f)).toInt();val idx=row*columns+col
                    if(idx in 0 until count&&col in 0 until columns&&row>=0){
                        val x=pt.x-col*(mw+gap);val y=ly-row*(mh+24f);val month=first.plusMonths(idx.toLong());val gy=y-34f
                        val day=floor(gy/ch).toInt()*7+floor(x/cw).toInt()-(month.atDay(1).dayOfWeek.value%7)+1
                        if(x>=0&&x<mw&&gy>=0&&gy<ch*6&&day in 1..month.lengthOfMonth()){
                            val date=month.atDay(day)
                            val activeEvents=orderedEventsForDay(events,date)
                            val eventRenderScale=when { scale<1.25f->1f; scale<2.4f->2f; scale<3f->3f; scale<=4f->4f; scale<=8f->8f; scale<=16f->16f; scale<=32f->32f; else->48f }
                            val eventStroke=4.5f/eventRenderScale.coerceAtLeast(1f).pow(.35f)
                            val eventLaneGap=eventStroke+0.15f/eventRenderScale.coerceAtLeast(1f).pow(.15f)
                            val eventDaySlot=(month.atDay(1).dayOfWeek.value%7)+day-1
                            val eventCellY=34f+(eventDaySlot/7)*ch
                            val hitLane=activeEvents.mapIndexed{lane,event->lane to (eventCellY+ch-eventStroke/2f-0.35f-lane*eventLaneGap)}
                                .minByOrNull{ kotlin.math.abs(y-it.second) }
                            val matchedEvent=hitLane?.takeIf{ kotlin.math.abs(y-it.second)<=maxOf(eventStroke*1.7f,3.5f) }?.let{activeEvents.getOrNull(it.first)}
                            if(matchedEvent!=null){
                                selectedDateText=date.toString();selectedMonthText=null
                                editingEventId=matchedEvent.id
                                eventName=matchedEvent.title
                                setEventDates(matchedEvent.start.toString(),matchedEvent.end.toString())
                                eventColor=colors.indexOf(matchedEvent.color).coerceAtLeast(0)
                                showEvent=true
                                return@detectTapGestures
                            }
                            selectedDateText=date.toString();selectedMonthText=null
                            val rawShape=prefs.getString("date_shape_$date",null)
                            if(rawShape!=null)runCatching{val shapeObject=JSONObject(rawShape);dateShape=shapeObject.optString("shape","none");dateShapeColor=shapeObject.optInt("color",0xFFD63B35.toInt());dateShapeFill=shapeObject.optBoolean("fill",false)}else{dateShape="none";dateShapeFill=false}
                            dateBackgroundColor=prefs.getInt("day_background_$date",0)
                            dayOptionsTab=0
                            showDayOptions=false
                            showDayCellEdit=true
                        }
                    }
                })
            }) {
            Canvas(Modifier.fillMaxSize()) {
                // Reading this state in the draw scope schedules a fresh frame after async photo decode/cache changes.
                val redrawVersion = renderRevision
                var c = drawContext.canvas.nativeCanvas
                val txt = android.graphics.Paint(193).apply { color = if(appTheme=="dark") android.graphics.Color.WHITE else android.graphics.Color.BLACK; textSize = 13f; textScaleX=1f; letterSpacing=0.015f }
                val small = android.graphics.Paint(193).apply { color = if(appTheme=="dark") android.graphics.Color.WHITE else android.graphics.Color.DKGRAY; textSize = 10f; textScaleX=1f; letterSpacing=0.015f }
                val grid = android.graphics.Paint(3).apply { color = gridColor; style = android.graphics.Paint.Style.STROKE; strokeWidth = 1f }
                val blueFill = android.graphics.Paint(3).apply { color = if(appTheme=="dark") android.graphics.Color.rgb(70,92,118) else android.graphics.Color.rgb(222,238,255) }
                val blueBorder = android.graphics.Paint(3).apply { color = if(appTheme=="dark") android.graphics.Color.rgb(105,185,255) else android.graphics.Color.rgb(25,105,190); style = android.graphics.Paint.Style.STROKE; strokeWidth = 2.5f }
                val goldFill = android.graphics.Paint(3).apply { color = if(appTheme=="dark") android.graphics.Color.rgb(93,78,49) else android.graphics.Color.rgb(255,248,225) }
                val goldBorder = android.graphics.Paint(3).apply { color = if(appTheme=="dark") android.graphics.Color.rgb(222,178,88) else android.graphics.Color.rgb(190,125,25); style = android.graphics.Paint.Style.STROKE; strokeWidth = 3f }
                val marker = android.graphics.Paint(3).apply { color = android.graphics.Color.rgb(40,145,90) }
                val textFlags = android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.SUBPIXEL_TEXT_FLAG or android.graphics.Paint.LINEAR_TEXT_FLAG
                val holidayPaint = android.text.TextPaint(textFlags).apply { color=if(appTheme=="dark")android.graphics.Color.WHITE else android.graphics.Color.BLACK; textSize=3.7f; textScaleX=1f; letterSpacing=0.02f; textAlign=android.graphics.Paint.Align.LEFT; typeface=android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.NORMAL) }
                val holidayEmojiPaint = android.text.TextPaint(textFlags).apply { color=if(appTheme=="dark")android.graphics.Color.WHITE else android.graphics.Color.BLACK; textSize=4.7f; textScaleX=1f; letterSpacing=0f; textAlign=android.graphics.Paint.Align.LEFT }
                val photoPaint = android.graphics.Paint(3).apply { isFilterBitmap=true; isAntiAlias=true }
                val dateNumberPaint=android.text.TextPaint(textFlags).apply{textSize=8.6f;textScaleX=1f;letterSpacing=0f;textAlign=android.graphics.Paint.Align.CENTER;typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)}
                 val notePaint = android.text.TextPaint(textFlags).apply {
                    color = if(appTheme=="dark") android.graphics.Color.WHITE else android.graphics.Color.rgb(45, 55, 65)
                    textScaleX = 1f
                    letterSpacing = 0.025f
                    textSize = 7.2f
                    typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
                }
                val eventPaint = android.graphics.Paint(3).apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
                val eventTitlePaint = android.graphics.Paint(textFlags).apply {
                    textScaleX = 1f
                    letterSpacing = 0.025f
                    style = android.graphics.Paint.Style.FILL
                    textSize = 7.5f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                }
                val xMargin=44f*7f;val yMargin=(38f*7f+34f)/2f;val heading=72f
                c.save();c.translate(offset.x,offset.y);c.scale(scale,scale)
                val paperBoardWidth=columns*(44f*7f+48f)-48f
                val boardHeight=heading+((count+columns-1)/columns)*(38f*7f+34f+24f)-24f
                val paper=android.graphics.Paint(3).apply{color=if(appTheme=="dark")android.graphics.Color.rgb(85,88,93) else android.graphics.Color.WHITE}
                c.drawRect(0f,0f,2f*xMargin+paperBoardWidth,2f*yMargin+boardHeight,paper)
                c.translate(xMargin,yMargin)
                val cw=44f;val ch=38f;val mw=cw*7;val mh=ch*7+34f;val gap=48f
                val boardWidth=columns*(mw+gap)-gap
                val headingPaint=android.graphics.Paint(3).apply{color=if(appTheme=="dark")android.graphics.Color.WHITE else android.graphics.Color.rgb(35,35,35);textSize=titleSize;textScaleX=1f;textAlign=android.graphics.Paint.Align.CENTER;typeface=android.graphics.Typeface.create("serif",android.graphics.Typeface.NORMAL)}
                c.drawText(timeline.name,boardWidth/2f,42f,headingPaint)
                val tilePaint=android.graphics.Paint(3).apply{isFilterBitmap=true;isAntiAlias=true}
                val lodScale=when { scale<1.25f->1; scale<2.4f->2; scale<3f->3; scale<=4f->4; scale<=8f->8; scale<=16f->16; scale<=32f->32; else->48 }
                for (i in 0 until count) {
                    val m = first.plusMonths(i.toLong()); val col = i % columns; val row = i / columns
                    val l=col*(mw+gap);val t=heading+row*(mh+24f)
                    // Work only on the visible part of each month. Each month is an independent
                    // recorded image block; its screen-sized raster tiles are cached by zoom level.
                    val visibleLeft=((0f-offset.x)/scale-xMargin-l).coerceAtLeast(0f)
                    val visibleTop=((0f-offset.y)/scale-yMargin-t).coerceAtLeast(0f)
                    val visibleRight=((viewportSize.width.toFloat()-offset.x)/scale-xMargin-l).coerceAtMost(mw)
                    val visibleBottom=((viewportSize.height.toFloat()-offset.y)/scale-yMargin-t).coerceAtMost(mh)
                    if(visibleRight>visibleLeft && visibleBottom>visibleTop) {
                        var picture=monthRenderCache.getPicture(m,lodScale)
                        if(picture==null) {
                            picture=android.graphics.Picture()
                            val oldCanvas=c
                            val recording=picture.beginRecording(mw.roundToInt().coerceAtLeast(1),mh.roundToInt().coerceAtLeast(1))
                            c=recording
                            c.translate(-l,-t)
                            val renderScale=lodScale.toFloat()
                                                txt.textSize = 17f; c.drawText(m.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + m.year,l,t+20,txt)
                                                txt.textSize = 10f
                                                listOf("Sun","Mon","Tue","Wed","Thu","Fri","Sat").forEachIndexed { d,s -> c.drawText(s,l+d*cw+3,t+31,small) }
                                                for (w in 0..5) for (d in 0..6) c.drawRect(l+d*cw,t+34+w*ch,l+(d+1)*cw,t+34+(w+1)*ch,grid)
                                                val off = m.atDay(1).dayOfWeek.value % 7
                                                for (d in 1..m.lengthOfMonth()) {
                                                    val date=m.atDay(d); val slot=off+d-1; val x=l+(slot%7)*cw; val y=t+34+(slot/7)*ch
                                                    val cellBackground=prefs.getInt("day_background_$date",0)
                                                    if(cellBackground!=0) {
                                                        val backgroundPaint=android.graphics.Paint(3).apply{color=cellBackground;style=android.graphics.Paint.Style.FILL}
                                                        c.drawRect(x+0.35f,y+0.35f,x+cw-0.35f,y+ch-0.35f,backgroundPaint)
                                                    }
                                                    val shapeRaw=prefs.getString("date_shape_$date",null)
                                                    val numberPaint=dateNumberPaint
                                                    // The decorative shape is painted first on its own lower layer. It may
                                                     // extend beyond the number's small text area; later calendar content
                                                     // (number, holidays, photo, diary) is drawn above it.
                                                     val cx=x+7f;val cy=y+7f;val baseline=cy+3.0f
                                                    if(shapeRaw!=null) runCatching {
                                                        val so=JSONObject(shapeRaw);val sh=so.optString("shape","none");val fill=so.optBoolean("fill",false);val color=so.optInt("color",0xFFD63B35.toInt())
                                                        val sc=android.graphics.Paint(3).apply{this.color=color;style=if(fill)android.graphics.Paint.Style.FILL else android.graphics.Paint.Style.STROKE;strokeWidth=1.5f}
                                                        val rr=when(sh){"star"->11.2f;"square","hexagon"->8.1f;else->8.8f}
                                                        when(sh) {
                                                            "circle"->c.drawCircle(cx,cy,rr,sc)
                                                            "square"->c.drawRect(cx-rr,cy-rr,cx+rr,cy+rr,sc)
                                                            "triangle"->{val lift=1.5f;val p=android.graphics.Path().apply{moveTo(cx,cy-rr-lift);lineTo(cx+rr,cy+rr-lift);lineTo(cx-rr,cy+rr-lift);close()};c.drawPath(p,sc)}
                                                            "hexagon"->{val p=android.graphics.Path();for(k in 0..5){val angle=Math.PI/3*k;val px=cx+(rr*cos(angle)).toFloat();val py=cy+(rr*sin(angle)).toFloat();if(k==0)p.moveTo(px,py)else p.lineTo(px,py)};p.close();c.drawPath(p,sc)}
                                                            "star"->{val p=android.graphics.Path();for(k in 0..9){val angle=Math.PI/5*k-Math.PI/2;val rad=if(k%2==0)rr else rr*.45f;val px=cx+(rad*cos(angle)).toFloat();val py=cy+(rad*sin(angle)).toFloat();if(k==0)p.moveTo(px,py)else p.lineTo(px,py)};p.close();c.drawPath(p,sc)}
                                                        }
                                                        val lum=.299*android.graphics.Color.red(color)+.587*android.graphics.Color.green(color)+.114*android.graphics.Color.blue(color)
                                                        numberPaint.color=if(fill){if(lum<145)android.graphics.Color.WHITE else android.graphics.Color.BLACK}else if(appTheme=="dark")android.graphics.Color.WHITE else android.graphics.Color.BLACK
                                                    }.also { if(it.isFailure) numberPaint.color=if(appTheme=="dark")android.graphics.Color.WHITE else android.graphics.Color.BLACK }
                                                    else numberPaint.color=if(appTheme=="dark")android.graphics.Color.WHITE else android.graphics.Color.BLACK
                                                    c.drawText("%02d".format(d),cx,baseline,numberPaint)
                                                    val disabledHolidayJson=prefs.getString("disabled_holidays_$date","[]") ?: "[]"
                                                    val disabledHolidaySet=runCatching{val a=JSONArray(disabledHolidayJson);(0 until a.length()).map{a.getString(it)}.toSet()}.getOrDefault(emptySet())
                                                    val holidayLines=holidayCache[date].orEmpty().filterNot{it in disabledHolidaySet}
                                                    holidayPaint.color=if(appTheme=="dark")android.graphics.Color.WHITE else android.graphics.Color.BLACK
                                                    holidayEmojiPaint.color=holidayPaint.color
                                                    val holidayRowsNeeded=holidayLines.fold(0) { total, label -> total + (if(label.contains(" · ")) 2 else 1) }
                                                    val holidayScale=if(holidayRowsNeeded>0) minOf(1f,8f/(holidayRowsNeeded*5.3f)) else 1f
                                                    c.save()
                                                    c.clipRect(x,y+0.5f,x+cw,y+15f)
                                                    c.scale(holidayScale,holidayScale,x+12f,y+7f)
                                                    var holidayRow=0
                                                    holidayLines.forEach { label ->
                                                        // All holiday and seasonal labels share one anchor immediately
                                                        // after the two-digit date. The text is fitted to the remaining
                                                        // width of this day cell so it cannot bleed into its neighbour.
                                                        val holidayStartX = 12f
                                                        if(label.contains(" · ")) {
                                                            val halves=label.split(" · ",limit=2)
                                                            val first=halves[0].trim()
                                                            val emoji=first.substringBefore(" ")
                                                            val words=first.substringAfter(" ", "")
                                                            val second=halves.getOrElse(1){""}
                                                            holidayEmojiPaint.textSize=4.7f
                                                            holidayEmojiPaint.textScaleX=1f
                                                            holidayPaint.textAlign=android.graphics.Paint.Align.LEFT
                                                            holidayPaint.textSize=3.5f
                                                            holidayPaint.textScaleX=1f
                                                            holidayPaint.letterSpacing=0.02f
                                                            val emojiWidth=holidayEmojiPaint.measureText(emoji)
                                                            val firstAvailable=(cw-holidayStartX-emojiWidth-2f).coerceAtLeast(1f)
                                                            var size=3.5f
                                                            holidayPaint.textSize=size
                                                            while(size>1.0f&&holidayPaint.measureText(words)>firstAvailable){size-=0.15f;holidayPaint.textSize=size}
                                                            val fittedWords=android.text.TextUtils.ellipsize(words,holidayPaint,firstAvailable,android.text.TextUtils.TruncateAt.END).toString()
                                                            val base=y+7f+holidayRow*5.3f
                                                            c.drawText(emoji,x+holidayStartX,base,holidayEmojiPaint)
                                                            c.drawText(fittedWords,x+holidayStartX+emojiWidth+2f,base,holidayPaint)
                                                            holidayRow++
                                                            val secondAvailable=(cw-holidayStartX-2f).coerceAtLeast(1f)
                                                            holidayPaint.textSize=3.5f
                                                            while(holidayPaint.textSize>1.0f&&holidayPaint.measureText(second)>secondAvailable)holidayPaint.textSize-=0.15f
                                                            val fittedSecond=android.text.TextUtils.ellipsize(second,holidayPaint,secondAvailable,android.text.TextUtils.TruncateAt.END).toString()
                                                            c.drawText(fittedSecond,x+holidayStartX,y+7f+holidayRow*5.3f,holidayPaint)
                                                            holidayRow++
                                                        } else {
                                                            val emoji=label.substringBefore(" ")
                                                            val words=label.substringAfter(" ","")
                                                            holidayEmojiPaint.textSize=4.7f
                                                            holidayEmojiPaint.textScaleX=1f
                                                            holidayPaint.textAlign=android.graphics.Paint.Align.LEFT
                                                            holidayPaint.textSize=3.7f
                                                            holidayPaint.textScaleX=1f
                                                            holidayPaint.letterSpacing=0.02f
                                                            val emojiWidth=holidayEmojiPaint.measureText(emoji)
                                                            val available=(cw-holidayStartX-emojiWidth-2f).coerceAtLeast(1f)
                                                            var size=3.7f
                                                            while(size>1.0f&&holidayPaint.measureText(words)>available){size-=0.2f;holidayPaint.textSize=size}
                                                            val fittedWords=android.text.TextUtils.ellipsize(words,holidayPaint,available,android.text.TextUtils.TruncateAt.END).toString()
                                                            val base=y+7f+holidayRow*5.3f
                                                            c.drawText(emoji,x+holidayStartX,base,holidayEmojiPaint)
                                                            c.drawText(fittedWords,x+holidayStartX+emojiWidth+2f,base,holidayPaint)
                                                            holidayRow++
                                                        }
                                                    }
                                                    c.restore()
                                                    val entries=noteContent[date].orEmpty().firstOrNull().orEmpty()
                                                    val activeCount=events.count{date>=it.start&&date<=it.end}
                                                    val es=4.5f/renderScale.coerceAtLeast(1f).pow(.35f)
                                                    val eg=es+0.45f/renderScale.coerceAtLeast(1f).pow(.15f)
                                                    val diaryBottom=photoZoneBottomOffset(ch,es,eg,activeCount)
                                                    // Keep the photo immediately below the date/holiday header and
                                                    // extend it to the event-lane boundary. Date decorations reserve
                                                    // the space they actually occupy, rather than forcing every photo
                                                    // to start at the same unnecessarily low position.
                                                    // Photos occupy a fixed zone below the date/holiday header.
                                                    // The photo is drawn after the decoration, so a large sticker
                                                    // never steals height from the thumbnail.
                                                    val photoZoneTop = y + 16f
                                                    val photoZoneBottom = y + diaryBottom
                                                    val contentTop = photoZoneTop
                                                    val contentBottom = photoZoneBottom
                                                    val photoBox=android.graphics.RectF(x+2f,contentTop,x+17.2f,contentBottom)
                                                    val bitmap=photoBitmaps[date]
                                                    if(bitmap!=null&&photoBox.height()>3f){
                                                        // Portrait images always remain whole. Landscape images are
                                                        // cropped only when there is no event lane; with event lanes
                                                        // the reduced zone shows the complete image top-to-bottom.
                                                        val showWholeImage=bitmap.width<=bitmap.height
                                                        val widthRatio=photoBox.width()/bitmap.width.toFloat()
                                                        val heightRatio=photoBox.height()/bitmap.height.toFloat()
                                                        val ratio=if(showWholeImage) minOf(widthRatio,heightRatio) else maxOf(widthRatio,heightRatio)
                                                        val dw=bitmap.width*ratio;val dh=bitmap.height*ratio
                                                        val dest=android.graphics.RectF(photoBox.centerX()-dw/2f,photoBox.centerY()-dh/2f,photoBox.centerX()+dw/2f,photoBox.centerY()+dh/2f)
                                                        c.save();c.clipRect(photoBox);c.drawBitmap(bitmap,null,dest,photoPaint);c.restore()
                                                    }
                                                    if(entries.isNotBlank()&&scale>=3f&&contentBottom>contentTop+1f){
                                                        val diaryLeft=x+19.2f;val diaryRight=x+cw-2f
                                                        val maxW=(diaryRight-diaryLeft).toInt().coerceAtLeast(4)
                                                        val maxH=(contentBottom-contentTop).toInt().coerceAtLeast(2)
                                                        var size=3.8f
                                                        var layout:android.text.StaticLayout
                                                        do {
                                                            notePaint.textSize=size;notePaint.textScaleX=1f;notePaint.letterSpacing=0.025f;notePaint.textAlign=android.graphics.Paint.Align.LEFT
                                                            layout=android.text.StaticLayout.Builder.obtain(entries,0,entries.length,notePaint,maxW)
                                                                .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL)
                                                                .setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE)
                                                                .setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE)
                                                                .setLineSpacing(size*0.12f,1.0f).setIncludePad(false).build()
                                                            if(layout.height<=maxH||size<=1.6f)break
                                                            size-=0.15f
                                                        } while(size>1.5f)
                                                        c.save();c.clipRect(diaryLeft,contentTop,diaryRight,contentBottom);c.translate(diaryLeft,contentTop);layout.draw(c);c.restore()
                                                    } else if(entries.isNotBlank() && contentBottom>contentTop+1f) {
                                                        // At overview zoom, replace the diary marker with a short printed preview.
                                                        // The complete diary layout remains visible at the existing close-zoom threshold.
                                                        val preview=entries.substringBefore('\n').trim()
                                                        notePaint.textSize=3.6f
                                                        notePaint.textScaleX=1f
                                                        notePaint.letterSpacing=0.015f
                                                        notePaint.textAlign=android.graphics.Paint.Align.LEFT
                                                        val previewWidth=(cw-21.2f).toInt().coerceAtLeast(4)
                                                        val fitted=android.text.TextUtils.ellipsize(preview,notePaint,previewWidth.toFloat(),android.text.TextUtils.TruncateAt.END).toString()
                                                        c.save()
                                                        c.clipRect(x+19.2f,contentTop,x+cw-2f,contentBottom)
                                                        c.drawText(fitted,x+19.2f,contentTop+4.2f,notePaint)
                                                        c.restore()
                                                    }
                            
                                                }
                            
                                                // Draw event tracks after the date cells so they cross the cell borders cleanly.
                                                // Lane order is stable, and stroke width reduces as the user zooms in.
                                                for (d in 1..m.lengthOfMonth()) {
                                                    val date = m.atDay(d)
                                                    val slot = off + d - 1
                                                    val x = l + (slot % 7) * cw
                                                    val y = t + 34 + (slot / 7) * ch
                                                    val activeEvents = orderedEventsForDay(events,date)
                                                    val stroke=4.5f/renderScale.coerceAtLeast(1f).pow(0.35f)
                                                    val laneGap=stroke+0.15f/renderScale.coerceAtLeast(1f).pow(0.15f)
                                                    activeEvents.forEachIndexed { lane, event ->
                                                        val yy = y + ch - stroke/2f - 0.35f - lane * laneGap
                                                        eventPaint.color = event.color; eventPaint.strokeWidth = stroke
                                                        c.drawLine(x, yy, x + cw, yy, eventPaint)
                                                        val firstVisibleDate=maxOf(event.start,m.atDay(1))
                                                        if(renderScale>=2.4f && event.title.isNotBlank() && date==firstVisibleDate) {
                                                            val weekEnd=date.plusDays((6-slot%7).toLong())
                                                            val segmentEnd=minOf(event.end,m.atEndOfMonth(),weekEnd)
                                                            val segmentDays=(segmentEnd.toEpochDay()-date.toEpochDay()+1).toInt().coerceAtLeast(1)
                                                            val segmentWidth=segmentDays*cw
                                                            val availableWidth=(segmentWidth-2f).coerceAtLeast(8f)
                                                            eventTitlePaint.textScaleX=1f;eventTitlePaint.letterSpacing=0.025f
                                                            eventTitlePaint.textAlign=android.graphics.Paint.Align.CENTER
                                                            eventTitlePaint.color=android.graphics.Color.WHITE;eventTitlePaint.style=android.graphics.Paint.Style.FILL
                                                            var titleSize=5.6f
                                                            eventTitlePaint.textSize=titleSize
                                                            while(titleSize>3.2f && eventTitlePaint.measureText(event.title)>availableWidth-5f) {
                                                                titleSize-=0.3f;eventTitlePaint.textSize=titleSize
                                                            }
                                                            val label=android.text.TextUtils.ellipsize(event.title,android.text.TextPaint(eventTitlePaint),(availableWidth-5f).coerceAtLeast(2f),android.text.TextUtils.TruncateAt.END).toString()
                                                            val centerX=x+segmentWidth/2f
                                                            // The final label pass below draws this above all event tracks.
                                                        }                        }
                                                }
                                            // Redraw labels after all event segments to prevent later line strokes from covering text.
                                            if(renderScale>=2.4f) {
                                                val monthOff=m.atDay(1).dayOfWeek.value%7
                                                for(day in 1..m.lengthOfMonth()) {
                                                    val date=m.atDay(day);val slot=monthOff+day-1;val x=l+(slot%7)*cw;val y=t+34+(slot/7)*ch
                                                    val activeEvents=orderedEventsForDay(events,date)
                                                    val stroke=4.5f/renderScale.coerceAtLeast(1f).pow(.35f);val laneGap=stroke+0.15f/renderScale.coerceAtLeast(1f).pow(.15f)
                                                    activeEvents.forEachIndexed{lane,event->if(event.title.isNotBlank()&&date==maxOf(event.start,m.atDay(1))){val weekEnd=date.plusDays((6-slot%7).toLong());val end=minOf(event.end,m.atEndOfMonth(),weekEnd);val days=(end.toEpochDay()-date.toEpochDay()+1).toInt().coerceAtLeast(1);val width=(days*cw-4f).coerceAtLeast(5f);eventTitlePaint.textAlign=android.graphics.Paint.Align.CENTER;eventTitlePaint.color=android.graphics.Color.WHITE;var size=3.4f;eventTitlePaint.textSize=size;while(size>2.2f&&eventTitlePaint.measureText(event.title)>width-2f){size-=.2f;eventTitlePaint.textSize=size};val label=android.text.TextUtils.ellipsize(event.title,android.text.TextPaint(eventTitlePaint),(width-2f).coerceAtLeast(2f),android.text.TextUtils.TruncateAt.END).toString();val yy=y+ch-stroke/2f-0.35f-lane*laneGap;c.drawText(label,x+days*cw/2f,yy+size*.34f,eventTitlePaint)}}
                                                }
                                            }
                            
                            picture.endRecording()
                            c=oldCanvas
                            monthRenderCache.putPicture(m,lodScale,picture)
                        }
                        val logicalTile=512f/lodScale.toFloat()
                        val firstTileX=floor(visibleLeft/logicalTile).toInt().coerceAtLeast(0)
                        val firstTileY=floor(visibleTop/logicalTile).toInt().coerceAtLeast(0)
                        val lastTileX=floor((visibleRight-0.001f).coerceAtLeast(0f)/logicalTile).toInt()
                        val lastTileY=floor((visibleBottom-0.001f).coerceAtLeast(0f)/logicalTile).toInt()
                        for(ty in firstTileY..lastTileY) for(tx in firstTileX..lastTileX) {
                            val tileLeft=tx*logicalTile
                            val tileTop=ty*logicalTile
                            val tileWidth=minOf(logicalTile,mw-tileLeft)
                            val tileHeight=minOf(logicalTile,mh-tileTop)
                            if(tileWidth>0f&&tileHeight>0f) {
                                val key=MonthTileKey(m,lodScale,tx,ty)
                                var bitmap=monthRenderCache.getTile(key)
                                if(bitmap==null) {
                                    // Render a small bleed beyond each tile edge. Adjacent tiles then
                                    // overlap with identical source pixels instead of exposing sampling seams.
                                    val bleed=2f/lodScale.toFloat()
                                    val bw=((tileWidth+2f*bleed)*lodScale).roundToInt().coerceAtLeast(1)
                                    val bh=((tileHeight+2f*bleed)*lodScale).roundToInt().coerceAtLeast(1)
                                    bitmap=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888)
                                    val tileCanvas=android.graphics.Canvas(bitmap)
                                    tileCanvas.scale(lodScale.toFloat(),lodScale.toFloat())
                                    tileCanvas.translate(-(tileLeft-bleed),-(tileTop-bleed))
                                    picture.draw(tileCanvas)
                                    monthRenderCache.putTile(key,bitmap)
                                }
                                val bleed=2f/lodScale.toFloat()
                                c.save()
                                c.clipRect(l,t,l+mw,t+mh)
                                c.drawBitmap(bitmap,null,android.graphics.RectF(l+tileLeft-bleed,t+tileTop-bleed,l+tileLeft+tileWidth+bleed,t+tileTop+tileHeight+bleed),tilePaint)
                                c.restore()
                            }
                        }
                        // Redraw edge decorations on the board canvas rather than inside the
                        // month picture. This gives their strokes a bleed area into the outer
                        // margin and the inter-month gutter without clipping the photo layer.
                        val edgeMonthOffset=m.atDay(1).dayOfWeek.value%7
                        for(edgeDay in 1..m.lengthOfMonth()) {
                            val edgeSlot=edgeMonthOffset+edgeDay-1
                            val edgeX=l+(edgeSlot%7)*cw
                            val edgeY=t+34+(edgeSlot/7)*ch
                            val leftBleed=edgeSlot%7==0
                             if(leftBleed) {
                                val raw=prefs.getString("date_shape_${m.atDay(edgeDay)}",null)
                                if(raw!=null) runCatching {
                                    val obj=JSONObject(raw)
                                    val kind=obj.optString("shape","none")
                                    val color=obj.optInt("color",0xFFD63B35.toInt())
                                    val filled=obj.optBoolean("fill",false)
                                    val radius=when(kind){"star"->11.2f;"square","hexagon"->8.1f;else->8.8f}
                                    val paint=android.graphics.Paint(3).apply {
                                        this.color=color
                                        style=if(filled)android.graphics.Paint.Style.FILL else android.graphics.Paint.Style.STROKE
                                        strokeWidth=1.5f
                                    }
                                    val sx=edgeX+7f
                                    val sy=edgeY+7f
                                    c.save()
                                    c.clipRect(l-12f,t,l,t+mh)
                                    when(kind) {
                                        "circle"->c.drawCircle(sx,sy,radius,paint)
                                        "square"->c.drawRect(sx-radius,sy-radius,sx+radius,sy+radius,paint)
                                        "triangle"->{val path=android.graphics.Path().apply{moveTo(sx,sy-radius-1.5f);lineTo(sx+radius,sy+radius-1.5f);lineTo(sx-radius,sy+radius-1.5f);close()};c.drawPath(path,paint)}
                                        "hexagon"->{val path=android.graphics.Path();for(k in 0..5){val angle=Math.PI/3*k;val px=sx+(radius*cos(angle)).toFloat();val py=sy+(radius*sin(angle)).toFloat();if(k==0)path.moveTo(px,py)else path.lineTo(px,py)};path.close();c.drawPath(path,paint)}
                                        "star"->{val path=android.graphics.Path();for(k in 0..9){val angle=Math.PI/5*k-Math.PI/2;val r=if(k%2==0)radius else radius*.45f;val px=sx+(r*cos(angle)).toFloat();val py=sy+(r*sin(angle)).toFloat();if(k==0)path.moveTo(px,py)else path.lineTo(px,py)};path.close();c.drawPath(path,paint)}
                                    }
                                    c.restore()
                                }
                            }
                        }
                    }
                }
                // Draw selection as a separate overlay, outside the cell's grid border.
                // It is deliberately not recorded into month pictures or raster tiles.
                selectedDate?.let { date ->
                    if (!date.isBefore(first.atDay(1)) && !date.isAfter(last.atEndOfMonth())) {
                        val monthIndex = ((date.year - first.year) * 12 + date.monthValue - first.monthValue)
                        if (monthIndex in 0 until count) {
                            val monthColumn = monthIndex % columns
                            val monthRow = monthIndex / columns
                            val daySlot = (date.withDayOfMonth(1).dayOfWeek.value % 7) + date.dayOfMonth - 1
                            val cellLeft = monthColumn * (mw + gap) + (daySlot % 7) * cw
                            val cellTop = heading + monthRow * (mh + 24f) + 34f + (daySlot / 7) * ch
                            val selectionPaint = android.graphics.Paint(3).apply {
                                color = if (appTheme == "dark") android.graphics.Color.rgb(105,185,255) else android.graphics.Color.rgb(25,105,190)
                                style = android.graphics.Paint.Style.STROKE
                                strokeWidth = 2.5f
                            }
                            val inset = selectionPaint.strokeWidth / 2f
                            c.drawRect(cellLeft - inset, cellTop - inset, cellLeft + cw + inset, cellTop + ch + inset, selectionPaint)
                        }
                    }
                }
                c.restore()
            }
        }
    if(showDayCellEdit&&selectedDate!=null) key(timeline.id, selectedDate!!) { DayCellEditor(
        timelineId=timeline.id,
        date=selectedDate!!,
        holidayLabels=holidayCache[selectedDate!!].orEmpty(),
        eventTitles=orderedEventsForDay(events,selectedDate!!).map{it.title to it.color},
        darkMode=appTheme=="dark",
        diaryText=readDiaryText(prefs,selectedDate!!),
        photoUris=readPhotoUris(prefs,selectedDate!!),
        dateShape=dateShape,
        dateShapeColor=dateShapeColor,
        dateShapeFill=dateShapeFill,
        dayBackgroundColor=dateBackgroundColor,
        disabledHolidayLabels=runCatching{val a=JSONArray(prefs.getString("disabled_holidays_$selectedDate","[]") ?: "[]");(0 until a.length()).map{a.getString(it)}}.getOrDefault(emptyList()),
        onSaveDisabledHolidays={value->
            prefs.edit().putString("disabled_holidays_$selectedDate",JSONArray(value).toString()).apply()
            dirty=true
            saveStatus="Unsaved changes"
            monthRenderCache.invalidate(YearMonth.from(selectedDate!!))
            renderRevision++
            onTouched()
        },
        onSaveDiary={value->storeDiaryText(prefs,selectedDate!!,value);noteDates=noteDateSet(prefs);noteContent=loadNoteContent(prefs);dirty=true;saveStatus="Unsaved changes";onTouched()},
        onSavePhotos={value->
            val previousPhotoUris=readPhotoUris(prefs,selectedDate!!)
            if(!storePhotoUris(prefs,selectedDate!!,value)) throw IllegalStateException("The ordered photo list could not be committed. No photo files were deleted.")
            // Cleanup is deliberately last: only remove previously saved files that
            // are no longer referenced after the new ordered list is committed.
            TimelineBackup.deleteRemovedPrivatePhotos(context,timeline.id,previousPhotoUris,value)
            photoContent=loadPhotoContent(prefs)
            photoIndexByDate=photoIndexByDate+(selectedDate!! to 0)
            photoRefreshRequest=selectedDate!! to 0
            dirty=true
            saveStatus="Unsaved changes"
            onTouched()
        },
        onEditDateShape={dayOptionsTab=0;showDayOptions=true},
        onClose={prefs.edit().commit();dirty=false;saveStatus="All edits saved";showDayCellEdit=false}
    ) }
        Column(Modifier.width(25.dp).fillMaxHeight().background(barBg),horizontalAlignment=Alignment.CenterHorizontally) {
            Text("▲",fontSize=14.sp,color=Color.White,modifier=Modifier.clickable{shiftBoard(0f,100f)}.padding(vertical=3.dp))
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal=8.dp,vertical=9.dp).onSizeChanged{verticalScrollbarSize=it}.background(Color(0xFF607487),RoundedCornerShape(5.dp)).pointerInput(verticalRange,viewportSize,verticalScrollbarSize) {
                detectTapGestures { tap ->
                    if(size.height>0&&verticalRange.isFinite()&&verticalRange>0f){
                        val raw=tap.y/size.height.toFloat()
                        if(raw.isFinite()){
                            val target=maxOffsetY-verticalRange*raw.coerceIn(0f,1f)
                            if(target.isFinite())offset=Offset(offset.x,target)
                        }
                    }
                }
            },contentAlignment=Alignment.TopCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(verticalThumb).offset(y=with(density){(verticalThumbPos*verticalScrollbarSize.height*(1f-verticalThumb)).toDp()}).pointerInput(verticalRange,verticalThumb,minOffsetY,maxOffsetY){
                    detectDragGestures{change,drag->change.consume();val track=verticalScrollbarSize.height*(1f-verticalThumb);if(track.isFinite()&&track>0f&&verticalRange.isFinite()&&verticalRange>0f&&drag.y.isFinite()){val target=(offset.y-drag.y/track*verticalRange).coerceIn(minOffsetY,maxOffsetY);if(target.isFinite())offset=Offset(offset.x,target)}}
                }.background(Color.White,RoundedCornerShape(5.dp)))
            }
            Text("▼",fontSize=14.sp,color=Color.White,modifier=Modifier.clickable{shiftBoard(0f,-100f)}.padding(vertical=3.dp))
        }
        }
        Row(Modifier.fillMaxWidth().height(44.dp).background(barBg).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically){
            val coord=selectedDate?.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))?:selectedMonth?.let{it.month.getDisplayName(TextStyle.SHORT,Locale.getDefault())+" "+it.year}?:"No date selected"
            Text(coord,Modifier.width(104.dp),fontSize=13.sp,color=Color.White,maxLines=1)
            Text("⌕  x${"%.1f".format(scale)}",Modifier.padding(start=7.dp).width(62.dp),fontSize=12.sp,color=Color.White,maxLines=1)
            Box(Modifier.padding(start=2.dp).size(32.dp).background(Color(0xFF526171),CircleShape).clickable{zoomBoardAt(1f/1.25f,Offset(viewportSize.width/2f,viewportSize.height/2f))},contentAlignment=Alignment.Center){Text("−",fontSize=22.sp,color=Color.White)}
            Box(Modifier.padding(start=4.dp).size(32.dp).background(Color(0xFF526171),CircleShape).clickable{zoomBoardAt(1.25f,Offset(viewportSize.width/2f,viewportSize.height/2f))},contentAlignment=Alignment.Center){Text("+",fontSize=21.sp,color=Color.White)}
            Text("◀",fontSize=15.sp,color=Color.White,modifier=Modifier.clickable{shiftBoard(100f,0f)}.padding(horizontal=5.dp))
            Box(Modifier.weight(1f).fillMaxHeight().padding(vertical=9.dp).clipToBounds().onSizeChanged{scrollbarSize=it}.background(Color(0xFF607487),RoundedCornerShape(5.dp)).pointerInput(horizontalRange,viewportSize){
                detectTapGestures{tap->if(size.width>0&&horizontalRange.isFinite()&&horizontalRange>0f){val raw=tap.x/size.width.toFloat();if(raw.isFinite()){val target=maxOffsetX-horizontalRange*raw.coerceIn(0f,1f);if(target.isFinite())offset=Offset(target,offset.y)}}}
            },contentAlignment=Alignment.CenterStart){
                Box(Modifier.fillMaxWidth(horizontalThumb).fillMaxHeight().offset(x=with(density){(horizontalThumbPos*scrollbarSize.width*(1f-horizontalThumb)).toDp()}).pointerInput(horizontalRange,horizontalThumb,scrollbarSize,minOffsetX,maxOffsetX){detectDragGestures{change,drag->change.consume();val track=scrollbarSize.width*(1f-horizontalThumb);if(track.isFinite()&&track>0f&&horizontalRange.isFinite()&&horizontalRange>0f&&drag.x.isFinite()){val target=(offset.x-drag.x/track*horizontalRange).coerceIn(minOffsetX,maxOffsetX);if(target.isFinite())offset=Offset(target,offset.y)}}}.background(Color.White,RoundedCornerShape(5.dp)))
            }
            Text("▶",fontSize=15.sp,color=Color.White,modifier=Modifier.clickable{shiftBoard(-100f,0f)}.padding(horizontal=5.dp))
            Column(Modifier.width(150.dp),horizontalAlignment=Alignment.End){
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick={saveNow()},contentPadding=PaddingValues(horizontal=5.dp)){Text("Save",fontSize=15.sp,color=Color.White)}
                    Text(saveStatus,fontSize=11.sp,color=if(dirty)Color(0xFFFFD180)else Color(0xFFB8E6C1),maxLines=1)
                }
            }
        }
    }

    if(showTitleOptions) AlertDialog(onDismissRequest={showTitleOptions=false},properties=DialogProperties(usePlatformDefaultWidth=false),title={Text("Timeline title")},text={Column(Modifier.fillMaxWidth(0.94f).heightIn(max=keyboardDialogMaxContentHeight()).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedTextField(renameDraft,{renameDraft=it},label={Text("Timeline name")},singleLine=true,modifier=Modifier.fillMaxWidth())
        Text("Title font size")
        Box{OutlinedButton(onClick={titleSizeMenu=true}){Text(when(titleSize){30f->"Small (current)";34f->"Medium";38f->"Large";44f->"Extra large";else->"Largest"})};DropdownMenu(expanded=titleSizeMenu,onDismissRequest={titleSizeMenu=false}){listOf(30f,34f,38f,44f,50f).forEachIndexed{i,v->DropdownMenuItem(text={Text(listOf("Small (current)","Medium","Large","Extra large","Largest")[i])},onClick={titleSize=v;titleSizeMenu=false})}}}
    }},confirmButton={TextButton(onClick={
        val cleaned=renameDraft.trim()
        when {
            cleaned.isBlank() -> {renameValidationMessage="Timeline title is required.";showRenameValidation=true}
            cleaned!=timeline.name && existingTimelineNames.any { it.equals(cleaned,ignoreCase=true) } -> {renameValidationMessage="A timeline with this name already exists. Choose a different name.";showRenameValidation=true}
            else -> {if(cleaned!=timeline.name)onRename(cleaned);prefs.edit().putFloat("title_size",titleSize).apply();dirty=true;saveStatus="Unsaved changes";showTitleOptions=false}
        }
    }){Text("Save")}},dismissButton={TextButton(onClick={showTitleOptions=false}){Text("Cancel")}})
    if(showRenameValidation) AlertDialog(onDismissRequest={showRenameValidation=false},title={Text("Invalid timeline title")},text={Text(renameValidationMessage)},confirmButton={TextButton(onClick={showRenameValidation=false}){Text("Continue editing")}})


    if (showSettings) AlertDialog(
        onDismissRequest = { showSettings = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Row(verticalAlignment=Alignment.CenterVertically){Text("Calendar Settings",fontWeight=FontWeight.SemiBold);Spacer(Modifier.weight(1f));Button(onClick={val n=cfgCols.toIntOrNull();if(n!=null&&n in 1..6){onThemeChange(themeChoice);if(n!=columns){columns=n;prefs.edit().putInt("months_per_row",n).commit();onColumnsChanged(n);offset=Offset.Zero;scale=1f};saveNow();context.findActivity()?.finish()}},colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFB3261E),contentColor=Color.White),contentPadding=PaddingValues(horizontal=10.dp,vertical=6.dp)){Text("Save and exit app",fontSize=11.sp,maxLines=1)}} },
        text = {
            Column(Modifier.fillMaxWidth(0.94f).heightIn(max=keyboardDialogMaxContentHeight()).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("App theme")
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=themeChoice=="light",onClick={themeChoice="light"},label={Text(if(themeChoice=="light")"✓ Light" else "Light")},colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Color(0xFF1565C0),selectedLabelColor=Color.White));FilterChip(selected=themeChoice=="dark",onClick={themeChoice="dark"},label={Text(if(themeChoice=="dark")"✓ Dark" else "Dark")},colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Color(0xFF1565C0),selectedLabelColor=Color.White))}
                Divider()
                Text("Months per row")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    (1..6).forEach { n ->
                        FilterChip(selected = cfgCols.toIntOrNull() == n, onClick = { cfgCols = n.toString() }, label = { Text(if(cfgCols.toIntOrNull()==n)"✓ $n" else n.toString()) }, colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Color(0xFF1565C0),selectedLabelColor=Color.White), modifier = Modifier.padding(end = 3.dp))
                    }
                }
                Divider()
                OutlinedButton(
                    onClick = {
                        showSettings = false
                        exportTimelineBackupLauncher.launch(createBackupDocumentIntent(TimelineBackup.suggestedFileName(timeline.name)))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Export Timeline Backup") }
                OutlinedButton(
                    onClick = {
                        showSettings = false
                        if (count > 12) showPngQualityWarning = true
                        else exportTimelinePngLauncher.launch(createPngDocumentIntent(timeline.name + ".png"))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Export Timeline as PNG") }
            }
        },
        confirmButton = { TextButton(onClick = {
            val n = cfgCols.toIntOrNull()
            if (n != null && n in 1..6) {
                onThemeChange(themeChoice)
                if(n != columns) {
                    columns = n
                    prefs.edit().putInt("months_per_row", n).apply()
                    onColumnsChanged(n)
                    offset = Offset.Zero; scale = 1f
                }
                showSettings = false
            }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Cancel") } }
    )



    if(showPngQualityWarning) AlertDialog(
        onDismissRequest = { showPngQualityWarning = false },
        title = { Text("PNG quality notice") },
        text = { Text("This timeline contains more than 12 months. To keep the export within safe rendering limits, image quality will be lower than for a 12-month timeline. You can cancel or continue with the export.") },
        confirmButton = { TextButton(onClick = { showPngQualityWarning = false; exportTimelinePngLauncher.launch(createPngDocumentIntent(timeline.name + ".png")) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { showPngQualityWarning = false }) { Text("Cancel") } }
    )

    if(showEvent)AlertDialog(onDismissRequest={showEvent=false;editingEventId=null},properties=DialogProperties(usePlatformDefaultWidth=false),title={Text(if(editingEventId==null)"Create event" else "Edit event")},text={
        Column(Modifier.fillMaxWidth(0.94f).heightIn(max=keyboardDialogMaxContentHeight()).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
            OutlinedTextField(eventName,{eventName=it},label={Text("Event title")},singleLine=true)
            OutlinedTextField(eventStartField,{v->eventStartField=dateFieldChange(v);eventStart=formatDateDigits(eventStartField.text)},label={Text("Start date (YYYY-MM-DD)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),visualTransformation=dateInputTransformation)
            OutlinedTextField(eventEndField,{v->eventEndField=dateFieldChange(v);eventEnd=formatDateDigits(eventEndField.text)},label={Text("End date (YYYY-MM-DD)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),visualTransformation=dateInputTransformation)
            Text("Line color",fontSize=13.sp,color=Color.Gray)
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){colors.chunked(7).forEach{row->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){row.forEach{c->val i=colors.indexOf(c);Box(Modifier.size(27.dp).background(Color(c),RoundedCornerShape(50.dp)).clickable{eventColor=i},contentAlignment=Alignment.Center){if(eventColor==i)Text("✓",color=Color.White)}}}}}
            if(editingEventId!=null)TextButton(onClick={confirmDeleteEvent=true}){Text("🗑 Delete event",color=MaterialTheme.colorScheme.error)}
        }
    },confirmButton={TextButton(onClick={
        val a=runCatching{LocalDate.parse(eventStart.trim())}.getOrNull();val b=runCatching{LocalDate.parse(eventEnd.trim())}.getOrNull()
        eventValidationMessage = when {
            eventName.isBlank() -> "Event title is required. Please enter a title."
            a == null -> "Start date is invalid. Enter a valid date using YYYY-MM-DD."
            b == null -> "End date is invalid. Enter a valid date using YYYY-MM-DD."
            b.isBefore(a) -> "End date must be the same as or later than the start date."
            else -> ""
        }
        if(eventValidationMessage.isBlank()) {
            val violation=firstEventCapacityViolation(events,a!!,b!!,editingEventId)
            if(violation!=null) eventValidationMessage="This event would create more than three events on ${violation.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))}. Please change the date range."
        }
        if(eventValidationMessage.isNotBlank()) showEventValidation=true else {
            val startDate=a!!
            val endDate=b!!
            val id=editingEventId
            events=if(id==null)events+Event(System.currentTimeMillis(),eventName.trim(),startDate,endDate,colors[eventColor]) else events.map{if(it.id==id)it.copy(title=eventName.trim(),start=startDate,end=endDate,color=colors[eventColor])else it}
            prefs.edit().putString("events",writeEvents(events)).apply();dirty=true;saveStatus="Unsaved changes";onTouched();showEvent=false;editingEventId=null
        }
    }){Text("Save event")}},dismissButton={TextButton(onClick={showEvent=false;editingEventId=null}){Text("Cancel")}})
    if(showEventValidation) AlertDialog(onDismissRequest={showEventValidation=false},title={Text("Check required information")},text={Text(eventValidationMessage)},confirmButton={TextButton(onClick={showEventValidation=false}){Text("OK")}})
    if(confirmDeleteEvent)AlertDialog(onDismissRequest={confirmDeleteEvent=false},title={Text("Delete event?")},text={Text("This will permanently remove the event from this timeline.")},confirmButton={TextButton(onClick={
        events=events.filterNot{it.id==editingEventId};prefs.edit().putString("events",writeEvents(events)).apply();dirty=true;saveStatus="Unsaved changes";onTouched();confirmDeleteEvent=false;showEvent=false;editingEventId=null
    }){Text("Delete",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(onClick={confirmDeleteEvent=false}){Text("Cancel")}})
    if(showBackupNotice) AlertDialog(
        onDismissRequest={showBackupNotice=false},
        title={Text("Backup")},
        text={Text(backupNotice ?: "")},
        confirmButton={TextButton(onClick={showBackupNotice=false}){Text("OK")}}
    )

    if (pngExporting) AlertDialog(
        onDismissRequest = { },
        title = { Text("Exporting timeline PNG") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = { pngProgress / 100f }, modifier = Modifier.fillMaxWidth())
                Text("$pngProgress%")
            }
        },
        confirmButton = {
            TextButton(onClick = { pngExportJob?.cancel() }) { Text("Cancel") }
        }
    )
    if(showDayOptions) AlertDialog(
        onDismissRequest={showDayOptions=false},
        title={Text("Day options — $selectedDate")},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(9.dp),modifier=Modifier.fillMaxWidth()) {
                TabRow(selectedTabIndex=dayOptionsTab) {
                    Tab(selected=dayOptionsTab==0,onClick={dayOptionsTab=0},text={Text("Shapes")})
                    Tab(selected=dayOptionsTab==1,onClick={dayOptionsTab=1},text={Text("Day Cell Background")})
                }
                if(dayOptionsTab==0) {
                    Text("Date number decoration")
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        listOf("none","circle","triangle","square","star","hexagon").forEach { v ->
                            FilterChip(selected=dateShape==v,onClick={dateShape=v},label={Text(v.replaceFirstChar{it.uppercase()})})
                        }
                    }
                    Text("Shape color")
                    colors.chunked(7).forEach { row ->
                        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                            row.forEach { col ->
                                Box(Modifier.size(25.dp).background(Color(col),RoundedCornerShape(50)).clickable{dateShapeColor=col},contentAlignment=Alignment.Center) {
                                    if(dateShapeColor==col) Text("✓",color=Color.White)
                                }
                            }
                        }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(checked=dateShapeFill,onCheckedChange={dateShapeFill=it})
                        Text("Solid fill (unchecked = outline)")
                    }
                } else {
                    Text("Pastel background color")
                    val pastelColors=listOf(
                        0xFFFFF1F0.toInt(),0xFFFFE4E1.toInt(),0xFFFFEAD5.toInt(),0xFFFFF2CC.toInt(),
                        0xFFFFFFD6.toInt(),0xFFE8F5E9.toInt(),0xFFDDF3E4.toInt(),0xFFD9F0EE.toInt(),
                        0xFFDDF2F8.toInt(),0xFFE3F0FF.toInt(),0xFFE6E6FA.toInt(),0xFFF0E3FF.toInt(),
                        0xFFFFE3F1.toInt(),0xFFF3E5F5.toInt(),0xFFF1F3F4.toInt()
                    )
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).border(1.dp,Color.Gray,CircleShape).background(Color.Transparent,CircleShape).clickable{dateBackgroundColor=0},contentAlignment=Alignment.Center) {
                            if(dateBackgroundColor==0) Text("×",color=Color.Gray)
                        }
                        Text(" No background",fontSize=12.sp)
                    }
                    pastelColors.chunked(5).forEach { row ->
                        Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            row.forEach { col ->
                                Box(Modifier.size(34.dp).background(Color(col),RoundedCornerShape(7.dp)).border(if(dateBackgroundColor==col) 3.dp else 1.dp,if(dateBackgroundColor==col) Color(0xFF1976D2) else Color.LightGray,RoundedCornerShape(7.dp)).clickable{dateBackgroundColor=col},contentAlignment=Alignment.Center) {
                                    if(dateBackgroundColor==col) Text("✓",color=Color.DarkGray)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton={TextButton(onClick={
            selectedDate?.let { d ->
                val editor=prefs.edit()
                if(dateShape=="none") editor.remove("date_shape_$d")
                else editor.putString("date_shape_$d",JSONObject().put("shape",dateShape).put("color",dateShapeColor).put("fill",dateShapeFill).toString())
                if(dateBackgroundColor==0) editor.remove("day_background_$d") else editor.putInt("day_background_$d",dateBackgroundColor)
                editor.apply()
            }
            dirty=true
            saveStatus="Unsaved changes"
            selectedDate?.let { monthRenderCache.invalidate(YearMonth.from(it)) }
            renderRevision++
            showDayOptions=false
        }){Text("Save")}},
        dismissButton={TextButton(onClick={showDayOptions=false}){Text("Cancel")}}
    )
}

private fun loadTimelines(context: Context): List<Timeline> {
    val home = context.getSharedPreferences("calendar_home", Context.MODE_PRIVATE)
    val saved = home.getString("timelines", null)
    if (!saved.isNullOrBlank()) {
        var existing=runCatching { val a=JSONArray(saved);(0 until a.length()).map { i -> val o=a.getJSONObject(i);val id=o.getString("id");val name=o.getString("name");val legacyImported=name.endsWith(" (B)")&&!o.has("importedAt");Timeline(id,name,o.getString("first"),o.getString("last"),o.optInt("columns",3).coerceIn(1,6),o.optInt("color",0xFF7350B4.toInt()),o.optLong("lastEdited",System.currentTimeMillis()),if(legacyImported || (o.has("importedAt") && !o.has("createdAt")))null else if(o.has("createdAt"))o.optLong("createdAt") else id.toLongOrNull(),if(o.has("importedAt"))o.optLong("importedAt") else if(legacyImported)id.toLongOrNull() else null) } }.getOrDefault(emptyList())
        if(!home.getBoolean("stress_showcase_24m_v1",false)) {
            if(existing.none{it.id=="stress24"}) {
                seedStressShowcaseData(context,"stress24")
                val stress=Timeline("stress24","24-Month Stress Test","2026-01","2027-12",3,0xFF455A64.toInt())
                existing=existing+stress
                saveTimelines(home,existing)
                home.edit().putBoolean("stress_showcase_24m_v1",true).putString("last_timeline","stress24").remove("active_timeline").apply()
            } else home.edit().putBoolean("stress_showcase_24m_v1",true).apply()
        }
        if(!home.getBoolean("showcase_seeded",false)) {
            if(existing.none{it.id=="showcase"||it.name=="Showcase Calendar"}) {
                seedShowcaseData(context,"showcase")
                val showcase=Timeline("showcase","Showcase Calendar","2026-01","2026-12",3,0xFF2878B8.toInt())
                val updated=existing+showcase;saveTimelines(home,updated);home.edit().putBoolean("showcase_seeded",true).putBoolean("showcase_long_entries_v1",true).putInt("showcase_content_version",3).apply();return updated
            }
            home.edit().putBoolean("showcase_seeded",true).apply()
        }
        if(existing.any{it.id=="showcase"} && home.getInt("showcase_content_version",0)<3){
            seedShowcaseData(context,"showcase")
            home.edit().putInt("showcase_content_version",2).apply()
        }
        if (existing.any { it.id == "showcase" } && !home.getBoolean("showcase_long_entries_v1", false)) {
            upgradeShowcaseDiaryEntries(context, "showcase")
            home.edit().putBoolean("showcase_long_entries_v1", true).apply()
        }
        if (existing.any { it.id == "showcase" }) removeShowcaseTestPhotos(context, "showcase")
        return existing
    }

    // First install: seed a restrained, repeatable showcase. Existing legacy data is migrated untouched.
    val old = context.getSharedPreferences("calendar_notes", Context.MODE_PRIVATE)
    if(old.all.isEmpty()) {
        val id="showcase";val first="2026-01";val last="2026-12";val columns=3
        seedShowcaseData(context,id)
        val showcase=Timeline(id,"Showcase Calendar",first,last,columns,0xFF2878B8.toInt())
        seedStressShowcaseData(context,"stress24")
        val stress=Timeline("stress24","24-Month Stress Test","2026-01","2027-12",3,0xFF455A64.toInt())
        val initial=listOf(showcase,stress)
        saveTimelines(home,initial)
        home.edit().putString("last_timeline","stress24").putBoolean("showcase_seeded",true).putBoolean("showcase_long_entries_v1",true).putInt("showcase_content_version",2).putBoolean("stress_showcase_24m_v1",true).apply()
        return initial
    }
    // One-time migration: preserve the existing single-calendar data as the first timeline.
    val first = old.getString("first_month", "2026-01") ?: "2026-01"
    val last = old.getString("last_month", "2026-12") ?: "2026-12"
    val columns = old.getInt("months_per_row", 3).coerceIn(1, 6)
    val id = "legacy"
    val data = context.getSharedPreferences("timeline_data_$id", Context.MODE_PRIVATE).edit()
    old.all.forEach { (key, value) ->
        when (value) {
            is String -> data.putString(key, value)
            is Int -> data.putInt(key, value)
            is Long -> data.putLong(key, value)
            is Float -> data.putFloat(key, value)
            is Boolean -> data.putBoolean(key, value)
        }
    }
    data.putString("first_month", first).putString("last_month", last).putInt("months_per_row", columns).apply()
    seedStressShowcaseData(context,"stress24")
    val initial = listOf(Timeline(id, "My First Timeline", first, last, columns),Timeline("stress24","24-Month Stress Test","2026-01","2027-12",3,0xFF455A64.toInt()))
    saveTimelines(home, initial)
    home.edit().putString("last_timeline", "stress24").putBoolean("stress_showcase_24m_v1",true).apply()
    return initial
}

private fun saveTimelines(prefs: android.content.SharedPreferences, items: List<Timeline>) {
    val a = JSONArray()
    items.forEach { val o=JSONObject().put("id", it.id).put("name", it.name).put("first", it.first).put("last", it.last).put("columns",it.columns).put("color",it.color).put("lastEdited",it.lastEdited);if(it.createdAt!=null)o.put("createdAt",it.createdAt);if(it.importedAt!=null)o.put("importedAt",it.importedAt);a.put(o) }
    prefs.edit().putString("timelines", a.toString()).commit()
}

private fun loadPhotoContent(p: android.content.SharedPreferences): Map<LocalDate,List<String>> =
    p.all.keys.filter { it.startsWith("photos_") }.mapNotNull { key ->
        val date=runCatching { LocalDate.parse(key.removePrefix("photos_")) }.getOrNull()
        if(date==null) null else date to readPhotoUris(p,date)
    }.filter { it.second.isNotEmpty() }.toMap()

private fun decodePhotoThumbnail(context: Context, uriString: String): Bitmap? = runCatching {
    val uri = android.net.Uri.parse(uriString)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    // Bounds-only decoding intentionally returns null; a successfully opened stream
    // and valid dimensions are what establish that the content URI is readable.
    val boundsStream = context.contentResolver.openInputStream(uri)
        ?: error("Unable to open photo")
    boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("Unable to read photo dimensions")
    var sample = 1
    while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    val imageStream = context.contentResolver.openInputStream(uri)
        ?: error("Unable to reopen photo")
    imageStream.use { BitmapFactory.decodeStream(it, null, options) }
}.getOrNull()

private fun readDiaryText(p: android.content.SharedPreferences, d: LocalDate): String =
    (p.getString("notes_$d", null) ?: p.getString("note_$d", "") ?: "").replace("\u001e", "\n")

private fun storeDiaryText(p: android.content.SharedPreferences, d: LocalDate, value: String) {
    val e=p.edit()
    if(value.isBlank()) e.remove("notes_$d") else e.putString("notes_$d",value)
    e.remove("note_$d").apply()
}

private fun readPhotoUris(p: android.content.SharedPreferences, d: LocalDate): List<String> = runCatching {
    val a=JSONArray(p.getString("photos_$d","[]") ?: "[]")
    (0 until a.length()).mapNotNull { a.optString(it).takeIf { v -> v.isNotBlank() } }
}.getOrDefault(emptyList())

private fun storePhotoUris(p: android.content.SharedPreferences, d: LocalDate, values: List<String>): Boolean {
    val a=JSONArray()
    values.take(10).forEach { a.put(it) }
    // commit() is intentional: do not clean up old files until the new order is durable.
    return p.edit().putString("photos_$d",a.toString()).commit()
}

private fun noteDateSet(p: android.content.SharedPreferences): Set<LocalDate> =
    p.all.keys.filter { it.startsWith("notes_") || it.startsWith("note_") }.mapNotNull {
        runCatching { LocalDate.parse(it.removePrefix("notes_").removePrefix("note_")) }.getOrNull()
    }.toSet()

private fun loadNoteContent(p: android.content.SharedPreferences): Map<LocalDate,List<String>> {
    val result=mutableMapOf<LocalDate,List<String>>()
    p.all.forEach { (key,value)->
        if(key.startsWith("notes_")||key.startsWith("note_")){
            val multi=key.startsWith("notes_")
            val date=runCatching{LocalDate.parse(key.removePrefix(if(multi)"notes_" else "note_"))}.getOrNull()
            val raw=value as? String
            if(date!=null&&!raw.isNullOrBlank()){
                val combined=raw.replace("\u001e","\n").trimEnd()
                if(combined.isNotBlank())result[date]=listOf(combined)
            }
        }
    }
    return result
}

private fun storeNotes(p: android.content.SharedPreferences, d: LocalDate, items: List<String>) {
    val e = p.edit()
    if (items.isEmpty()) e.remove("notes_$d") else e.putString("notes_$d", items.joinToString("\u001e"))
    e.remove("note_$d").apply()
}

private fun writeEvents(items: List<Event>): String {
    val a = JSONArray()
    items.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("start", it.start.toString()).put("end", it.end.toString()).put("color", it.color)) }
    return a.toString()
}

private fun readEvents(raw: String): List<Event> = runCatching {
    val a = JSONArray(raw)
    (0 until a.length()).map { val o = a.getJSONObject(it); Event(o.getLong("id"), o.getString("title"), LocalDate.parse(o.getString("start")), LocalDate.parse(o.getString("end")), o.getInt("color")) }
}.getOrDefault(emptyList())

private fun easterSunday(year:Int):LocalDate {
    val a=year%19;val b=year/100;val c=year%100;val d=b/4;val e=b%4;val f=(b+8)/25;val g=(b-f+1)/3;val h=(19*a+b-d-g+15)%30;val i=c/4;val k=c%4;val l=(32+2*e+2*i-h-k)%7;val m=(a+11*h+22*l)/451;val month=(h+l-7*m+114)/31;val day=(h+l-7*m+114)%31+1
    return LocalDate.of(year,month,day)
}
private fun nthWeekday(year:Int,month:Int,day:DayOfWeek,n:Int)=LocalDate.of(year,month,1).with(TemporalAdjusters.dayOfWeekInMonth(n,day))
private fun lastWeekday(year:Int,month:Int,day:DayOfWeek)=LocalDate.of(year,month,1).with(TemporalAdjusters.lastInMonth(day))

/** Meeus' offline equinox/solstice calculation, converted from Terrestrial Time
 * to UTC and then to the device's local calendar date. */
private val astronomicalSeasonCache = java.util.concurrent.ConcurrentHashMap<Int,List<LocalDate>>()
private fun astronomicalSeasonDates(year:Int):List<LocalDate> = astronomicalSeasonCache.computeIfAbsent(year) {
    val y=(year-2000)/1000.0
    val coefficients=arrayOf(
        doubleArrayOf(2451623.80984,365242.37404,0.05169,-0.00411,-0.00057),
        doubleArrayOf(2451716.56767,365241.62603,0.00325,0.00888,-0.00030),
        doubleArrayOf(2451810.21715,365242.01767,-0.11575,0.00337,0.00078),
        doubleArrayOf(2451900.05952,365242.74049,-0.06223,-0.00823,0.00032)
    )
    val amplitudes=doubleArrayOf(485.0,203.0,199.0,182.0,156.0,136.0,77.0,74.0,70.0,58.0,52.0,50.0,45.0,44.0,29.0,18.0,17.0,16.0,14.0,12.0,12.0,12.0,9.0,8.0)
    val phases=doubleArrayOf(324.96,337.23,342.08,27.85,73.14,171.52,222.54,296.72,243.58,119.81,297.17,21.02,247.54,325.15,60.93,155.12,288.79,198.04,199.76,95.39,287.11,320.81,227.73,15.45)
    val rates=doubleArrayOf(1934.136,32964.467,20.186,445267.112,45036.886,22518.443,65928.934,3034.906,9037.513,33718.147,150.678,2281.226,29929.562,31555.956,4443.417,67555.328,4562.452,62894.029,31436.921,14577.848,31931.756,34777.259,1222.114,16859.074)
    val deltaT=when {
        year<2005 -> { val t=(year-2000).toDouble(); 63.86+0.3345*t-0.060374*t*t+0.0017275*t*t*t+0.000651814*t*t*t*t+0.00002373599*t*t*t*t*t }
        year<2050 -> { val t=(year-2000).toDouble(); 62.92+0.32217*t+0.005589*t*t }
        else -> -20.0+32.0*Math.pow((year-1820)/100.0,2.0)-0.5628*(2150-year)
    }
    coefficients.map { c ->
        val jd0=c[0]+c[1]*y+c[2]*y*y+c[3]*y*y*y+c[4]*y*y*y*y
        val t=(jd0-2451545.0)/36525.0
        val w=Math.toRadians(35999.373*t-2.47)
        val dl=1.0+0.0334*Math.cos(w)+0.0007*Math.cos(2.0*w)
        var sum=0.0
        for(i in amplitudes.indices) sum+=amplitudes[i]*Math.cos(Math.toRadians(phases[i]+rates[i]*t))
        val jde=jd0+0.00001*sum/dl
        val utcJd=jde-deltaT/86400.0
        val millis=((utcJd-2440587.5)*86400000.0).toLong()
        java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    }
}
internal fun holidayLabels(date:LocalDate):List<String> {
    val y=date.year;val easter=easterSunday(y);val seasons=astronomicalSeasonDates(y)
    val holidays=mutableListOf<Pair<LocalDate,String>>()
    holidays.add(LocalDate.of(y,1,1) to "🎆 New Year’s Day")
    if(y>=2021) holidays.add(LocalDate.of(y,6,19) to "🕊️ Juneteenth")
    holidays.add(LocalDate.of(y,7,4) to "🇺🇸 Independence Day")
    holidays.add(LocalDate.of(y,11,11) to "🎖️ Veterans Day")
    holidays.add(LocalDate.of(y,12,25) to "🎄 Christmas Day")
    holidays.add(nthWeekday(y,1,DayOfWeek.MONDAY,3) to "🕊️ Martin Luther King Jr. Day")
    holidays.add(nthWeekday(y,2,DayOfWeek.MONDAY,3) to "🏛️ Presidents’ Day")
    holidays.add(lastWeekday(y,5,DayOfWeek.MONDAY) to "🎖️ Memorial Day")
    holidays.add(nthWeekday(y,9,DayOfWeek.MONDAY,1) to "🛠️ Labor Day")
    holidays.add(nthWeekday(y,10,DayOfWeek.MONDAY,2) to "🧭 Columbus Day")
    holidays.add(nthWeekday(y,11,DayOfWeek.THURSDAY,4) to "🦃 Thanksgiving")
    holidays.add(easter.minusDays(47) to "🎭 Mardi Gras")
    holidays.add(easter.minusDays(46) to "✝️ Ash Wednesday")
    holidays.add(easter.minusDays(2) to "✝️ Good Friday")
    holidays.add(easter to "🐣 Easter Sunday")
    holidays.add(easter.plusDays(1) to "🐣 Easter Monday")
    holidays.add(LocalDate.of(y,2,2) to "🦫 Groundhog Day")
    holidays.add(LocalDate.of(y,2,14) to "💝 Valentine’s Day")
    holidays.add(LocalDate.of(y,4,1) to "🤡 April Fools’ Day")
    holidays.add(LocalDate.of(y,10,31) to "🎃 Halloween")
    holidays.add(LocalDate.of(y,11,1) to "🕯️ All Saints’ Day")
    holidays.add(LocalDate.of(y,11,2) to "🕯️ All Souls’ Day")
    holidays.add(LocalDate.of(y,12,24) to "🎄 Christmas Eve")
    holidays.add(LocalDate.of(y,12,26) to "🎁 Boxing Day")
    holidays.add(LocalDate.of(y,12,31) to "🎆 New Year’s Eve")
    holidays.add(nthWeekday(y,5,DayOfWeek.SUNDAY,2) to "💐 Mother’s Day")
    holidays.add(nthWeekday(y,6,DayOfWeek.SUNDAY,3) to "👔 Father’s Day")
    holidays.add(seasons[0] to "🌱 Spring equinox · Spring begins")
    holidays.add(seasons[1] to "☀️ Summer solstice · Summer begins")
    holidays.add(seasons[2] to "🍂 Autumn equinox · Autumn begins")
    holidays.add(seasons[3] to "❄️ Winter solstice · Winter begins")
    return holidays.filter{it.first==date}.map{it.second}.distinct()
}
private fun upgradeShowcaseDiaryEntries(context: Context, id: String) {
    val prefs = context.getSharedPreferences("timeline_data_$id", Context.MODE_PRIVATE)
    val replacements = listOf(
        Triple("2026-01-05", "Coffee, then a cold walk.", "Started with coffee and a long walk by the river. The air was cold, but the morning light made the whole route feel new."),
        Triple("2026-02-14", "Dinner and a long walk.", "We tried a new restaurant tonight, took our time over dinner, and walked home talking about places we still want to see."),
        Triple("2026-03-08", "First warm afternoon.", "The first genuinely warm afternoon arrived, so I opened the windows, made coffee, and stayed outside until dusk."),
        Triple("2026-04-06", "Started a new project.", "Spent the afternoon sorting the workshop, labelling parts, and making a list of jobs I want to tackle next weekend."),
        Triple("2026-05-16", "Walked through the park.", "We walked through the park after lunch and found the trees in full colour. Took the longer path back just to enjoy it."),
        Triple("2026-07-18", "Lunch out. A photo to keep.", "The day was busy, but we made time for lunch together and a few photographs. It is worth remembering ordinary days too."),
        Triple("2026-09-22", "Cool air and falling leaves.", "Cool air, fallen leaves, and a quiet walk before dinner. The neighbourhood looked different in the evening light."),
        Triple("2026-12-25", "Christmas at home together.", "Christmas at home was relaxed and unhurried, with a good meal, familiar music, and time to sit and talk together.")
    )
    val edit = prefs.edit()
    replacements.forEach { (date, oldText, newText) ->
        if (prefs.getString("notes_$date", null) == oldText) edit.putString("notes_$date", newText)
    }
    edit.apply()
}


/**
 * Deterministic, offline-only stress timeline. It is created once under its own
 * SharedPreferences namespace and never touches user timelines or photo data.
 */
private fun seedStressShowcaseData(context: Context, id: String) {
    val prefs = context.getSharedPreferences("timeline_data_" + id, Context.MODE_PRIVATE)
    if (prefs.getBoolean("stress_seed_complete_v1", false)) return

    val edit = prefs.edit()
    edit.putString("first_month", "2026-01")
        .putString("last_month", "2027-12")
        .putInt("months_per_row", 3)

    val voices = listOf("Alex", "Morgan", "Jules", "Priya", "Sam", "Ren", "Casey", "Mira", "Theo", "Nico", "Avery", "Rowan")
    val diaryLines = listOf(
        "The kettle clicked at 6:42; rain tapped the glass while I planned the day. Small start, good mood.",
        "Morgan found the old ticket in a coat pocket — faded ink, date still readable, memory suddenly vivid.",
        "A quick note: 3 errands, 2 phone calls, 1 excellent pastry. The arithmetic of a decent afternoon.",
        "Jules says the blue door has always been blue. I remember green. We may need to settle this with a photograph.",
        "The workshop smelled of cedar, machine oil & warm dust. Nothing urgent; just puttering until supper.",
        "Priya brought oranges, tea, and a story that began with “You will not believe this…” She was right.",
        "Wind from the north, bright sky, 12°C. I took the longer route home and forgot to check the time.",
        "A tiny victory: the stubborn hinge finally fits. Two screws left over; confidence remains cautiously high.",
        "Sam's list: bread, batteries, stamps, lemons. My list: remember Sam's list. We managed 3 of 4.",
        "The train was late (again), but the station musician played something lovely in D minor. Worth the wait.",
        "Ren noticed the first blossom beside the fence. 🌱 I would have walked past it without looking.",
        "Dinner at 19:15; everyone talked at once. Laughter, clattering plates, and absolutely no agreement on dessert.",
        "Mira wrote “perhaps” in the margin, circled it twice, then smiled. A useful word for today.",
        "A clear desk lasted 11 minutes. New record? Maybe. At least the important papers are now in one pile.",
        "Theo repaired the lamp with a spare part and a great deal of patience. Light returned; applause was brief.",
        "Nico's playlist jumped from jazz to synth to folk. Odd sequence, surprisingly perfect for the drive.",
        "Clouds like torn paper over the rooftops; the evening went copper, violet, then almost black.",
        "Avery measured twice, cut once, and still had to sand the edge. Craft is mostly patience, apparently.",
        "Rowan left a note: “Back soon — don't let the coffee get cold.” I did. I made another pot.",
        "The parcel arrived at 10:08, wrapped in too much tape and exactly the right amount of excitement.",
        "We compared three maps, two routes, and one very confident guess. The scenic road won.",
        "A good day for numbers: 4 shelves fitted, 0 splinters, 1 missing pencil (later found behind my ear).",
        "The old song came on unexpectedly. I knew every word, including the one I always sing incorrectly.",
        "No grand plans today. Read, tidy, walk, cook. Sometimes the ordinary sequence is the whole point.",
        "A note to future me: check the weather before hanging laundry. The clouds were not subtle.",
        "The little café was busy; a child counted every passing bus. We reached 27 before our drinks arrived.",
        "“It'll only take five minutes,” said Casey. Forty minutes later, the cupboard door finally closed.",
        "Bright labels, neat rows, tiny handwriting. The storage boxes look wonderfully organised (for now).",
        "A warm hello from a stranger changed the whole walk. Funny how a moment can take up so much space.",
        "Today contained: ½ a cake, 2 chapters, 1 long call, and a spectacular sunset. No complaints.",
        "The plan changed twice; the day still worked. Keep this entry as evidence that flexibility helps.",
        "Mira spotted a typo on the sign: “Fresh bred daily.” We laughed, then bought two loaves.",
        "A quiet hour with the window open. Distant traffic, a ticking clock, and the softest rain.",
        "The screws are M4 × 16, not M4 × 12. A small distinction with a very noticeable consequence.",
        "Jules called at 21:03 to share a theory about the missing key. The theory was wrong; the call was welcome.",
        "I wrote down the phrase “bright, but not loud” so I would remember it. It describes the afternoon perfectly.",
        "A little chaos at breakfast: spilled milk, a burnt slice, and a rescued egg. Everyone survived."
    )

    val firstMonth = YearMonth.of(2026, 1)
    val entryDays = listOf(2, 5, 8, 11, 14, 17, 20, 23, 26)
    var entryIndex = 0
    for (monthIndex in 0 until 24) {
        val month = firstMonth.plusMonths(monthIndex.toLong())
        for (day in entryDays) {
            if (day <= month.lengthOfMonth()) {
                val date = month.atDay(day)
                val voice = voices[entryIndex % voices.size]
                val line = diaryLines[entryIndex % diaryLines.size]
                val prefix = if (entryIndex % 4 == 0) voice + " — " else if (entryIndex % 4 == 1) voice + ": " else ""
                val suffix = when (entryIndex % 6) {
                    0 -> " [ref " + (1000 + entryIndex) + "; ★]"
                    1 -> " (note #" + (entryIndex + 1) + ")"
                    2 -> " — saved for later."
                    3 -> " ✓"
                    else -> ""
                }
                val value = (prefix + line + suffix).take(248)
                edit.putString("notes_" + date, value)
                entryIndex++
            }
        }
    }

    val shapeNames = listOf("circle", "triangle", "square", "star", "hexagon")
    val shapeColors = listOf(
        0xFF2878B8.toInt(), 0xFF27845A.toInt(), 0xFFE05A5A.toInt(),
        0xFFFFC857.toInt(), 0xFF7986CB.toInt(), 0xFFBA68C8.toInt(),
        0xFF4DB6AC.toInt(), 0xFFB96B27.toInt()
    )
    var shapeIndex = 0
    for (monthIndex in 0 until 24) {
        val month = firstMonth.plusMonths(monthIndex.toLong())
        for (day in listOf(1, 3, 6, 9, 12, 15, 18, 21, 24, 27)) {
            if (day <= month.lengthOfMonth()) {
                val date = month.atDay(day)
                val shape = shapeNames[shapeIndex % shapeNames.size]
                val color = shapeColors[shapeIndex % shapeColors.size]
                val filled = shapeIndex % 2 == 0
                edit.putString("date_shape_" + date, JSONObject()
                    .put("shape", shape).put("color", color).put("fill", filled).toString())
                shapeIndex++
            }
        }
    }

    val eventColors = listOf(
        0xFF2878B8.toInt(), 0xFF27845A.toInt(), 0xFFB96B27.toInt(),
        0xFFB94350.toInt(), 0xFF7986CB.toInt(), 0xFFBA68C8.toInt(),
        0xFF4DB6AC.toInt(), 0xFF455A64.toInt()
    )
    val events = mutableListOf<Event>()
    var eventId = 24000L
    for (monthIndex in 0 until 24) {
        val month = firstMonth.plusMonths(monthIndex.toLong())
        events.add(Event(eventId++, listOf("Project notes", "Workshop week", "Reading sprint", "Home refresh", "Garden plans", "Research block")[monthIndex % 6],
            month.atDay(4), month.atDay(6), eventColors[monthIndex % eventColors.size]))
        events.add(Event(eventId++, listOf("Family visit", "Market weekend", "Long walk series", "Build & test", "Friends in town", "Quiet days")[monthIndex % 6],
            month.atDay(17), month.atDay(19), eventColors[(monthIndex + 3) % eventColors.size]))
        if (monthIndex % 4 == 2) {
            val next = month.plusMonths(1)
            events.add(Event(eventId++, "Across the month: " + month.month.name.lowercase().replaceFirstChar { it.uppercase() } + " → " + next.month.name.lowercase().replaceFirstChar { it.uppercase() },
                month.atEndOfMonth().minusDays(2), next.atDay(2), eventColors[(monthIndex + 5) % eventColors.size]))
        }
    }
    // One deliberately rare three-way overlap, useful for checking stacked event tracks.
    val overlapStart = LocalDate.of(2026, 7, 17)
    val overlapEnd = LocalDate.of(2026, 7, 19)
    events.add(Event(eventId++, "Special overlap B", overlapStart, overlapEnd.minusDays(1), eventColors[4]))
    events.add(Event(eventId++, "Special overlap C", overlapStart.plusDays(1), overlapEnd, eventColors[5]))
    // A separate two-way overlap tests track separation without creating a dense calendar.
    events.add(Event(eventId++, "Two-track test", LocalDate.of(2027, 2, 17), LocalDate.of(2027, 2, 18), eventColors[6]))

    edit.putString("events", writeEvents(events))
    edit.putBoolean("stress_seed_complete_v1", true)
    edit.apply()
}

private fun seedShowcaseData(context:Context,id:String) {
    val prefs=context.getSharedPreferences("timeline_data_$id",Context.MODE_PRIVATE)
    val demo=prefs.edit()
    // Replace only the showcase's demonstration diary and date decorations.
    prefs.all.keys.filter { it.startsWith("notes_") || it.startsWith("note_") || it.startsWith("date_shape_") }.forEach { demo.remove(it) }
    demo.putString("first_month","2026-01").putString("last_month","2026-12").putInt("months_per_row",3)
    val examples=linkedMapOf(
        "2026-01-05" to "Started with coffee and a long walk by the river. The air was cold, but the morning light made the whole route feel new.",
        "2026-01-22" to "Cleared the workbench.",
        "2026-02-14" to "We tried a new restaurant tonight, took our time over dinner, and walked home talking about places we still want to see.",
        "2026-03-08" to "The first genuinely warm afternoon arrived, so I opened the windows, made coffee, and stayed outside until dusk.",
        "2026-04-06" to "Spent the afternoon sorting the workshop, labelling parts, and making a list of jobs I want to tackle next weekend.",
        "2026-05-16" to "We walked through the park after lunch and found the trees in full colour. Took the longer path back just to enjoy it.",
        "2026-06-20" to "A warm summer evening.",
        "2026-07-18" to "The day was busy, but we made time for lunch together and a few photographs. It is worth remembering ordinary days too.",
        "2026-08-09" to "The room feels calmer.",
        "2026-09-22" to "Cool air, fallen leaves, and a quiet walk before dinner. The neighbourhood looked different in the evening light.",
        "2026-10-31" to "Sweets by the front door.",
        "2026-12-25" to "Christmas at home was relaxed and unhurried, with a good meal, familiar music, and time to sit and talk together."
    )
    examples.forEach { (date,text) -> demo.putString("notes_$date",text) }
    demo.putString("events",writeEvents(listOf(
        Event(1L,"New year plans",LocalDate.parse("2026-01-01"),LocalDate.parse("2026-01-04"),0xFF2878B8.toInt()),
        Event(2L,"Winter project",LocalDate.parse("2026-01-03"),LocalDate.parse("2026-01-10"),0xFF27845A.toInt()),
        Event(3L,"Spring weekend",LocalDate.parse("2026-04-10"),LocalDate.parse("2026-04-12"),0xFFB96B27.toInt()),
        Event(4L,"Summer break",LocalDate.parse("2026-07-18"),LocalDate.parse("2026-07-24"),0xFFB94350.toInt()),
        Event(5L,"Family visit",LocalDate.parse("2026-07-21"),LocalDate.parse("2026-07-23"),0xFF7986CB.toInt())
    )))
    val shapes=listOf(
        Triple("2026-01-06","circle",true),Triple("2026-01-07","circle",false),
        Triple("2026-01-20","triangle",true),Triple("2026-01-21","triangle",false),
        Triple("2026-02-03","square",true),Triple("2026-02-04","square",false),
        Triple("2026-03-05","star",true),Triple("2026-03-06","star",false),
        Triple("2026-04-05","hexagon",true),Triple("2026-04-07","hexagon",false)
    )
    val colors=listOf(0xFF2878B8.toInt(),0xFF27845A.toInt(),0xFFE05A5A.toInt(),0xFFFFC857.toInt(),0xFF7986CB.toInt())
    shapes.forEachIndexed { index,entry ->
        demo.putString("date_shape_\${entry.first}",JSONObject().put("shape",entry.second).put("color",colors[index%colors.size]).put("fill",entry.third).toString())
    }
    demo.apply()
}
 
 
// One-time cleanup for showcase images bundled by the retired test-photo experiment.
// Keep genuine user-selected content:// photo URIs attached to the date.
private fun removeShowcaseTestPhotos(context: Context, id: String) {
    val prefs = context.getSharedPreferences("timeline_data_$id", Context.MODE_PRIVATE)
    val date = LocalDate.of(2026, 1, 1)
    val existing = readPhotoUris(prefs, date)
    val cleaned = existing.filterNot { uri ->
        uri.startsWith("http://") ||
        uri.startsWith("https://") ||
        uri.contains("/drawable/showcase_")
    }
    if (cleaned != existing) storePhotoUris(prefs, date, cleaned)
    prefs.edit().remove("showcase_stock_photos_v1").apply()
}