package com.haplessyank.calendarwhiteboard

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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

private data class Event(val id: Long, val title: String, val start: LocalDate, val end: LocalDate, val color: Int)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize(), color = Color.White) { CalendarWorkspace() } } }
    }
}

@Composable
private fun CalendarWorkspace() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("calendar_notes", Context.MODE_PRIVATE) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }
    var selectedMonth by remember { mutableStateOf<YearMonth?>(null) }
    var firstText by remember { mutableStateOf(prefs.getString("first_month", "2026-01") ?: "2026-01") }
    var lastText by remember { mutableStateOf(prefs.getString("last_month", "2026-12") ?: "2026-12") }
    var columns by remember { mutableIntStateOf(prefs.getInt("months_per_row", 3).coerceIn(1, 6)) }
    val first = runCatching { YearMonth.parse(firstText) }.getOrDefault(YearMonth.of(2026, 1))
    val last = runCatching { YearMonth.parse(lastText) }.getOrDefault(first)
    val count = (((last.year - first.year) * 12) + last.monthValue - first.monthValue + 1).coerceIn(1, 240)
    var noteDates by remember { mutableStateOf(noteDateSet(prefs)) }
    var notes by remember { mutableStateOf(listOf<String>()) }
    var draft by remember { mutableStateOf("") }
    var editIndex by remember { mutableIntStateOf(-1) }
    var showNotes by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var cfgFirst by remember { mutableStateOf(firstText) }
    var cfgLast by remember { mutableStateOf(lastText) }
    var cfgCols by remember { mutableStateOf(columns.toString()) }
    var events by remember { mutableStateOf(readEvents(prefs.getString("events", "[]") ?: "[]")) }
    var showEvent by remember { mutableStateOf(false) }
    var eventName by remember { mutableStateOf("") }
    var eventStart by remember { mutableStateOf("") }
    var eventEnd by remember { mutableStateOf("") }
    var eventColor by remember { mutableIntStateOf(0) }
    val colors = listOf(0xFF7350B4.toInt(), 0xFF237DBE.toInt(), 0xFF28915A.toInt(), 0xFFD27D23.toInt(), 0xFFC3414B.toInt())

    Box(Modifier.fillMaxSize().background(Color.White)
        .pointerInput(Unit) {
            detectTransformGestures { center, pan, zoom, _ ->
                val s = (scale * zoom).coerceIn(0.75f, 72f)
                offset = center - (center - offset) * (s / scale) + pan
                scale = s
            }
        }
        .pointerInput(scale, offset, firstText, lastText, columns) {
            detectTapGestures { tap ->
                val pt = (tap - offset) / scale
                val cw = 44f; val ch = 38f; val mw = cw * 7; val mh = ch * 7 + 34f; val gap = 24f
                val col = floor(pt.x / (mw + gap)).toInt()
                val row = floor(pt.y / (mh + gap)).toInt()
                val index = row * columns + col
                if (index in 0 until count && col in 0 until columns && row >= 0) {
                    val x = pt.x - col * (mw + gap); val y = pt.y - row * (mh + gap)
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
            c.save(); c.translate(offset.x, offset.y); c.scale(scale, scale)
            val cw = 44f; val ch = 38f; val mw = cw * 7; val mh = ch * 7 + 34f; val gap = 24f
            for (i in 0 until count) {
                val m = first.plusMonths(i.toLong()); val col = i % columns; val row = i / columns
                val l = col * (mw + gap); val t = row * (mh + gap)
                if (selectedMonth == m) { c.drawRect(l-2,t-2,l+mw+2,t+mh+2,goldFill); c.drawRect(l-2,t-2,l+mw+2,t+mh+2,goldBorder) }
                txt.textSize = 17f; c.drawText(m.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + m.year,l,t+20,txt)
                txt.textSize = 10f
                listOf("Sun","Mon","Tue","Wed","Thu","Fri","Sat").forEachIndexed { d,s -> c.drawText(s,l+d*cw+3,t+31,small) }
                for (w in 0..5) for (d in 0..6) c.drawRect(l+d*cw,t+34+w*ch,l+(d+1)*cw,t+34+(w+1)*ch,grid)
                val off = m.atDay(1).dayOfWeek.value % 7
                for (d in 1..m.lengthOfMonth()) {
                    val date=m.atDay(d); val slot=off+d-1; val x=l+(slot%7)*cw; val y=t+34+(slot/7)*ch
                    if (selectedDate==date) { c.drawRect(x+1,y+1,x+cw-1,y+ch-1,blueFill); c.drawRect(x+1,y+1,x+cw-1,y+ch-1,blueBorder) }
                    c.drawText(d.toString(),x+4,y+13,small)
                    if (date in noteDates) c.drawCircle(x+cw-6,y+7,2.5f,marker)
                    events.filter { date >= it.start && date <= it.end }.take(3).forEachIndexed { track,e ->
                        val p=android.graphics.Paint(3).apply { color=e.color; style=android.graphics.Paint.Style.STROKE; strokeWidth=3.2f }
                        val yy=y+ch-4-track*4
                        c.drawLine(x+2,yy,x+cw-2,yy,p)
                        if (date==e.start) { p.style=android.graphics.Paint.Style.FILL; p.textSize=7.5f; c.drawText(e.title.take(12),x+3,yy-3,p) }
                    }
                }
            }
            c.restore()
        }
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.White.copy(alpha=.94f)).padding(5.dp), verticalAlignment=Alignment.CenterVertically) {
            val label = selectedDate?.format(DateTimeFormatter.ofPattern("MMM d, yyyy")) ?: selectedMonth?.let { it.month.getDisplayName(TextStyle.FULL,Locale.getDefault())+" "+it.year } ?: "Calendar Whiteboard"
            Text(label, Modifier.weight(1f), fontSize=11.sp, maxLines=1)
            if (selectedDate != null) {
                TextButton(onClick={
                    val d=selectedDate!!; val raw=prefs.getString("notes_$d",null)
                    notes=raw?.split("\u001e")?.filter{it.isNotBlank()} ?: listOfNotNull(prefs.getString("note_$d",null)?.takeIf{it.isNotBlank()})
                    draft=""; editIndex=-1; showNotes=true
                },contentPadding=PaddingValues(horizontal=4.dp)){Text("Notes",fontSize=11.sp)}
                TextButton(onClick={ eventName=""; eventStart=selectedDate.toString(); eventEnd=selectedDate.toString(); eventColor=0; showEvent=true },contentPadding=PaddingValues(horizontal=4.dp)){Text("Event",fontSize=11.sp)}
            }
            TextButton(onClick={cfgFirst=firstText;cfgLast=lastText;cfgCols=columns.toString();showSettings=true},contentPadding=PaddingValues(horizontal=4.dp)){Text("Range",fontSize=11.sp)}
        }
    }

    if (showSettings) AlertDialog(onDismissRequest={showSettings=false},title={Text("Calendar range and layout")},text={
        Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
            Text("Use YYYY-MM. Up to 20 years.")
            OutlinedTextField(cfgFirst,{cfgFirst=it},label={Text("First month")},singleLine=true)
            OutlinedTextField(cfgLast,{cfgLast=it},label={Text("Last month")},singleLine=true)
            OutlinedTextField(cfgCols,{cfgCols=it.filter(Char::isDigit).take(1)},label={Text("Months per row (1–6)")},singleLine=true)
        }
    },confirmButton={TextButton(onClick={
        val a=runCatching{YearMonth.parse(cfgFirst.trim())}.getOrNull()
        val b=runCatching{YearMonth.parse(cfgLast.trim())}.getOrNull()
        val n=cfgCols.toIntOrNull()
        if(a!=null&&b!=null&&!b.isBefore(a)&&n!=null&&n in 1..6&&((b.year-a.year)*12+b.monthValue-a.monthValue+1)<=240){
            firstText=a.toString();lastText=b.toString();columns=n
            prefs.edit().putString("first_month",firstText).putString("last_month",lastText).putInt("months_per_row",columns).apply()
            selectedDate=null;selectedMonth=null;offset=Offset.Zero;scale=1f;showSettings=false
        }
    }){Text("Save")}},dismissButton={TextButton(onClick={showSettings=false}){Text("Cancel")}})

    if (showNotes && selectedDate!=null) AlertDialog(onDismissRequest={showNotes=false},title={Text("Diary entries — $selectedDate")},text={
        Column(Modifier.heightIn(max=370.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)){
            if(notes.isEmpty()) Text("No entries yet.")
            notes.forEachIndexed { i,n ->
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick={draft=n;editIndex=i},modifier=Modifier.weight(1f)){Text(n.replace("\n"," ").take(70),maxLines=2)}
                    TextButton(onClick={notes=notes.filterIndexed{j,_->j!=i};storeNotes(prefs,selectedDate!!,notes);noteDates=noteDateSet(prefs)}){Text("Delete")}
                }
            }
            OutlinedTextField(draft,{draft=it},label={Text(if(editIndex>=0)"Edit entry" else "New entry")},minLines=3)
            Row {
                TextButton(onClick={
                    if(draft.isNotBlank()){
                        val updated=notes.toMutableList()
                        if(editIndex in updated.indices) updated[editIndex]=draft.trim() else updated.add(draft.trim())
                        notes=updated;storeNotes(prefs,selectedDate!!,notes);noteDates=noteDateSet(prefs);draft="";editIndex=-1
                    }
                }){Text(if(editIndex>=0)"Update" else "Add entry")}
                TextButton(onClick={draft="";editIndex=-1}){Text("Clear")}
            }
        }
    },confirmButton={TextButton(onClick={showNotes=false}){Text("Done")}})

    if (showEvent && selectedDate!=null) AlertDialog(onDismissRequest={showEvent=false},title={Text("Multi-day event")},text={
        Column(verticalArrangement=Arrangement.spacedBy(7.dp)){
            OutlinedTextField(eventName,{eventName=it},label={Text("Event name")},singleLine=true)
            OutlinedTextField(eventStart,{eventStart=it},label={Text("Start (YYYY-MM-DD)")},singleLine=true)
            OutlinedTextField(eventEnd,{eventEnd=it},label={Text("End (YYYY-MM-DD)")},singleLine=true)
            TextButton(onClick={eventColor=(eventColor+1)%colors.size}){Text("Change line color",color=Color(colors[eventColor]))}
        }
    },confirmButton={TextButton(onClick={
        val a=runCatching{LocalDate.parse(eventStart.trim())}.getOrNull()
        val b=runCatching{LocalDate.parse(eventEnd.trim())}.getOrNull()
        if(eventName.isNotBlank()&&a!=null&&b!=null&&!b.isBefore(a)){
            events=events+Event(System.currentTimeMillis(),eventName.trim(),a,b,colors[eventColor])
            prefs.edit().putString("events",writeEvents(events)).apply();showEvent=false
        }
    }){Text("Save event")}},dismissButton={TextButton(onClick={showEvent=false}){Text("Cancel")}})
}

private fun noteDateSet(p: android.content.SharedPreferences): Set<LocalDate> =
    p.all.keys.filter{it.startsWith("notes_")||it.startsWith("note_")}.mapNotNull{runCatching{LocalDate.parse(it.removePrefix("notes_").removePrefix("note_"))}.getOrNull()}.toSet()

private fun storeNotes(p: android.content.SharedPreferences,d:LocalDate,items:List<String>){
    val e=p.edit()
    if(items.isEmpty())e.remove("notes_$d") else e.putString("notes_$d",items.joinToString("\u001e"))
    e.remove("note_$d").apply()
}

private fun writeEvents(items:List<Event>):String{
    val a=JSONArray()
    items.forEach{a.put(JSONObject().put("id",it.id).put("title",it.title).put("start",it.start.toString()).put("end",it.end.toString()).put("color",it.color))}
    return a.toString()
}

private fun readEvents(raw:String):List<Event> = runCatching{
    val a=JSONArray(raw)
    (0 until a.length()).map{val o=a.getJSONObject(it);Event(o.getLong("id"),o.getString("title"),LocalDate.parse(o.getString("start")),LocalDate.parse(o.getString("end")),o.getInt("color"))}
}.getOrDefault(emptyList())
