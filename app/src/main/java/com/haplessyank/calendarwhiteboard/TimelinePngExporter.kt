package com.haplessyank.calendarwhiteboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A standalone flattened renderer. It deliberately does not use the live Canvas,
 * live tile cache, viewport zoom, or selected-date/month state.
 */
internal object TimelinePngExporter {
    private data class ExportEvent(val id: Long, val title: String, val start: LocalDate, val end: LocalDate, val color: Int)

    suspend fun export(
        context: Context,
        timeline: ExportTimeline,
        destination: Uri,
        selectedPhotos: Map<String, Int>,
        onProgress: (Int) -> Unit
    ) {
        val prefs = context.getSharedPreferences("timeline_data_${timeline.id}", Context.MODE_PRIVATE)
        val first = YearMonth.parse(timeline.first)
        val last = YearMonth.parse(timeline.last)
        val count = (((last.year-first.year)*12)+last.monthValue-first.monthValue+1).coerceIn(1,240)
        val columns = timeline.columns.coerceIn(1,6)
        val cw=44f; val ch=38f; val mw=cw*7f; val mh=ch*7f+34f; val gap=48f
        val heading=72f; val xMargin=mw; val yMargin=mh/2f
        val rows=(count+columns-1)/columns
        val boardWidth=columns*(mw+gap)-gap
        val boardHeight=heading+rows*(mh+24f)-24f
        val logicalWidth=2f*xMargin+boardWidth
        val logicalHeight=2f*yMargin+boardHeight
        // Keep the proven 24+ month scale unchanged. For timelines of up to
        // 12 months, use a larger scale so their total pixel area is comparable
        // to the longer export while respecting the same 30,000 px dimension cap.
        val requestedScale = if (count <= 12) 10.7f else 8f
        val scale = min(requestedScale, 30000f / max(logicalWidth, logicalHeight)).coerceAtLeast(0.35f)
        val width = (logicalWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (logicalHeight * scale).roundToInt().coerceAtLeast(1)
        // Smaller strips reduce peak bitmap allocation on lower-memory tablets.
        val bandHeight = 512
        val bandCount = (height + bandHeight - 1) / bandHeight
        val dark = context.getSharedPreferences("calendar_home", Context.MODE_PRIVATE).getString("app_theme","dark") != "light"
        context.contentResolver.openOutputStream(destination, "w")?.use { output ->
                val png = StreamingPngWriter(output, 100L * 1024L * 1024L)
                png.begin(width, height)
                for (bandIndex in 0 until bandCount) {
                    kotlinx.coroutines.yield()
                    val bandTop = bandIndex * bandHeight
                    val thisBandHeight = min(bandHeight, height - bandTop)
                    val bitmap = Bitmap.createBitmap(width, thisBandHeight, Bitmap.Config.RGB_565)
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(if(dark) android.graphics.Color.rgb(85,88,93) else android.graphics.Color.WHITE)
                        canvas.save()
                        canvas.scale(scale, scale)
                        canvas.translate(0f, -bandTop / scale)
            val fg=if(dark) android.graphics.Color.WHITE else android.graphics.Color.BLACK
            val titleSize=prefs.getFloat("title_size",30f)
            val title=Paint(3).apply { color=fg; textSize=titleSize; textAlign=Paint.Align.CENTER; typeface=android.graphics.Typeface.create("serif",0) }
            val monthPaint=Paint(3).apply { color=fg; textSize=17f }
            val small=Paint(3).apply { color=if(dark)android.graphics.Color.WHITE else android.graphics.Color.DKGRAY; textSize=10f }
            val grid=Paint(3).apply { color=if(dark)android.graphics.Color.rgb(160,165,171) else android.graphics.Color.LTGRAY; style=Paint.Style.STROKE; strokeWidth=1f }
            val datePaint=TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color=fg; textSize=8.6f; textAlign=Paint.Align.CENTER; typeface=android.graphics.Typeface.create("sans-serif-medium",0) }
            val holidayPaint=TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color=fg; textSize=3.7f; letterSpacing=.02f }
            val emojiPaint=TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color=fg; textSize=4.7f }
            val notePaint=TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color=if(dark)android.graphics.Color.WHITE else android.graphics.Color.rgb(45,55,65); textSize=7.2f; letterSpacing=.025f }
            val eventPaint=Paint(3).apply { style=Paint.Style.STROKE; strokeCap=Paint.Cap.ROUND }
            val eventTitlePaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color=android.graphics.Color.WHITE; textSize=3.4f; textAlign=Paint.Align.CENTER; letterSpacing=.025f }
            val photoPaint=Paint(3).apply { isFilterBitmap=true; isAntiAlias=true }
            canvas.drawText(timeline.name, xMargin+boardWidth/2f, yMargin+42f, title)

            val events=runCatching {
                val array=JSONArray(prefs.getString("events","[]") ?: "[]")
                (0 until array.length()).map { i ->
                    val o=array.getJSONObject(i)
                    ExportEvent(o.optLong("id"),o.optString("title"),LocalDate.parse(o.getString("start")),LocalDate.parse(o.getString("end")),o.optInt("color",0xFF7350B4.toInt()))
                }
            }.getOrDefault(emptyList()).sortedBy { it.id }

            for (index in 0 until count) {
                kotlinx.coroutines.yield()
                val month=first.plusMonths(index.toLong())
                val left=xMargin+(index%columns)*(mw+gap)
                val top=yMargin+heading+(index/columns)*(mh+24f)
                canvas.drawText(month.month.getDisplayName(TextStyle.FULL,Locale.getDefault())+" "+month.year,left,top+20f,monthPaint)
                listOf("Sun","Mon","Tue","Wed","Thu","Fri","Sat").forEachIndexed { day,label -> canvas.drawText(label,left+day*cw+3f,top+31f,small) }
                for(week in 0..5) for(day in 0..6) canvas.drawRect(left+day*cw,top+34f+week*ch,left+(day+1)*cw,top+34f+(week+1)*ch,grid)
                val offset=month.atDay(1).dayOfWeek.value%7
                for(day in 1..month.lengthOfMonth()) {
                    val date=month.atDay(day); val slot=offset+day-1
                    val x=left+(slot%7)*cw; val y=top+34f+(slot/7)*ch
                    val shapeRaw=prefs.getString("date_shape_$date",null)
                    var shapeBottom=10f
                    if(shapeRaw!=null) runCatching {
                        val so=JSONObject(shapeRaw); val shape=so.optString("shape","none"); val fill=so.optBoolean("fill",false); val color=so.optInt("color",0xFFD63B35.toInt())
                        val radius=when(shape){"star"->11.2f;"square","hexagon"->8.1f;else->8.8f}
                        shapeBottom=7f+when(shape){"star"->11.2f;"square","hexagon"->8.1f;"circle"->8.8f;"triangle"->10.3f;else->3f}
                        val p=Paint(3).apply { this.color=color; style=if(fill)Paint.Style.FILL else Paint.Style.STROKE; strokeWidth=1.5f }
                        val cx=x+7f; val cy=y+7f
                        when(shape) {
                            "circle"->canvas.drawCircle(cx,cy,radius,p)
                            "square"->canvas.drawRect(cx-radius,cy-radius,cx+radius,cy+radius,p)
                            "triangle"->{val path=Path().apply{moveTo(cx,cy-radius-1.5f);lineTo(cx+radius,cy+radius-1.5f);lineTo(cx-radius,cy+radius-1.5f);close()};canvas.drawPath(path,p)}
                            "hexagon","star"->{val path=Path();val n=if(shape=="star")10 else 6;for(k in 0 until n){val a=if(shape=="star")Math.PI*k/5-Math.PI/2 else Math.PI*k/3;val r=if(shape=="star"&&k%2==1)radius*.45f else radius;val px=cx+(r*cos(a)).toFloat();val py=cy+(r*sin(a)).toFloat();if(k==0)path.moveTo(px,py)else path.lineTo(px,py)};path.close();canvas.drawPath(path,p)}
                        }
                        val lum=.299*android.graphics.Color.red(color)+.587*android.graphics.Color.green(color)+.114*android.graphics.Color.blue(color)
                        datePaint.color=if(fill){if(lum<145)android.graphics.Color.WHITE else android.graphics.Color.BLACK}else fg
                    }
                    if(shapeRaw==null) datePaint.color=fg
                    canvas.drawText("%02d".format(day),x+7f,y+10f,datePaint)

                    var holidayRows=0
                    holidayLabels(date).forEach { label ->
                        val startX=12f
                        if(label.contains(" · ")) {
                            val halves=label.split(" · ",limit=2);val firstPart=halves[0].trim()
                            val emoji=firstPart.substringBefore(" ");val words=firstPart.substringAfter(" ","");val second=halves.getOrElse(1){""}
                            emojiPaint.textSize=4.7f;holidayPaint.textSize=3.5f
                            val ew=emojiPaint.measureText(emoji);val avail=(cw-startX-ew-2f).coerceAtLeast(1f)
                            while(holidayPaint.textSize>1f&&holidayPaint.measureText(words)>avail)holidayPaint.textSize-=.15f
                            canvas.drawText(emoji,x+startX,y+7f+holidayRows*5.3f,emojiPaint)
                            canvas.drawText(TextUtils.ellipsize(words,holidayPaint,avail,TextUtils.TruncateAt.END).toString(),x+startX+ew+2f,y+7f+holidayRows*5.3f,holidayPaint);holidayRows++
                            holidayPaint.textSize=3.5f;val secondAvail=(cw-startX-2f).coerceAtLeast(1f)
                            while(holidayPaint.textSize>1f&&holidayPaint.measureText(second)>secondAvail)holidayPaint.textSize-=.15f
                            canvas.drawText(TextUtils.ellipsize(second,holidayPaint,secondAvail,TextUtils.TruncateAt.END).toString(),x+startX,y+7f+holidayRows*5.3f,holidayPaint);holidayRows++
                        } else {
                            val emoji=label.substringBefore(" ");val words=label.substringAfter(" ","")
                            emojiPaint.textSize=4.7f;holidayPaint.textSize=3.7f
                            val ew=emojiPaint.measureText(emoji);val avail=(cw-startX-ew-2f).coerceAtLeast(1f)
                            while(holidayPaint.textSize>1f&&holidayPaint.measureText(words)>avail)holidayPaint.textSize-=.2f
                            canvas.drawText(emoji,x+startX,y+7f+holidayRows*5.3f,emojiPaint)
                            canvas.drawText(TextUtils.ellipsize(words,holidayPaint,avail,TextUtils.TruncateAt.END).toString(),x+startX+ew+2f,y+7f+holidayRows*5.3f,holidayPaint);holidayRows++
                        }
                    }
                    val active=events.filter{date>=it.start&&date<=it.end}
                    val stroke=6f/24f.pow(.35f);val laneGap=max(stroke*1.55f,5f/24f.pow(.15f))
                    val diaryBottom=(ch-3.2f-active.size*laneGap-stroke*.2f).coerceAtLeast(17f)
                    val contentTop=y+max(13f,max(shapeBottom+1.5f,(if(holidayRows==0)0f else holidayRows*5.3f)+4f))
                    val contentBottom=y+diaryBottom
                    val uris=runCatching{val a=JSONArray(prefs.getString("photos_$date","[]")?:"[]");(0 until a.length()).map{a.optString(it)}}.getOrDefault(emptyList())
                    val photoIndex=(selectedPhotos[date.toString()] ?: 0).coerceIn(0,(uris.size-1).coerceAtLeast(0))
                    val photoUri=uris.getOrNull(photoIndex)
                    if(!photoUri.isNullOrBlank()&&contentBottom>contentTop+3f) {
                        val photo=runCatching {
                            val uri=Uri.parse(photoUri)
                            if(uri.scheme=="file") BitmapFactory.decodeFile(uri.path)
                            else context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it)}
                        }.getOrNull()
                        if(photo!=null) {
                            val box=RectF(x+2f,contentTop,x+18f,contentBottom)
                            val whole=active.isNotEmpty()||photo.width<=photo.height
                            val wr=box.width()/photo.width;val hr=box.height()/photo.height;val ratio=if(whole)min(wr,hr)else max(wr,hr)
                            val dw=photo.width*ratio;val dh=photo.height*ratio
                            val dest=RectF(box.centerX()-dw/2f,box.centerY()-dh/2f,box.centerX()+dw/2f,box.centerY()+dh/2f)
                            canvas.save();canvas.clipRect(box);canvas.drawBitmap(photo,null,dest,photoPaint);canvas.restore()
                            photo.recycle()
                        }
                    }
                    val diary=prefs.getString("notes_$date",null)?:prefs.getString("note_$date","")
                    val diaryText=diary?.replace("\u001e","\n")?.trimEnd().orEmpty()
                    if(diaryText.isNotBlank()&&contentBottom>contentTop+1f) {
                        val leftText=x+20f;val rightText=x+cw-2f;val maxW=(rightText-leftText).toInt().coerceAtLeast(4);val maxH=(contentBottom-contentTop).toInt().coerceAtLeast(2)
                        val paint=TextPaint(notePaint)
                        var size=3.8f
                        var layout:StaticLayout
                        do {
                            paint.textSize=size
                            layout=StaticLayout.Builder.obtain(diaryText,0,diaryText.length,paint,maxW).setAlignment(Layout.Alignment.ALIGN_NORMAL).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).setLineSpacing(size*.12f,1f).setIncludePad(false).build()
                            if(layout.height<=maxH||size<=1.6f)break
                            size-=.15f
                        }while(size>1.5f)
                        canvas.save();canvas.clipRect(leftText,contentTop,rightText,contentBottom);canvas.translate(leftText,contentTop);layout.draw(canvas);canvas.restore()
                    }
                }
                // Event tracks are rendered after cell contents and never include transient selections.
                for(day in 1..month.lengthOfMonth()) {
                    val date=month.atDay(day);val slot=offset+day-1;val x=left+(slot%7)*cw;val y=top+34f+(slot/7)*ch
                    val active=events.filter{date>=it.start&&date<=it.end}
                    val stroke=6f/24f.pow(.35f);val laneGap=max(stroke*1.55f,5f/24f.pow(.15f))
                    active.forEachIndexed{lane,event->
                        val yy=y+ch-3.2f-lane*laneGap
                        eventPaint.color=event.color;eventPaint.strokeWidth=stroke;canvas.drawLine(x,yy,x+cw,yy,eventPaint)
                    }
                }
                // Event labels are a final pass so line strokes cannot obscure them.
                for(day in 1..month.lengthOfMonth()) {
                    val date=month.atDay(day);val slot=offset+day-1;val x=left+(slot%7)*cw;val y=top+34f+(slot/7)*ch
                    val active=events.filter{date>=it.start&&date<=it.end}
                    val stroke=6f/24f.pow(.35f);val laneGap=max(stroke*1.55f,5f/24f.pow(.15f))
                    active.forEachIndexed{lane,event->
                        if(event.title.isNotBlank()&&date==maxOf(event.start,month.atDay(1))) {
                            val end=minOf(event.end,month.atEndOfMonth(),date.plusDays((6-slot%7).toLong()))
                            val days=(end.toEpochDay()-date.toEpochDay()+1).toInt().coerceAtLeast(1)
                            val width=(days*cw-4f).coerceAtLeast(5f)
                            eventTitlePaint.textSize=3.4f
                            while(eventTitlePaint.textSize>2.2f&&eventTitlePaint.measureText(event.title)>width-2f)eventTitlePaint.textSize-=.2f
                            val label=TextUtils.ellipsize(event.title,TextPaint(eventTitlePaint),(width-2f).coerceAtLeast(2f),TextUtils.TruncateAt.END).toString()
                            canvas.drawText(label,x+days*cw/2f,y+ch-3.2f-lane*laneGap+eventTitlePaint.textSize*.34f,eventTitlePaint)
                        }
                    }
                }
                onProgress((bandIndex * 90 / bandCount + (index + 1) * 90 / count / bandCount).coerceIn(1,90))
            }
                        canvas.restore()
                        png.writeStrip(bitmap)
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                    onProgress((94 + ((bandIndex + 1) * 5 / bandCount)).coerceAtMost(99))
                }
                png.finish()
                onProgress(100)
            } ?: error("The selected destination could not be opened.")
    }

    data class ExportTimeline(val id:String,val name:String,val first:String,val last:String,val columns:Int)
}
