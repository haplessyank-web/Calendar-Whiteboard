package com.haplessyank.calendarwhiteboard

import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import androidx.compose.foundation.Image
import java.time.LocalDate

/**
 * Full-screen, date-scoped editor. The caller owns persistence so every change remains
 * attached to the selected timeline/date and never enters a timeline-wide photo gallery.
 */
@Composable
internal fun DayCellEditor(
    timelineId: String,
    date: LocalDate,
    holidayLabels: List<String>,
    eventTitles: List<Pair<String,Int>>,
    darkMode: Boolean,
    diaryText: String,
    photoUris: List<String>,
    onSaveDiary: (String) -> Unit,
    onSavePhotos: (List<String>) -> Unit,
    dateShape: String,
    dateShapeColor: Int,
    dateShapeFill: Boolean,
    dayBackgroundColor: Int,
    disabledHolidayLabels: List<String>,
    onSaveDisabledHolidays: (List<String>) -> Unit,
    onEditDateShape: () -> Unit,
    onClose: () -> Unit
) {
    var diary by rememberSaveable(timelineId, date.toString()) { mutableStateOf(diaryText) }
    var disabledHolidays by remember(timelineId, date.toString()) { mutableStateOf(disabledHolidayLabels.toSet()) }
    var diarySelection by remember(timelineId, date.toString()) { mutableStateOf(TextRange(diaryText.length)) }
    var photos by rememberSaveable(
        timelineId, date.toString(),
        stateSaver = listSaver<ArrayList<String>, String>(save = { it }, restore = { ArrayList(it) })
    ) { mutableStateOf(ArrayList(photoUris)) }
    var showGallery by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var showPhotoFullscreen by remember { mutableStateOf(false) }
    var showPhotoLimitNotice by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var photoImportError by remember { mutableStateOf(false) }
    var photoSaveError by remember { mutableStateOf<String?>(null) }
    var importingPhotos by remember { mutableStateOf(false) }
    var selectedPhoto by rememberSaveable(timelineId, date.toString()) { mutableIntStateOf(0) }
    var unlocked by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var deleteIndex by rememberSaveable(timelineId, date.toString()) { mutableIntStateOf(-1) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dropIndex by remember { mutableIntStateOf(-1) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var dirty by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var photoDirty by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var diaryEditing by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var showEditDiaryPrompt by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var showUnsavedPrompt by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var editorEntered by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    val editorScale by animateFloatAsState(if (editorEntered) 1f else 0.82f, animationSpec = tween(220), label = "day-cell-zoom")
    LaunchedEffect(Unit) { editorEntered = true }
    val context = LocalContext.current
    val importScope = rememberCoroutineScope()
    val diaryFocusRequester = remember { FocusRequester() }
    LaunchedEffect(diaryEditing) {
        if (diaryEditing) {
            androidx.compose.runtime.withFrameNanos { }
            diaryFocusRequester.requestFocus()
        }
    }

    // Keep the local editor copy synchronized with the timeline's persisted values.
    LaunchedEffect(timelineId, date, diaryText) { diary = diaryText; diarySelection = TextRange(diaryText.length) }
    LaunchedEffect(timelineId, date, photoUris) {
        val incoming = ArrayList(photoUris)
        if (incoming != photos) {
            photos = incoming
            selectedPhoto = selectedPhoto.coerceIn(0, (incoming.size - 1).coerceAtLeast(0))
        }
    }
    LaunchedEffect(showGallery) {
        if (!showGallery) showPhotoFullscreen = false
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { selected ->
        if (selected.isNotEmpty() && !importingPhotos) {
            val currentPhotos = photos.toList()
            val remaining = (10 - currentPhotos.size).coerceAtLeast(0)
            val unique = selected.map { it.toString() }.distinct().filterNot { it in currentPhotos }
            val additions = unique.take(remaining)
            if (unique.size > remaining) showPhotoLimitNotice = true
            if (additions.isNotEmpty()) {
                importingPhotos = true
                importScope.launch {
                    val copied = withContext(Dispatchers.IO) {
                        additions.mapIndexedNotNull { offset, sourceText ->
                            runCatching {
                                val sourceUri = Uri.parse(sourceText)
                                val directory = File(context.filesDir, "timeline_photos/$timelineId/$date")
                                if (!directory.exists() && !directory.mkdirs()) error("Unable to create private photo storage.")
                                val target = File(directory, "${UUID.randomUUID()}.img")
                                try {
                                    val source = context.contentResolver.openInputStream(sourceUri)
                                        ?: error("Unable to open selected photo.")
                                    source.use { input -> FileOutputStream(target).use { output -> input.copyTo(output); output.fd.sync() } }
                                    if (!target.isFile || target.length() == 0L) error("Selected photo could not be copied.")
                                    Uri.fromFile(target).toString()
                                } catch (error: Exception) {
                                    target.delete()
                                    throw error
                                }
                            }.getOrNull()
                        }
                    }
                    if (copied.isNotEmpty()) {
                        photos = ArrayList((currentPhotos + copied).take(10))
                        selectedPhoto = (photos.size - copied.size).coerceAtLeast(0)
                        dirty = true
                        photoDirty = true
                    }
                    if (copied.size != additions.size) photoImportError = true
                    importingPhotos = false
                }
            }
        }
    }

    fun saveAndClose() {
        try {
            // Save the ordered URI list before allowing cleanup of unreferenced files.
            onSavePhotos(photos)
            onSaveDiary(diary)
            onSaveDisabledHolidays(disabledHolidays.toList())
            dirty = false
            photoDirty = false
            photoSaveError = null
            onClose()
        } catch (error: Exception) {
            photoSaveError = error.message ?: "The photo list could not be saved. Copied photos were left in place."
        }
    }
    fun requestClose() {
        // Do not dismiss the editor while selected photos are being copied privately.
        if (importingPhotos) return
        // Keep the day-editor Save / Discard / Cancel prompt for unsaved edits.
        if (dirty || photoDirty) showUnsavedPrompt = true else onClose()
    }

    Dialog(
        onDismissRequest = { if (showGallery) showGallery = false else requestClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            Modifier.fillMaxSize().background(Color(0xE6000000)).padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().fillMaxHeight().graphicsLayer { scaleX = editorScale; scaleY = editorScale; alpha = editorScale },
                color = if (darkMode) Color(0xFF3D4147) else Color(0xFFF8F8F8),
                shape = RoundedCornerShape(18.dp),
                tonalElevation = 8.dp
            ) {
                Column(Modifier.fillMaxSize().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("DAY CELL", fontSize = 12.sp, color = if (darkMode) Color.LightGray else Color.Gray, letterSpacing = 2.sp)
                            Text(date.toString(), fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = if (darkMode) Color.White else Color(0xFF202020))
                        }
                        if (!showGallery) {
                            Button(onClick = { requestClose() }, enabled = !importingPhotos, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)) {
                                Text("Finish editing day", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (!showGallery) {
                        if (holidayLabels.isNotEmpty()) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                                Text("Disable holiday on this cell.", fontSize = 11.sp, color = if (darkMode) Color.LightGray else Color.DarkGray)
                                holidayLabels.forEach { holiday ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Checkbox(
                                            checked = holiday in disabledHolidays,
                                            onCheckedChange = { checked ->
                                                disabledHolidays = if (checked) disabledHolidays + holiday else disabledHolidays - holiday
                                                dirty = true
                                            },
                                            modifier = Modifier.size(30.dp)
                                        )
                                        Text(holiday, fontSize = 11.sp, color = if (darkMode) Color.White else Color.DarkGray, maxLines = 1)
                                    }
                                }
                            }
                        }
                        // The preview preserves the day-cell's zones: date/holiday at top,
                        // photo column beside the diary, and event lanes at the bottom.
                        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            val cellWidth = minOf(maxWidth, maxHeight * (44f / 38f))
                            val unit = cellWidth.value / 44f
                            Column(
                                Modifier.width(cellWidth).aspectRatio(44f / 38f)
                                    .border(1.dp, Color(0xFF9AA1A8), RoundedCornerShape(8.dp))
                                    .clip(RoundedCornerShape(8.dp)).background(if (dayBackgroundColor != 0) Color(dayBackgroundColor) else if (darkMode) Color(0xFF55585D) else Color.White).padding(start = (unit * 2f).dp, top = 0.dp, end = (unit * 2f).dp, bottom = (unit * 0.35f).dp)
                            ) {
                            val visibleHolidayLabels = holidayLabels.filterNot { it in disabledHolidays }
                            val holidayRowsNeeded = visibleHolidayLabels.fold(0) { total, label -> total + (if (label.contains(" · ")) 2 else 1) }
                            val holidayFit = if (holidayRowsNeeded > 2) (2f / holidayRowsNeeded).coerceAtLeast(0.2f) else 1f
                            Row(Modifier.fillMaxWidth().height((unit * 16f).dp).clipToBounds(), verticalAlignment = Alignment.CenterVertically) {
                                val shapeLuminance = 0.299 * android.graphics.Color.red(dateShapeColor) +
                                    0.587 * android.graphics.Color.green(dateShapeColor) +
                                    0.114 * android.graphics.Color.blue(dateShapeColor)
                                val numberColor = if (dateShape != "none" && dateShapeFill) {
                                    if (shapeLuminance < 145) Color.White else Color.Black
                                } else if (darkMode) Color.White else Color.Black
                                val numberPreviewWidth = if (dateShape == "none") 12f else 16f
                                Box(
                                    Modifier.width((unit * numberPreviewWidth).dp).height((unit * 16f).dp)
                                        .drawBehind {
                                            val cx = unit * 7f.dp.toPx()
                                            val cy = unit * 7f.dp.toPx()
                                            val radius = unit * (if (dateShape == "star") 11.2f else when (dateShape) {
                                                "square", "hexagon" -> 8.1f
                                                "circle" -> 8.8f
                                                "triangle" -> 8.8f
                                                else -> 0f
                                            }).dp.toPx()
                                            val style = if (dateShapeFill) Fill else Stroke(width = unit * 1.5f.dp.toPx())
                                            val shapeColor = Color(dateShapeColor)
                                            when (dateShape) {
                                                "circle" -> drawCircle(shapeColor, radius, Offset(cx, cy), style = style)
                                                "square" -> drawRect(shapeColor, Offset(cx-radius, cy-radius), Size(radius*2, radius*2), style = style)
                                                "triangle" -> {
                                                    val path = Path().apply {
                                                        moveTo(cx, cy-radius- unit*1.5f.dp.toPx())
                                                        lineTo(cx+radius, cy+radius- unit*1.5f.dp.toPx())
                                                        lineTo(cx-radius, cy+radius- unit*1.5f.dp.toPx())
                                                        close()
                                                    }
                                                    drawPath(path, shapeColor, style = style)
                                                }
                                                "hexagon", "star" -> {
                                                    val path = Path()
                                                    val points = if (dateShape == "star") 10 else 6
                                                    for (k in 0 until points) {
                                                        val angle = if (dateShape == "star") Math.PI/5*k-Math.PI/2 else Math.PI/3*k
                                                        val r = if (dateShape == "star" && k % 2 == 1) radius*.45f else radius
                                                        val px = cx + (r*cos(angle)).toFloat()
                                                        val py = cy + (r*sin(angle)).toFloat()
                                                        if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
                                                    }
                                                    path.close()
                                                    drawPath(path, shapeColor, style = style)
                                                }
                                            }
                                        }
                                        .pointerInput(date) { detectTapGestures(onLongPress = { onEditDateShape() }) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        date.dayOfMonth.toString().padStart(2, '0'),
                                        modifier = Modifier.offset(x = (if (dateShape == "none") unit else -unit).dp, y = (-unit).dp),
                                        fontSize = (unit * 8.6f).sp,
                                        color = numberColor,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Spacer(Modifier.width((unit * 0.5f).dp))
                                Column(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                    visibleHolidayLabels.forEach { label ->
                                        if (label.contains(" · ")) {
                                            val parts = label.split(" · ", limit = 2)
                                            val first = parts[0].trim()
                                            val emoji = first.substringBefore(" ")
                                            val words = first.substringAfter(" ", "")
                                            val fitted = (15f / (words.length.coerceAtLeast(1) * 0.58f * 3.5f)).coerceIn(0.18f, 1f)
                                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(emoji, fontSize = (unit * 4.7f * holidayFit).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1)
                                                    Text(words, fontSize = (unit * 3.5f * fitted * holidayFit).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1, softWrap = false)
                                                }
                                                val seasonText = parts.getOrElse(1) { "" }
                                                val seasonFit = (15f / (seasonText.length.coerceAtLeast(1) * 0.58f * 3.2f)).coerceIn(0.18f, 1f)
                                                Text(seasonText, fontSize = (unit * 3.2f * seasonFit * holidayFit).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1, softWrap = false)
                                            }
                                        } else {
                                            val emoji = label.substringBefore(" ")
                                            val words = label.substringAfter(" ", "")
                                            val fitted = (15f / (words.length.coerceAtLeast(1) * 0.58f * 3.7f)).coerceIn(0.25f, 1f)
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(emoji, fontSize = (unit * 4.7f * holidayFit).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1)
                                                Text(words, fontSize = (unit * 3.7f * fitted * holidayFit).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height((unit * 0.3f).dp))
                            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((unit * 2f).dp)) {
                                Column(
                                    Modifier.weight(0.42f).fillMaxHeight().padding(top = (unit * 3f).dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    if (photos.isNotEmpty()) {
                                        val previewRequest = remember(photos, selectedPhoto) { ImageRequest.Builder(context).data(photos[selectedPhoto.coerceIn(0, photos.lastIndex)]).size(768).build() }
                                        val photoPainter = rememberAsyncImagePainter(model = previewRequest)
                                        val imageSize = photoPainter.intrinsicSize
                                        val isLandscape = imageSize != androidx.compose.ui.geometry.Size.Unspecified && imageSize.width.isFinite() && imageSize.height.isFinite() && imageSize.width > 0f && imageSize.height > 0f && imageSize.width > imageSize.height
                                        Image(
                                            painter = photoPainter,
                                            contentDescription = "Photo for $date",
                                            modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(5.dp))
                                                .pointerInput(photos, selectedPhoto) { detectTapGestures(onTap = { if (photos.size > 1) selectedPhoto = (selectedPhoto + 1) % photos.size }) },
                                            contentScale = if (isLandscape) ContentScale.Crop else ContentScale.Fit
                                        )
                                    } else {
                                        Box(Modifier.fillMaxWidth().weight(1f).border(1.dp, Color.LightGray, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                                            Text("No photo", color = Color.Gray, fontSize = 12.sp)
                                        }
                                    }
                                }
                                BoxWithConstraints(Modifier.weight(0.58f).fillMaxHeight()) {
                                    val density = LocalDensity.current
                                    val maxTextWidth = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
                                    val maxTextHeight = with(density) { maxHeight.roundToPx().coerceAtLeast(1) }
                                    val textMeasurer = rememberTextMeasurer()
                                    val diarySize = remember(diary, maxTextWidth, maxTextHeight, unit) {
                                        var low = 1.6f
                                        var high = 3.5f
                                        repeat(5) {
                                            val candidateSize = (low + high) / 2f
                                            val candidateStyle = TextStyle(fontSize = (unit * candidateSize).sp, lineHeight = (unit * candidateSize * 1.18f).sp, letterSpacing = (unit * 0.025f).sp, textAlign = TextAlign.Start)
                                            val measured = textMeasurer.measure(AnnotatedString(diary), style = candidateStyle, constraints = Constraints(maxWidth = maxTextWidth, maxHeight = maxTextHeight), softWrap = true, maxLines = Int.MAX_VALUE)
                                            if (!measured.didOverflowHeight && !measured.didOverflowWidth) low = candidateSize else high = candidateSize
                                        }
                                        low
                                    }
                                    val diaryStyle = TextStyle(color = if (darkMode) Color.White else Color(0xFF28323C), fontSize = (unit * diarySize).sp, lineHeight = (unit * diarySize * 1.18f).sp, letterSpacing = (unit * 0.025f).sp, textAlign = TextAlign.Start)
                                    Column(Modifier.fillMaxSize()) {
                                        if (diaryEditing) {
                                            Text(
                                                "%03d/250".format(diary.length),
                                                modifier = Modifier.align(Alignment.End),
                                                fontSize = (unit * 2.4f).sp,
                                                color = if (darkMode) Color.LightGray else Color.Gray,
                                                textAlign = TextAlign.End
                                            )
                                        }
                                        Spacer(Modifier.height(if (diaryEditing) (unit * 0.5f).dp else 0.dp))
                                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopStart) {
                                            if (diaryEditing) {
                                                BasicTextField(
                                                    value = TextFieldValue(diary, selection = diarySelection),
                                                    onValueChange = { candidate ->
                                                        if (candidate.text.length <= 250) {
                                                            diary = candidate.text
                                                            diarySelection = candidate.selection
                                                            dirty = true
                                                        }
                                                    },
                                                    modifier = Modifier.fillMaxSize().focusRequester(diaryFocusRequester),
                                                    textStyle = diaryStyle,
                                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                                    decorationBox = { inner ->
                                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
                                                            if (diary.isEmpty()) Text("Write about this day…", color = if (darkMode) Color.LightGray else Color.Gray, fontSize = (unit * diarySize).sp)
                                                            inner()
                                                        }
                                                    }
                                                )
                                            } else {
                                                Text(
                                                    text = diary.ifEmpty { "Write about this day…" },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    style = diaryStyle,
                                                    color = if (diary.isEmpty()) (if (darkMode) Color.LightGray else Color.Gray) else diaryStyle.color
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height((unit * 1.2f).dp))
                            if (eventTitles.isNotEmpty()) {
                                eventTitles.asReversed().forEach { (title, color) ->
                                    Box(Modifier.fillMaxWidth().height((unit * 1.55f).dp), contentAlignment = Alignment.Center) {
                                        Box(Modifier.fillMaxWidth().height((unit * 1.5f).dp).background(Color(color), RoundedCornerShape(50)))
                                        Text(title, color = Color.White, fontSize = (unit * 1.15f).sp, letterSpacing = (unit * 0.025f).sp, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
                                    }
                                }
                            }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f), enabled = photos.size < 10 && !importingPhotos) {
                                Text(if (importingPhotos) "Copying…" else "＋ Add photo")
                            }
                            OutlinedButton(onClick = { showGallery = true }, modifier = Modifier.weight(1f), enabled = photos.isNotEmpty()) {
                                Text("Gallery · ${photos.size}")
                            }
                            Button(
                                onClick = {
                                    if (diaryEditing) {
                                        onSaveDiary(diary)
                                        diaryEditing = false
                                        dirty = photoDirty
                                    } else {
                                        showEditDiaryPrompt = true
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text(if (diaryEditing) "Save diary" else "Edit diary") }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("PHOTOS FOR ${date}", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (darkMode) Color.White else Color(0xFF202020))
                            Button(onClick = { showPhotoFullscreen = false; showGallery = false }, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)) { Text("Done", fontSize = 16.sp) }
                        }
                        if (photos.isNotEmpty()) {
                            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black), contentAlignment = Alignment.Center) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(photos[selectedPhoto.coerceIn(0, photos.lastIndex)]).size(2048).build(),
                                contentDescription = "Selected photo for $date",
                                modifier = Modifier.fillMaxSize().clickable { showPhotoFullscreen = true },
                                contentScale = ContentScale.Fit
                            )
                            }
                        } else {
                            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black), contentAlignment = Alignment.Center) { Text("No photos attached to this date.", color = Color.White) }
                        }
                        Row(Modifier.fillMaxWidth().height(44.dp).background(if (darkMode) Color(0xFF30343A) else Color(0xFFE6E8EA)), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { unlocked = !unlocked; dragIndex = -1; dropIndex = -1 }) {
                                Text(if (unlocked) "🔓" else "🔒", fontSize = 23.sp)
                            }
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth().height(112.dp)) {
                            val thumbWidth = 82.dp
                            val thumbGap = 7.dp
                            val contentWidth = thumbWidth * photos.size + thumbGap * (photos.size - 1).coerceAtLeast(0)
                            Row(
                                Modifier.width(maxOf(maxWidth, contentWidth)).horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(thumbGap, Alignment.CenterHorizontally)
                            ) {
                            photos.forEachIndexed { index, uri ->
                                Box(
                                    Modifier.width(82.dp).fillMaxHeight().padding(vertical = 8.dp)
                                        .pointerInput(index, unlocked, selectedPhoto, photos) {
                                            if (unlocked && selectedPhoto == index) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { dragIndex = index; dropIndex = index; dragDistance = 0f },
                                                    onDrag = { change, amount ->
                                                        change.consume()
                                                        dragDistance += amount.x
                                                        val step = (dragDistance / (size.width + 7.dp.toPx())).roundToInt()
                                                        dropIndex = (index + step).coerceIn(0, photos.lastIndex)
                                                    },
                                                    onDragEnd = {
                                                        if (dragIndex >= 0 && dropIndex >= 0 && dragIndex != dropIndex) {
                                                            val reordered = photos.toMutableList()
                                                            val moved = reordered.removeAt(dragIndex)
                                                            reordered.add(dropIndex.coerceIn(0, reordered.size), moved)
                                                            photos = ArrayList(reordered)
                                                            selectedPhoto = dropIndex
                                                            dirty = true
                                                            photoDirty = true
                                                        }
                                                        dragIndex = -1; dropIndex = -1; dragDistance = 0f
                                                    },
                                                    onDragCancel = { dragIndex = -1; dropIndex = -1; dragDistance = 0f }
                                                )
                                            } else {
                                                detectTapGestures(
                                                    onTap = { selectedPhoto = index },
                                                    onLongPress = {
                                                        if (!unlocked && selectedPhoto == index) deleteIndex = index
                                                    }
                                                )
                                            }
                                        }
                                        .graphicsLayer { translationX = if (dragIndex == index) dragDistance else 0f; alpha = if (dragIndex == index) 0.75f else 1f; scaleX = if (dragIndex == index) 1.04f else 1f; scaleY = if (dragIndex == index) 1.04f else 1f }
                                        .border(if (selectedPhoto == index) 3.dp else 1.dp, if (selectedPhoto == index) Color(0xFF1976D2) else Color.LightGray, RoundedCornerShape(6.dp))
                                        .clip(RoundedCornerShape(6.dp))
                                ) {
                                    AsyncImage(model = uri, contentDescription = "Photo ${index + 1}", modifier = Modifier.fillMaxSize())
                                    if (dropIndex == index && dragIndex >= 0 && dragIndex != index) {
                                        Box(Modifier.align(if (dragIndex < index) Alignment.CenterEnd else Alignment.CenterStart).width(3.dp).fillMaxHeight().background(Color(0xFF1976D2)))
                                    }
                                }
                            }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (unlocked) "Unlocked: long-press the selected thumbnail to reorder." else "Locked: long-press the selected thumbnail to delete.", Modifier.weight(1f), fontSize = 11.sp, color = if (darkMode) Color.LightGray else Color.Gray)
                        }
                    }
                }
            }
            if (showEditDiaryPrompt) {
                Box(
                    Modifier.fillMaxSize().background(Color(0x99000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(0.88f),
                        shape = RoundedCornerShape(18.dp),
                        color = if (darkMode) Color(0xFF42464D) else Color.White,
                        tonalElevation = 8.dp
                    ) {
                        Column(Modifier.padding(22.dp)) {
                            Text("Edit diary?", fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                                color = if (darkMode) Color.White else Color(0xFF202020))
                            Spacer(Modifier.height(10.dp))
                            Text("Would you like to edit this day’s diary entry?",
                                color = if (darkMode) Color(0xFFE0E0E0) else Color(0xFF333333))
                            Spacer(Modifier.height(18.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { showEditDiaryPrompt = false }) { Text("Cancel") }
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    showEditDiaryPrompt = false
                                    diarySelection = TextRange(diary.length)
                                    diaryEditing = true
                                }) { Text("Edit") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPhotoFullscreen && photos.isNotEmpty()) {
        Dialog(
            onDismissRequest = { showPhotoFullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(photos[selectedPhoto.coerceIn(0, photos.lastIndex)])
                        .size(2048)
                        .build(),
                    contentDescription = "Full-screen photo for $date",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
                Button(
                    onClick = { showPhotoFullscreen = false },
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                ) { Text("Back to gallery") }
            }
        }
    }

    if (showUnsavedPrompt) {
        AlertDialog(
            onDismissRequest = { showUnsavedPrompt = false },
            title = { Text("Save day-cell changes?") },
            text = { Text("Your diary, photo, or holiday changes have not been saved.") },
            confirmButton = { TextButton(onClick = { showUnsavedPrompt = false; saveAndClose() }) { Text("Save") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { showUnsavedPrompt = false; TimelineBackup.cleanupDatePhotos(context, timelineId, date.toString(), photoUris); onClose() }) { Text("Discard") }
                    TextButton(onClick = { showUnsavedPrompt = false }) { Text("Cancel") }
                }
            }
        )
    }

    if (photoSaveError != null) {
        AlertDialog(
            onDismissRequest = { photoSaveError = null },
            title = { Text("Photos were not saved") },
            text = { Text(photoSaveError ?: "The ordered photo list could not be saved. Copied photos were left in place.") },
            confirmButton = { TextButton(onClick = { photoSaveError = null }) { Text("OK") } }
        )
    }

    if (photoImportError) {
        AlertDialog(
            onDismissRequest = { photoImportError = false },
            title = { Text("Some photos could not be copied") },
            text = { Text("The photos that were copied successfully have been added. Try selecting the missing photos again.") },
            confirmButton = { TextButton(onClick = { photoImportError = false }) { Text("OK") } }
        )
    }

    if (showPhotoLimitNotice) {
        AlertDialog(
            onDismissRequest = { showPhotoLimitNotice = false },
            title = { Text("Photo limit reached") },
            text = { Text("Each day can have a maximum of 10 photos. Only the remaining available spaces were added.") },
            confirmButton = { TextButton(onClick = { showPhotoLimitNotice = false }) { Text("OK") } }
        )
    }

    if (deleteIndex >= 0) {
        AlertDialog(
            onDismissRequest = { deleteIndex = -1 },
            title = { Text("Delete this photo?") },
            text = { Text("This photo will be removed from $date.") },
            confirmButton = {
                TextButton(onClick = {
                    photos = ArrayList(photos.toMutableList().also { it.removeAt(deleteIndex) })
                    selectedPhoto = if (photos.isEmpty()) 0 else selectedPhoto.coerceIn(0, photos.lastIndex)
                    deleteIndex = -1
                    dirty = true
                    photoDirty = true
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteIndex = -1 }) { Text("Cancel") } }
        )
    }
}
