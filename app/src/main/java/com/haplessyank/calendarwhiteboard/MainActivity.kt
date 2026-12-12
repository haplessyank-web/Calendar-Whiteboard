package com.haplessyank.calendarwhiteboard

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.floor
import kotlin.math.pow

private data class Event(val id: Long, val title: String, val start: LocalDate, val end: LocalDate, val color: Int)
private data class Timeline(val id: String, val name: String, val first: String, val last: String, val columns: Int, val color: Int = 0xFF7350B4.toInt(), val lastEdited: Long = System.currentTimeMillis())

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize(), color = Color.White) { AppRoot() } } }
    }
}

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val homePrefs = remember { context.getSharedPreferences("calendar_home", Context.MODE_PRIVATE) }
    var timelines by remember { mutableStateOf(loadTimelines(context)) }
    var active by remember { mutableStateOf<Timeline?>(null) }

    if (active == null) {
        TimelineHome(
            timelines = timelines,
            lastId = homePrefs.getString("last_timeline", null),
            onOpen = { timeline ->
                active = timeline
                homePrefs.edit().putString("last_timeline", timeline.id).apply()
            },
            onCreate = { name, first, last, columns ->
                val item = Timeline(System.currentTimeMillis().toString(), name, first.toString(), last.toString(), columns)
                context.getSharedPreferences("timeline_data_${item.id}", Context.MODE_PRIVATE).edit()
                    .putString("first_month", item.first).putString("last_month", item.last)
                    .putInt("months_per_row", item.columns).apply()
                timelines = timelines + item
                saveTimelines(homePrefs, timelines)
                active = item
                homePrefs.edit().putString("last_timeline", item.id).apply()
            },
            onOpenLast = {
                val last = timelines.firstOrNull { it.id == homePrefs.getString("last_timeline", null) }
                if (last != null) active = last
            },
            onUpdate = { changed ->
                timelines = timelines.map { if (it.id == changed.id) changed else it }
                saveTimelines(homePrefs, timelines)
            },
            onDelete = { target ->
                timelines = timelines.filterNot { it.id == target.id }
                saveTimelines(homePrefs, timelines)
                if(homePrefs.getString("last_timeline",null)==target.id) homePrefs.edit().remove("last_timeline").apply()
                context.getSharedPreferences("timeline_data_${target.id}",Context.MODE_PRIVATE).edit().clear().apply()
            }
        )
    } else {
        CalendarWorkspace(
            timeline = active!!,
            onBack = { active = null },
            onRename = { newName ->
                val updated = timelines.map { if (it.id == active!!.id) it.copy(name = newName) else it }
                timelines = updated
                saveTimelines(homePrefs, updated)
                active = active!!.copy(name = newName, lastEdited = System.currentTimeMillis())
                timelines = timelines.map { if (it.id == active!!.id) active!! else it }
                saveTimelines(homePrefs, timelines)
            },
            onTouched = {
                val updated = timelines.map { if (it.id == active!!.id) it.copy(lastEdited = System.currentTimeMillis()) else it }
                timelines = updated; saveTimelines(homePrefs, updated)
                active = active!!.copy(lastEdited = System.currentTimeMillis())
            },
            onColumnsChanged = { newColumns ->
                val updated = timelines.map { if (it.id == active!!.id) it.copy(columns = newColumns) else it }
                timelines = updated
                saveTimelines(homePrefs, updated)
                active = active!!.copy(columns = newColumns, lastEdited = System.currentTimeMillis())
                timelines = timelines.map { if (it.id == active!!.id) active!! else it }
                saveTimelines(homePrefs, timelines)
            }
        )
    }
}

@Composable
private fun TimelineHome(
    timelines: List<Timeline>, lastId: String?, onOpen: (Timeline) -> Unit,
    onCreate: (String, YearMonth, YearMonth, Int) -> Unit, onOpenLast: () -> Unit,
    onUpdate: (Timeline) -> Unit, onDelete: (Timeline) -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<Timeline?>(null) }
    var name by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("2026-01") }
    var last by remember { mutableStateOf("2026-12") }
    var columns by remember { mutableIntStateOf(3) }
    var error by remember { mutableStateOf("") }
    var editName by remember { mutableStateOf("") }
    var editColor by remember { mutableIntStateOf(0xFF7350B4.toInt()) }
    var confirmDelete by remember { mutableStateOf<Timeline?>(null) }
    val palette = listOf(0xFF7350B4.toInt(),0xFF2878B8.toInt(),0xFF27845A.toInt(),0xFFB96B27.toInt(),0xFFB94350.toInt(),0xFF454B57.toInt())
    val lastTimeline = timelines.firstOrNull { it.id == lastId }

    Column(Modifier.fillMaxSize().background(Color(0xFFFAFAFA)).verticalScroll(rememberScrollState()).padding(horizontal=22.dp, vertical=18.dp), horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(104.dp), contentAlignment=Alignment.Center) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text("CALENDAR",fontSize=13.sp,color=Color(0xFF777777),letterSpacing=4.sp)
                Text("Whiteboard",fontSize=39.sp,fontWeight=FontWeight.Light,color=Color(0xFF202020))
            }
            Box(Modifier.align(Alignment.TopEnd).size(42.dp).background(Color.White,RoundedCornerShape(50)).clickable { showSettings=true },contentAlignment=Alignment.Center) {
                Text("⚙",fontSize=23.sp,color=Color(0xFF444444))
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
            if(lastTimeline!=null) {
                Box(Modifier.size(width=126.dp,height=63.dp).background(Color(0xFF7350B4),RoundedCornerShape(14.dp)).clickable { onOpenLast() },contentAlignment=Alignment.Center) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Text("↗",fontSize=25.sp,color=Color.White)
                        Text("Open Last",fontSize=15.sp,fontWeight=FontWeight.SemiBold,color=Color.White)
                        Text(lastTimeline.name,fontSize=11.sp,color=Color.White,maxLines=2)
                    }
                }
                Spacer(Modifier.width(16.dp))
            }
            Surface(Modifier.size(width=126.dp,height=63.dp).clickable { name="";first="2026-01";last="2026-12";columns=3;error="";showCreate=true },shape=RoundedCornerShape(18.dp),color=Color.Transparent,border=androidx.compose.foundation.BorderStroke(1.5.dp,Color(0xFF777777))) {
                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    Text("+",fontSize=26.sp,fontWeight=FontWeight.Light,color=Color(0xFF555555))
                    Text("Create New Timeline",fontSize=15.sp,fontWeight=FontWeight.SemiBold,color=Color(0xFF333333))
                    Text("Timeline",fontSize=13.sp,color=Color(0xFF555555))
                }
            }
        }
        Spacer(Modifier.height(27.dp))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("YOUR TIMELINES",fontSize=13.sp,fontWeight=FontWeight.SemiBold,color=Color(0xFF777777),letterSpacing=1.6.sp)
            Spacer(Modifier.weight(1f)); Text("${timelines.size}",fontSize=12.sp,color=Color.Gray)
        }
        Spacer(Modifier.height(12.dp))
        if(timelines.isEmpty()) Text("Your created timelines will appear here.",color=Color.Gray,modifier=Modifier.padding(vertical=28.dp))
        else timelines.chunked(3).forEach { items ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                items.forEach { item ->
                    Box(Modifier.weight(1f).aspectRatio(1f).background(Color(item.color),RoundedCornerShape(15.dp))
                        .pointerInput(item.id) { detectTapGestures(onTap={onOpen(item)},onLongPress={editTarget=item;editName=item.name;editColor=item.color}) }
                        .padding(10.dp),contentAlignment=Alignment.Center) {
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            Text(item.name,fontSize=15.sp,fontWeight=FontWeight.SemiBold,color=Color.White,maxLines=3)
                            Spacer(Modifier.height(7.dp))
                            Text("${YearMonth.parse(item.first).format(DateTimeFormatter.ofPattern("MMM yyyy"))}\n– ${YearMonth.parse(item.last).format(DateTimeFormatter.ofPattern("MMM yyyy"))}",fontSize=10.sp,color=Color.White.copy(alpha=.92f),lineHeight=12.sp)
                            Spacer(Modifier.height(7.dp))
                            Text(formatEdited(item.lastEdited),fontSize=9.sp,color=Color.White.copy(alpha=.88f),maxLines=2)
                        }
                    }
                }
                repeat(3-items.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(10.dp))
        }
        Spacer(Modifier.height(20.dp))
    }
    if(showCreate) AlertDialog(onDismissRequest={showCreate=false},title={Text("Create New Timeline")},text={
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
            OutlinedTextField(name,{name=it},label={Text("Timeline name")},singleLine=true)
            OutlinedTextField(first,{first=it},label={Text("First month (YYYY-MM)")},singleLine=true)
            OutlinedTextField(last,{last=it},label={Text("Last month (YYYY-MM)")},singleLine=true)
            Text("Months per row",fontSize=13.sp,color=Color.Gray)
            Row(verticalAlignment=Alignment.CenterVertically) {(1..6).forEach { n->FilterChip(selected=columns==n,onClick={columns=n},label={Text(n.toString())},modifier=Modifier.padding(end=3.dp))}}
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
        }
    },confirmButton={TextButton(onClick={
        val a=runCatching{YearMonth.parse(first.trim())}.getOrNull();val b=runCatching{YearMonth.parse(last.trim())}.getOrNull()
        val count=if(a!=null&&b!=null)(b.year-a.year)*12+b.monthValue-a.monthValue+1 else 0
        when {name.isBlank()->error="Please give this timeline a name.";a==null||b==null||b.isBefore(a)->error="Enter a valid date range using YYYY-MM.";count>240->error="A timeline can contain up to 240 months (20 years).";else->{onCreate(name.trim(),a,b,columns);showCreate=false}}
    }){Text("Create")}},dismissButton={TextButton(onClick={showCreate=false}){Text("Cancel")}})
    if(editTarget!=null) AlertDialog(onDismissRequest={editTarget=null},title={Text("Edit Timeline")},text={
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(editName,{editName=it},label={Text("Timeline title")},singleLine=true)
            Text("Tile color",fontSize=13.sp,color=Color.Gray)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {palette.forEach { color->Box(Modifier.size(31.dp).background(Color(color),RoundedCornerShape(50.dp)).clickable{editColor=color},contentAlignment=Alignment.Center){if(editColor==color)Text("✓",color=Color.White)}}}
            TextButton(onClick={confirmDelete=editTarget;editTarget=null}) { Text("🗑 Delete timeline",color=MaterialTheme.colorScheme.error) }
        }
    },confirmButton={TextButton(onClick={val target=editTarget;if(target!=null&&editName.isNotBlank())onUpdate(target.copy(name=editName.trim(),color=editColor,lastEdited=System.currentTimeMillis()));editTarget=null}){Text("Save")}},dismissButton={TextButton(onClick={editTarget=null}){Text("Cancel")}})
    if(confirmDelete!=null) AlertDialog(onDismissRequest={confirmDelete=null},title={Text("Delete timeline?")},text={Text("Delete “${confirmDelete?.name}” and all its diary entries and events? This cannot be undone.")},confirmButton={TextButton(onClick={
        val target=confirmDelete
        if(target!=null){onDelete(target)}
        confirmDelete=null
    }){Text("Delete",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(onClick={confirmDelete=null}){Text("Cancel")}})
    if(showSettings) AlertDialog(onDismissRequest={showSettings=false},title={Text("Settings")},text={Text("More app settings will be added in a future update.")},confirmButton={TextButton(onClick={showSettings=false}){Text("Done")}})
}
private fun formatEdited(millis: Long): String {
    val d=java.text.SimpleDateFormat("MMM d, yyyy",Locale.getDefault()).format(java.util.Date(millis))
    val t=java.text.SimpleDateFormat("h:mm a",Locale.getDefault()).format(java.util.Date(millis))
    return "Edited $d\n$t"
}

@Composable
private fun CalendarWorkspace(
    timeline: Timeline,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onTouched: () -> Unit,
    onColumnsChanged: (Int) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(timeline.id) { context.getSharedPreferences("timeline_data_${timeline.id}", Context.MODE_PRIVATE) }
    var scale by remember(timeline.id) { mutableFloatStateOf(1f) }
    var offset by remember(timeline.id) { mutableStateOf(Offset.Zero) }
    var selectedDate by remember(timeline.id) { mutableStateOf<LocalDate?>(null) }
    var selectedMonth by remember(timeline.id) { mutableStateOf<YearMonth?>(null) }
    var columns by remember(timeline.id) { mutableIntStateOf(timeline.columns.coerceIn(1, 6)) }
    val first = YearMonth.parse(timeline.first)
    val last = YearMonth.parse(timeline.last)
    val count = (((last.year - first.year) * 12) + last.monthValue - first.monthValue + 1).coerceIn(1, 240)
    var noteDates by remember(timeline.id) { mutableStateOf(noteDateSet(prefs)) }
    var noteContent by remember(timeline.id) { mutableStateOf(loadNoteContent(prefs)) }
    var notes by remember { mutableStateOf(listOf<String>()) }
    var draft by remember { mutableStateOf("") }
    var editIndex by remember { mutableIntStateOf(-1) }
    var showNotes by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var cfgCols by remember { mutableStateOf(columns.toString()) }
    var showRename by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf(timeline.name) }
    var events by remember(timeline.id) { mutableStateOf(readEvents(prefs.getString("events", "[]") ?: "[]")) }
    var showEvent by remember { mutableStateOf(false) }
    var eventName by remember { mutableStateOf("") }
    var eventStart by remember { mutableStateOf("") }
    var eventEnd by remember { mutableStateOf("") }
    var eventColor by remember { mutableIntStateOf(0) }
    val colors = listOf(0xFF7350B4.toInt(), 0xFF237DBE.toInt(), 0xFF28915A.toInt(), 0xFFD27D23.toInt(), 0xFFC3414B.toInt())

    var viewportSize by remember(timeline.id) { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val density=androidx.compose.ui.platform.LocalDensity.current
    val barMonthHeight=38f*7f+34f
    val barRows=(count+columns-1)/columns
    val verticalContent=(72f+barRows*(barMonthHeight+24f)-24f+barMonthHeight)*scale
    val horizontalContent=(columns*(44f*7f+48f)-48f+2f*44f*7f)*scale
    val verticalRange=(verticalContent-viewportSize.height).coerceAtLeast(0f)
    val horizontalRange=(horizontalContent-viewportSize.width).coerceAtLeast(0f)
    val verticalThumb=(viewportSize.height/verticalContent.coerceAtLeast(1f)).coerceIn(0.12f,1f)
    val horizontalThumb=(viewportSize.width/horizontalContent.coerceAtLeast(1f)).coerceIn(0.12f,1f)
    val verticalThumbPos=if(verticalRange>0f)(-offset.y/verticalRange).coerceIn(0f,1f) else 0f
    val horizontalThumbPos=if(horizontalRange>0f)(-offset.x/horizontalRange).coerceIn(0f,1f) else 0f
    var dirty by remember(timeline.id) { mutableStateOf(false) }
    var showLeavePrompt by remember { mutableStateOf(false) }
    var saveStatus by remember { mutableStateOf("All edits saved") }
    fun saveNow() { prefs.edit().commit(); dirty=false; saveStatus="All edits saved" }
    fun requestLeave() { if(dirty) showLeavePrompt=true else onBack() }
    fun shiftBoard(dx:Float,dy:Float) {
        val mw=44f*7f;val mh=38f*7f+34f;val gap=48f;val rows=(count+columns-1)/columns
        val contentW=(columns*(mw+gap)-gap+2f*mw)*scale
        val contentH=(72f+rows*(mh+24f)-24f+mh)*scale
        val maxX=(contentW-viewportSize.width).coerceAtLeast(0f);val maxY=(contentH-viewportSize.height).coerceAtLeast(0f)
        offset=Offset(if(maxX==0f)(viewportSize.width-contentW)/2f else (offset.x+dx).coerceIn(-maxX,0f),if(maxY==0f)(viewportSize.height-contentH)/2f else (offset.y+dy).coerceIn(-maxY,0f))
    }
    BackHandler { requestLeave() }
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Row(Modifier.fillMaxWidth().height(38.dp).background(Color(0xFFFAFAFA)).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick={requestLeave()},contentPadding=PaddingValues(horizontal=7.dp)){Text("‹")}
            val label = selectedDate?.format(DateTimeFormatter.ofPattern("MMM d, yyyy")) ?: selectedMonth?.let { it.month.getDisplayName(TextStyle.FULL,Locale.getDefault())+" "+it.year } ?: "Calendar Whiteboard"
            Text(label, Modifier.weight(1f), fontSize = 11.sp, maxLines = 1)
            if (selectedDate != null) {
                TextButton(onClick = {
                    val d = selectedDate!!; val raw = prefs.getString("notes_$d", null)
                    notes = raw?.split("\u001e")?.filter { it.isNotBlank() } ?: listOfNotNull(prefs.getString("note_$d", null)?.takeIf { it.isNotBlank() })
                    draft = ""; editIndex = -1; showNotes = true
                }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Notes", fontSize = 11.sp) }
                TextButton(onClick = { eventName = ""; eventStart = selectedDate.toString(); eventEnd = selectedDate.toString(); eventColor = 0; showEvent = true }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Event", fontSize = 11.sp) }
            }
            TextButton(onClick = { cfgCols = columns.toString(); showSettings = true }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("⚙", fontSize = 20.sp) }
            TextButton(onClick={saveNow()},contentPadding=PaddingValues(horizontal=5.dp)){Text("Save",fontSize=11.sp)}
            Text(saveStatus,fontSize=10.sp,color=if(dirty)Color(0xFFB06B20) else Color(0xFF438354),maxLines=1)
        }

        Row(Modifier.weight(1f).fillMaxWidth()) {
        Box(Modifier.weight(1f).fillMaxHeight().background(Color.White)
            .onSizeChanged { viewportSize=it }
            .pointerInput(columns,count) {
                detectTransformGestures { center,pan,zoom,_ ->
                    val s=(scale*zoom).coerceIn(0.75f,72f)
                    var next=center-(center-offset)*(s/scale)+pan
                    val mw=44f*7f;val mh=38f*7f+34f;val gap=48f;val xMargin=mw;val yMargin=mh/2f;val heading=72f
                    val rows=(count+columns-1)/columns
                    val bw=columns*(mw+gap)-gap+2f*xMargin;val bh=heading+rows*(mh+24f)-24f+2f*yMargin
                    val sw=bw*s;val sh=bh*s;val vw=viewportSize.width.toFloat();val vh=viewportSize.height.toFloat()
                    next=Offset(if(sw<=vw)(vw-sw)/2f else next.x.coerceIn(vw-sw,0f),if(sh<=vh)(vh-sh)/2f else next.y.coerceIn(vh-sh,0f))
                    offset=next;scale=s
                }
            }
            .pointerInput(scale, offset, columns) {
                detectTapGestures { tap ->
                    val xMargin=44f*7f;val yMargin=(38f*7f+34f)/2f;val heading=72f
                    val pt=(tap-offset)/scale-Offset(xMargin,yMargin)
                    if(pt.y in 0f..heading){renameDraft=timeline.name;showRename=true;return@detectTapGestures}
                    val cw=44f;val ch=38f;val mw=cw*7;val mh=ch*7+34f;val gap=48f
                    val localY=pt.y-heading
                    val col=floor(pt.x/(mw+gap)).toInt()
                    val row=floor(localY/(mh+24f)).toInt()
                    val index = row * columns + col
                    if (index in 0 until count && col in 0 until columns && row >= 0) {
                        val x=pt.x-col*(mw+gap);val y=localY-row*(mh+24f)
                        val month = first.plusMonths(index.toLong())
                        if (x >= 0 && x < mw && y >= 0 && y < 34f) { selectedMonth = month; selectedDate = null }
                        else {
                            val gy = y - 34f
                            val day = floor(gy / ch).toInt() * 7 + floor(x / cw).toInt() - (month.atDay(1).dayOfWeek.value % 7) + 1
                            if (x >= 0 && x < mw && gy >= 0 && gy < ch * 6 && day in 1..month.lengthOfMonth()) {
                                selectedDate = month.atDay(day); selectedMonth = null
                            }
                        }
                    }
                }
            }) {
            Canvas(Modifier.fillMaxSize()) {
                val c = drawContext.canvas.nativeCanvas
                val txt = android.graphics.Paint(3).apply { color = android.graphics.Color.BLACK; textSize = 13f }
                val small = android.graphics.Paint(3).apply { color = android.graphics.Color.DKGRAY; textSize = 10f }
                val grid = android.graphics.Paint(3).apply { color = android.graphics.Color.LTGRAY; style = android.graphics.Paint.Style.STROKE; strokeWidth = 1f }
                val blueFill = android.graphics.Paint(3).apply { color = android.graphics.Color.rgb(222,238,255) }
                val blueBorder = android.graphics.Paint(3).apply { color = android.graphics.Color.rgb(25,105,190); style = android.graphics.Paint.Style.STROKE; strokeWidth = 2.5f }
                val goldFill = android.graphics.Paint(3).apply { color = android.graphics.Color.rgb(255,248,225) }
                val goldBorder = android.graphics.Paint(3).apply { color = android.graphics.Color.rgb(190,125,25); style = android.graphics.Paint.Style.STROKE; strokeWidth = 3f }
                val marker = android.graphics.Paint(3).apply { color = android.graphics.Color.rgb(40,145,90) }
                val notePaint = android.text.TextPaint(3).apply {
                    color = android.graphics.Color.rgb(45, 55, 65)
                    textSize = 7.2f
                    typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
                }
                val eventPaint = android.graphics.Paint(3).apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
                val eventTitlePaint = android.graphics.Paint(3).apply {
                    style = android.graphics.Paint.Style.FILL
                    textSize = 7.5f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                }
                val xMargin=44f*7f;val yMargin=(38f*7f+34f)/2f;val heading=72f
                c.save();c.translate(offset.x,offset.y);c.scale(scale,scale);c.translate(xMargin,yMargin)
                val cw=44f;val ch=38f;val mw=cw*7;val mh=ch*7+34f;val gap=48f
                val boardWidth=columns*(mw+gap)-gap
                val headingPaint=android.graphics.Paint(3).apply{color=android.graphics.Color.rgb(35,35,35);textSize=30f;textAlign=android.graphics.Paint.Align.CENTER;typeface=android.graphics.Typeface.create("serif",android.graphics.Typeface.NORMAL)}
                c.drawText(timeline.name,boardWidth/2f,42f,headingPaint)
                for (i in 0 until count) {
                    val m = first.plusMonths(i.toLong()); val col = i % columns; val row = i / columns
                    val l=col*(mw+gap);val t=heading+row*(mh+24f)
                    if (selectedMonth == m) { c.drawRect(l-2,t-2,l+mw+2,t+mh+2,goldFill); c.drawRect(l-2,t-2,l+mw+2,t+mh+2,goldBorder) }
                    txt.textSize = 17f; c.drawText(m.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + m.year,l,t+20,txt)
                    txt.textSize = 10f
                    listOf("Sun","Mon","Tue","Wed","Thu","Fri","Sat").forEachIndexed { d,s -> c.drawText(s,l+d*cw+3,t+31,small) }
                    for (w in 0..5) for (d in 0..6) c.drawRect(l+d*cw,t+34+w*ch,l+(d+1)*cw,t+34+(w+1)*ch,grid)
                    val off = m.atDay(1).dayOfWeek.value % 7
                    for (d in 1..m.lengthOfMonth()) {
                        val date=m.atDay(d); val slot=off+d-1; val x=l+(slot%7)*cw; val y=t+34+(slot/7)*ch
                        if (selectedDate==date) { c.drawRect(x+1,y+1,x+cw-1,y+ch-1,blueFill); c.drawRect(x+1,y+1,x+cw-1,y+ch-1,blueBorder) }
                        // Date numbers remain fixed in the upper-left corner at every zoom level.
                        c.drawText(d.toString(),x+4,y+13,small)

                        // Diary text is confined to the large right-hand quadrant; the left strip remains reserved for photos.
                        val entries=noteContent[date].orEmpty()
                        if(entries.isNotEmpty()&&scale>=1.25f){
                            val base=when{entries.size>=4->3.0f;entries.size>=2->3.6f;else->4.5f}
                            notePaint.textSize=(base/scale.coerceAtLeast(1f).pow(0.55f)).coerceAtLeast(0.75f)
                            notePaint.letterSpacing=0f
                            notePaint.textScaleX=1f
                            val availableWidth=cw-17f
                            val lineHeight=notePaint.textSize*1.32f
                            val maxLines=((ch-18f)/lineHeight).toInt().coerceIn(1,18)
                            val wrapped=mutableListOf<String>()
                            entries.forEachIndexed { ei,entry ->
                                entry.replace("\r","").split("\n").forEach { paragraph ->
                                    var current=""
                                    paragraph.split(Regex("\\s+")).forEach { word ->
                                        if(word.isNotBlank()){
                                            val candidate=if(current.isEmpty())word else "$current $word"
                                            if(notePaint.measureText(candidate)<=availableWidth)current=candidate
                                            else {if(current.isNotEmpty())wrapped.add(current);current=android.text.TextUtils.ellipsize(word,notePaint,availableWidth,android.text.TextUtils.TruncateAt.END).toString()}
                                        }
                                    }
                                    if(current.isNotEmpty())wrapped.add(current)
                                }
                                if(ei<entries.lastIndex)wrapped.add("")
                            }
                            c.save();c.clipRect(x+14f,y+15f,x+cw-2f,y+ch-3f)
                            var baseline=y+15f+notePaint.textSize
                            wrapped.take(maxLines).forEach { line->if(line.isNotEmpty())c.drawText(line,x+14f,baseline,notePaint);baseline+=lineHeight}
                            c.restore()
                        } else if(date in noteDates) c.drawCircle(x+cw-6,y+7,2.5f,marker)
                    }

                    // Draw event tracks after the date cells so they cross the cell borders cleanly.
                    // Lane order is stable, and stroke width reduces as the user zooms in.
                    for (d in 1..m.lengthOfMonth()) {
                        val date = m.atDay(d)
                        val slot = off + d - 1
                        val x = l + (slot % 7) * cw
                        val y = t + 34 + (slot / 7) * ch
                        val activeEvents = events.filter { date >= it.start && date <= it.end }.sortedBy { it.id }
                        val stroke=6.0f/scale.coerceAtLeast(1f).pow(0.35f)
                        val laneGap=maxOf(stroke*1.55f,5.0f/scale.coerceAtLeast(1f).pow(0.15f))
                        activeEvents.forEachIndexed { lane, event ->
                            val yy = y + ch - 3.2f - lane * laneGap
                            eventPaint.color = event.color
                            eventPaint.strokeWidth = stroke
                            c.drawLine(x, yy, x + cw, yy, eventPaint)
                            if(scale>=2.8f && event.title.isNotBlank()) {
                                val titleSize=6.5f/scale.coerceAtLeast(1f).pow(0.55f)
                                eventTitlePaint.textSize=titleSize
                                eventTitlePaint.textAlign=android.graphics.Paint.Align.CENTER
                                val outline=android.graphics.Paint(eventTitlePaint).apply{color=android.graphics.Color.BLACK;style=android.graphics.Paint.Style.STROKE;strokeWidth=2.2f;strokeJoin=android.graphics.Paint.Join.ROUND}
                                eventTitlePaint.color=android.graphics.Color.WHITE;eventTitlePaint.style=android.graphics.Paint.Style.FILL
                                val label=android.text.TextUtils.ellipsize(event.title,android.text.TextPaint(eventTitlePaint),cw-4f,android.text.TextUtils.TruncateAt.END).toString()
                                c.save();c.clipRect(x+1f,yy-stroke,x+cw-1f,yy+stroke)
                                c.drawText(label,x+cw/2f,yy+titleSize*0.34f,outline)
                                c.drawText(label,x+cw/2f,yy+titleSize*0.34f,eventTitlePaint)
                                c.restore()
                            }
                        }
                    }
                }
                c.restore()
            }
        }
        Column(Modifier.width(25.dp).fillMaxHeight().background(Color(0xFFF1F1F1)),horizontalAlignment=Alignment.CenterHorizontally) {
            Text("▲",fontSize=10.sp,modifier=Modifier.clickable{shiftBoard(0f,100f)})
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical=4.dp).background(Color(0xFFE0E0E0),RoundedCornerShape(5.dp)).pointerInput(scale,viewportSize) {
                detectTapGestures { tap ->
                    val mh=38f*7f+34f;val rows=(count+columns-1)/columns
                    val content=(72f+rows*(mh+24f)-24f+mh/2f*2f)*scale
                    val range=(content-viewportSize.height).coerceAtLeast(0f)
                    offset=Offset(offset.x,-range*(tap.y/size.height).coerceIn(0f,1f))
                }
            },contentAlignment=Alignment.Center) { Box(Modifier.width(7.dp).fillMaxHeight(verticalThumb).offset(y=with(density){(verticalThumbPos*viewportSize.height*(1f-verticalThumb)).toDp()}).pointerInput(verticalRange,verticalThumb){detectDragGestures{change,drag->change.consume();val track=(viewportSize.height*(1f-verticalThumb)).coerceAtLeast(1f);offset=Offset(offset.x,(offset.y-drag.y/track*verticalRange).coerceIn(-verticalRange,0f))}}.background(Color(0xFF777777),RoundedCornerShape(5.dp))) }
            Text("▼",fontSize=10.sp,modifier=Modifier.clickable{shiftBoard(0f,-100f)})
        }
        }
        Row(Modifier.fillMaxWidth().height(24.dp).background(Color(0xFFF1F1F1)),verticalAlignment=Alignment.CenterVertically) {
            Text("◀",fontSize=10.sp,modifier=Modifier.clickable{shiftBoard(100f,0f)}.padding(horizontal=7.dp))
            Box(Modifier.weight(1f).fillMaxHeight().padding(vertical=5.dp).background(Color(0xFFE0E0E0),RoundedCornerShape(5.dp)).pointerInput(scale,viewportSize) {
                detectTapGestures { tap ->
                    val content=(columns*(44f*7f+48f)-48f+2f*44f*7f)*scale
                    val range=(content-viewportSize.width).coerceAtLeast(0f)
                    offset=Offset(-range*(tap.x/size.width).coerceIn(0f,1f),offset.y)
                }
            },contentAlignment=Alignment.CenterStart) { Box(Modifier.fillMaxWidth(horizontalThumb).fillMaxHeight().offset(x=with(density){(horizontalThumbPos*viewportSize.width*(1f-horizontalThumb)).toDp()}).pointerInput(horizontalRange,horizontalThumb){detectDragGestures{change,drag->change.consume();val track=(viewportSize.width*(1f-horizontalThumb)).coerceAtLeast(1f);offset=Offset((offset.x-drag.x/track*horizontalRange).coerceIn(-horizontalRange,0f),offset.y)}}.background(Color(0xFF777777),RoundedCornerShape(5.dp))) }
            Text("▶",fontSize=10.sp,modifier=Modifier.clickable{shiftBoard(-100f,0f)}.padding(horizontal=7.dp))
        }
    }

    if(showLeavePrompt) AlertDialog(onDismissRequest={showLeavePrompt=false},title={Text("Leave timeline?")},text={Text("Would you like to save before leaving?")},confirmButton={TextButton(onClick={saveNow();showLeavePrompt=false;onBack()}){Text("Save and leave")}},dismissButton={TextButton(onClick={showLeavePrompt=false;onBack()}){Text("Leave anyway")}})

    if (showRename) AlertDialog(
        onDismissRequest = { showRename = false },
        title = { Text("Rename Timeline") },
        text = { OutlinedTextField(renameDraft, { renameDraft = it }, label = { Text("Timeline name") }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (renameDraft.isNotBlank()) onRename(renameDraft.trim()); showRename = false }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } }
    )

    if (showSettings) AlertDialog(
        onDismissRequest = { showSettings = false },
        title = { Text("Calendar Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Months per row")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    (1..6).forEach { n ->
                        FilterChip(selected = cfgCols.toIntOrNull() == n, onClick = { cfgCols = n.toString() }, label = { Text(n.toString()) }, modifier = Modifier.padding(end = 3.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            val n = cfgCols.toIntOrNull()
            if (n != null && n in 1..6) {
                columns = n
                prefs.edit().putInt("months_per_row", n).apply()
                onColumnsChanged(n)
                offset = Offset.Zero; scale = 1f; showSettings = false
            }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Cancel") } }
    )

    if (showNotes && selectedDate != null) AlertDialog(onDismissRequest = { showNotes = false }, title = { Text("Diary entries — $selectedDate") }, text = {
        Column(Modifier.heightIn(max = 370.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (notes.isEmpty()) Text("No entries yet.")
            notes.forEachIndexed { i,n ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { draft = n; editIndex = i }, modifier = Modifier.weight(1f)) { Text(n.replace("\n"," ").take(70), maxLines = 2) }
                    TextButton(onClick = { notes = notes.filterIndexed { j, _ -> j != i }; storeNotes(prefs, selectedDate!!, notes); noteDates = noteDateSet(prefs); noteContent = loadNoteContent(prefs); dirty=true;saveStatus="Unsaved changes";onTouched() }) { Text("Delete") }
                }
            }
            OutlinedTextField(draft, { draft = it }, label = { Text(if (editIndex >= 0) "Edit entry" else "New entry") }, minLines = 3)
            Row {
                TextButton(onClick = {
                    if (draft.isNotBlank()) {
                        val updated = notes.toMutableList()
                        if (editIndex in updated.indices) updated[editIndex] = draft.trim() else updated.add(draft.trim())
                        notes = updated; storeNotes(prefs, selectedDate!!, notes); noteDates = noteDateSet(prefs); noteContent = loadNoteContent(prefs); dirty=true;saveStatus="Unsaved changes";onTouched();draft="";editIndex=-1
                    }
                }) { Text(if (editIndex >= 0) "Update" else "Add entry") }
                TextButton(onClick = { draft = ""; editIndex = -1 }) { Text("Clear") }
            }
        }
    }, confirmButton = { TextButton(onClick = { showNotes = false }) { Text("Done") } })

    if (showEvent && selectedDate != null) AlertDialog(onDismissRequest = { showEvent = false }, title = { Text("Multi-day event") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(eventName, { eventName = it }, label = { Text("Event name") }, singleLine = true)
            OutlinedTextField(eventStart, { eventStart = it }, label = { Text("Start (YYYY-MM-DD)") }, singleLine = true)
            OutlinedTextField(eventEnd, { eventEnd = it }, label = { Text("End (YYYY-MM-DD)") }, singleLine = true)
            TextButton(onClick = { eventColor = (eventColor + 1) % colors.size }) { Text("Change line color", color = Color(colors[eventColor])) }
        }
    }, confirmButton = { TextButton(onClick = {
        val a = runCatching { LocalDate.parse(eventStart.trim()) }.getOrNull()
        val b = runCatching { LocalDate.parse(eventEnd.trim()) }.getOrNull()
        if (eventName.isNotBlank() && a != null && b != null && !b.isBefore(a)) {
            events = events + Event(System.currentTimeMillis(), eventName.trim(), a, b, colors[eventColor])
            prefs.edit().putString("events",writeEvents(events)).apply();dirty=true;saveStatus="Unsaved changes";onTouched();showEvent=false
        }
    }) { Text("Save event") } }, dismissButton = { TextButton(onClick = { showEvent = false }) { Text("Cancel") } })
}

private fun loadTimelines(context: Context): List<Timeline> {
    val home = context.getSharedPreferences("calendar_home", Context.MODE_PRIVATE)
    val saved = home.getString("timelines", null)
    if (!saved.isNullOrBlank()) return runCatching {
        val a = JSONArray(saved)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Timeline(o.getString("id"),o.getString("name"),o.getString("first"),o.getString("last"),o.optInt("columns",3).coerceIn(1,6),o.optInt("color",0xFF7350B4.toInt()),o.optLong("lastEdited",System.currentTimeMillis()))
        }
    }.getOrDefault(emptyList())

    // One-time migration: preserve the existing single-calendar data as the first timeline.
    val old = context.getSharedPreferences("calendar_notes", Context.MODE_PRIVATE)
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
    val initial = listOf(Timeline(id, "My First Timeline", first, last, columns))
    saveTimelines(home, initial)
    home.edit().putString("last_timeline", id).apply()
    return initial
}

private fun saveTimelines(prefs: android.content.SharedPreferences, items: List<Timeline>) {
    val a = JSONArray()
    items.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("first", it.first).put("last", it.last).put("columns",it.columns).put("color",it.color).put("lastEdited",it.lastEdited)) }
    prefs.edit().putString("timelines", a.toString()).apply()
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
                val entries=if(multi)raw.split('\u001e').filter{it.isNotBlank()} else listOf(raw)
                if(entries.isNotEmpty())result[date]=entries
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
