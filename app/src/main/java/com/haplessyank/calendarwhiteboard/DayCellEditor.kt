package com.haplessyank.calendarwhiteboard

import kotlin.math.roundToInt
import android.content.Intent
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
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
internal fun DiaryTextEditorDialog(
    date: LocalDate,
    initialText: String,
    zoneWidthUnits: Float,
    zoneHeightUnits: Float,
    darkMode: Boolean,
    onTextChange: (String) -> Unit,
    onSave: (String) -> Unit,
    onCancel: () -> Unit
) {
    var text by remember(date) { mutableStateOf(initialText) }
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xE6000000)).padding(14.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.fillMaxWidth().fillMaxHeight(), color = if (darkMode) Color(0xFF3D4147) else Color(0xFFF8F8F8), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxSize().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Diary — " + date.toString(), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = if (darkMode) Color.White else Color(0xFF202020))
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        val aspect = zoneWidthUnits / zoneHeightUnits.coerceAtLeast(1f)
                        val zoneWidth = minOf(maxWidth, maxHeight * aspect)
                        val unit = zoneWidth.value / zoneWidthUnits
                        val density = LocalDensity.current
                        val maxTextWidth = with(density) { zoneWidth.roundToPx().coerceAtLeast(1) }
                        val maxTextHeight = with(density) { (zoneWidth.value / aspect).dp.roundToPx().coerceAtLeast(1) }
                        val measurer = rememberTextMeasurer()
                        val fittedSize = remember(text, maxTextWidth, maxTextHeight, unit) {
                            var candidateSize = 3.5f
                            while (candidateSize > 1.6f) {
                                val testStyle = TextStyle(fontSize = (unit * candidateSize).sp, lineHeight = (unit * candidateSize * 1.18f).sp, letterSpacing = (unit * 0.025f).sp, textAlign = TextAlign.Start)
                                val measured = measurer.measure(AnnotatedString(text), style = testStyle, constraints = Constraints(maxWidth = maxTextWidth, maxHeight = maxTextHeight), softWrap = true, maxLines = Int.MAX_VALUE)
                                if (!measured.didOverflowHeight && !measured.didOverflowWidth) break
                                candidateSize -= 0.15f
                            }
                            candidateSize.coerceAtLeast(1.6f)
                        }
                        val style = TextStyle(color = if (darkMode) Color.White else Color(0xFF28323C), fontSize = (unit * fittedSize).sp, lineHeight = (unit * fittedSize * 1.18f).sp, letterSpacing = (unit * 0.025f).sp, textAlign = TextAlign.Start)
                        Box(Modifier.width(zoneWidth).aspectRatio(aspect).background(if (darkMode) Color(0xFF55585D) else Color.White)) {
                            BasicTextField(
                                value = text,
                                onValueChange = { candidate ->
                                    if (candidate.length <= 120) {
                                        text = candidate
                                        onTextChange(candidate)
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                                textStyle = style,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { onSave(text) }) { Text("Save diary") }
                    }
                }
            }
        }
    }
}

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
    onEditDateShape: () -> Unit,
    onClose: () -> Unit
) {
    var diary by rememberSaveable(timelineId, date.toString()) { mutableStateOf(diaryText) }
    var photos by rememberSaveable(
        timelineId, date.toString(),
        stateSaver = listSaver<ArrayList<String>, String>(save = { it }, restore = { ArrayList(it) })
    ) { mutableStateOf(ArrayList(photoUris)) }
    var showGallery by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var showPhotoFullscreen by remember { mutableStateOf(false) }
    var showPhotoLimitNotice by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var selectedPhoto by rememberSaveable(timelineId, date.toString()) { mutableIntStateOf(0) }
    var unlocked by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var deleteIndex by rememberSaveable(timelineId, date.toString()) { mutableIntStateOf(-1) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dropIndex by remember { mutableIntStateOf(-1) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var dirty by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var showUnsavedPrompt by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    var editorEntered by rememberSaveable(timelineId, date.toString()) { mutableStateOf(false) }
    val editorScale by animateFloatAsState(if (editorEntered) 1f else 0.82f, animationSpec = tween(220), label = "day-cell-zoom")
    LaunchedEffect(Unit) { editorEntered = true }
    val context = LocalContext.current

    // Keep the local editor copy synchronized with the timeline's persisted values.
    LaunchedEffect(timelineId, date, diaryText) { diary = diaryText }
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
        if (selected.isNotEmpty()) {
            val remaining = (10 - photos.size).coerceAtLeast(0)
            val unique = selected.map { it.toString() }.distinct().filterNot { it in photos }
            val additions = unique.take(remaining)
            additions.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            photos = ArrayList((photos + additions).take(10))
            if (unique.size > remaining) showPhotoLimitNotice = true
            if (photos.isNotEmpty()) selectedPhoto = selectedPhoto.coerceIn(0, photos.lastIndex)
            dirty = dirty || additions.isNotEmpty()
        }
    }

    fun saveAndClose() {
        onSaveDiary(diary)
        onSavePhotos(photos)
        dirty = false
        onClose()
    }
    fun requestClose() {
        if (dirty) showUnsavedPrompt = true else onClose()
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
                            Button(onClick = { requestClose() }, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)) {
                                Text("Done", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (!showGallery) {
                        // The preview preserves the day-cell's zones: date/holiday at top,
                        // photo column beside the diary, and event lanes at the bottom.
                        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            val cellWidth = minOf(maxWidth, maxHeight * (44f / 38f))
                            val unit = cellWidth.value / 44f
                            Column(
                                Modifier.width(cellWidth).aspectRatio(44f / 38f)
                                    .border(1.dp, Color(0xFF9AA1A8), RoundedCornerShape(8.dp))
                                    .clip(RoundedCornerShape(8.dp)).background(if (darkMode) Color(0xFF55585D) else Color.White).padding(start = (unit * 1.2f).dp, top = (unit * 1.2f).dp, end = (unit * 1.2f).dp, bottom = (unit * 3.2f).dp)
                            ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width((unit * 12f).dp).pointerInput(date) { detectTapGestures(onLongPress = { onEditDateShape() }) }, contentAlignment = Alignment.Center) {
                                    Text(date.dayOfMonth.toString().padStart(2, '0'), fontSize = (unit * 8.6f).sp, color = if (darkMode) Color.White else Color.Black, fontWeight = FontWeight.Medium)
                                }
                                Spacer(Modifier.width((unit * 0.5f).dp))
                                Column(Modifier.weight(1f)) {
                                    holidayLabels.forEach { label ->
                                        if (label.contains(" · ")) {
                                            val parts = label.split(" · ", limit = 2)
                                            val first = parts[0].trim()
                                            val emoji = first.substringBefore(" ")
                                            val words = first.substringAfter(" ", "")
                                            val fitted = (15f / (words.length.coerceAtLeast(1) * 0.58f * 3.5f)).coerceIn(0.18f, 1f)
                                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(emoji, fontSize = (unit * 4.7f).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1)
                                                    Text(words, fontSize = (unit * 3.5f * fitted).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1, softWrap = false)
                                                }
                                                val seasonText = parts.getOrElse(1) { "" }
                                                val seasonFit = (15f / (seasonText.length.coerceAtLeast(1) * 0.58f * 3.2f)).coerceIn(0.18f, 1f)
                                                Text(seasonText, fontSize = (unit * 3.2f * seasonFit).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1, softWrap = false)
                                            }
                                        } else {
                                            val emoji = label.substringBefore(" ")
                                            val words = label.substringAfter(" ", "")
                                            val fitted = (15f / (words.length.coerceAtLeast(1) * 0.58f * 3.7f)).coerceIn(0.25f, 1f)
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(emoji, fontSize = (unit * 4.7f).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1)
                                                Text(words, fontSize = (unit * 3.7f * fitted).sp, color = if (darkMode) Color.White else Color.Black, maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height((unit * 2.5f).dp))
                            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((unit * 1.5f).dp)) {
                                Column(
                                    Modifier.weight(0.40f).fillMaxHeight(),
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
                                            contentScale = if (isLandscape && eventTitles.isEmpty()) ContentScale.Crop else ContentScale.Fit
                                        )
                                    } else {
                                        Box(Modifier.fillMaxWidth().weight(1f).border(1.dp, Color.LightGray, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                                            Text("No photo", color = Color.Gray, fontSize = 12.sp)
                                        }
                                    }
                                }
                                BoxWithConstraints(Modifier.weight(0.60f).fillMaxHeight()) {
                                    val density = LocalDensity.current
                                    val maxTextWidth = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
                                    val maxTextHeight = with(density) { maxHeight.roundToPx().coerceAtLeast(1) }
                                    val textMeasurer = rememberTextMeasurer()
                                    val diarySize = remember(diary, maxTextWidth, maxTextHeight, unit) {
                                        var candidateSize = 3.5f
                                        while (candidateSize > 1.6f) {
                                            val candidateStyle = TextStyle(fontSize = (unit * candidateSize).sp, lineHeight = (unit * candidateSize * 1.18f).sp, letterSpacing = (unit * 0.025f).sp, textAlign = TextAlign.Start)
                                            val measured = textMeasurer.measure(AnnotatedString(diary), style = candidateStyle, constraints = Constraints(maxWidth = maxTextWidth, maxHeight = maxTextHeight), softWrap = true, maxLines = Int.MAX_VALUE)
                                            if (!measured.didOverflowHeight && !measured.didOverflowWidth) break
                                            candidateSize -= 0.15f
                                        }
                                        candidateSize.coerceAtLeast(1.6f)
                                    }
                                    val diaryStyle = TextStyle(color = if (darkMode) Color.White else Color(0xFF28323C), fontSize = (unit * diarySize).sp, lineHeight = (unit * diarySize * 1.18f).sp, letterSpacing = (unit * 0.025f).sp, textAlign = TextAlign.Start)
                                    BasicTextField(
                                        value = diary,
                                        onValueChange = { candidate ->
                                            if (candidate.length <= 120) { diary = candidate; dirty = true }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                        textStyle = diaryStyle,
                                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                        decorationBox = { inner ->
                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
                                                if (diary.isEmpty()) Text("Write about this day…", color = if (darkMode) Color.LightGray else Color.Gray, fontSize = (unit * diarySize).sp)
                                                inner()
                                            }
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height((unit * 1.2f).dp))
                            if (eventTitles.isNotEmpty()) {
                                eventTitles.asReversed().forEach { (title, color) ->
                                    Box(Modifier.fillMaxWidth().height((unit * 5f).dp), contentAlignment = Alignment.BottomCenter) {
                                        Box(Modifier.fillMaxWidth().height((unit * 0.6f).dp).background(Color(color)))
                                        Text(title, Modifier.align(Alignment.BottomCenter).offset(y = -(unit * 0.6f).dp) .background(if (darkMode) Color(0xFF55585D) else Color.White).padding(horizontal = 5.dp), color = if (darkMode) Color.White else Color(0xFF28323C), fontSize = (unit * 2.8f).sp, letterSpacing = (unit * 0.025f).sp, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f), enabled = photos.size < 10) {
                                Text("＋ Add photo")
                            }
                            OutlinedButton(onClick = { showGallery = true }, modifier = Modifier.weight(1f), enabled = photos.isNotEmpty()) {
                                Text("Gallery · ${photos.size}")
                            }
                            Button(onClick = { saveAndClose() }, modifier = Modifier.weight(1f)) { Text("Save day") }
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
            text = { Text("Your diary or photo changes have not been saved.") },
            confirmButton = { TextButton(onClick = { showUnsavedPrompt = false; saveAndClose() }) { Text("Save") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { showUnsavedPrompt = false; onClose() }) { Text("Discard") }
                    TextButton(onClick = { showUnsavedPrompt = false }) { Text("Cancel") }
                }
            }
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
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteIndex = -1 }) { Text("Cancel") } }
        )
    }
}
