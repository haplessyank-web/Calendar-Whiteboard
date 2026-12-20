package com.haplessyank.calendarwhiteboard

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Versioned, self-contained backup format. Photos are embedded as bytes; no source
 * content URI is ever written into a backup.
 */
internal data class BackupTimelineInfo(
    val id: String,
    val name: String,
    val first: String,
    val last: String,
    val columns: Int,
    val color: Int,
    val lastEdited: Long,
    val createdAt: Long? = null
)

internal data class BackupPhotoRef(
    val date: String,
    val index: Int,
    val entry: String
)

internal data class ImportedTimelineBackup(
    val name: String,
    val first: String,
    val last: String,
    val columns: Int,
    val color: Int,
    val lastEdited: Long,
    val createdAt: Long?,
    val preferences: JSONObject,
    val photos: List<BackupPhotoRef>,
    internal val stagingRoot: File
)

internal data class BackupImportBundle(
    val isMaster: Boolean,
    val timelines: List<ImportedTimelineBackup>,
    internal val stagingRoot: File
) {
    fun cleanUp() {
        stagingRoot.deleteRecursively()
    }
}

internal object TimelineBackup {
    private const val FORMAT = "vcdbackup"
    private const val VERSION = 1
    private const val MANIFEST = "manifest.json"
    private const val MAX_ENTRIES = 100_000
    private const val MAX_TOTAL_BYTES = 2L * 1024L * 1024L * 1024L

    fun suggestedFileName(timelineTitle: String? = null): String {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))
        return if (timelineTitle == null) {
            "Master Backup_$stamp.vcdbackup"
        } else {
            "${safeName(timelineTitle)}_$stamp.vcdbackup"
        }
    }

    fun exportToUri(
        context: Context,
        timelines: List<BackupTimelineInfo>,
        destination: Uri,
        master: Boolean
    ) {
        val temporary = File(context.cacheDir, "vcd_export_${UUID.randomUUID()}.vcdbackup")
        try {
            FileOutputStream(temporary).use { export(context, timelines, it, master) }
            val output = context.contentResolver.openOutputStream(destination)
                ?: throw IllegalStateException("The destination file could not be opened.")
            output.use { target ->
                FileInputStream(temporary).use { source -> source.copyTo(target) }
            }
        } finally {
            temporary.delete()
        }
    }

    fun export(
        context: Context,
        timelines: List<BackupTimelineInfo>,
        output: OutputStream,
        master: Boolean
    ) {
        require(timelines.isNotEmpty()) { "There are no timelines to export." }
        val manifestTimelines = JSONArray()
        ZipOutputStream(output.buffered()).use { zip ->
            timelines.forEachIndexed { timelineIndex, timeline ->
                val prefs = context.getSharedPreferences("timeline_data_${timeline.id}", Context.MODE_PRIVATE)
                val preferenceObject = JSONObject()
                val photoRefs = JSONArray()
                prefs.all.toSortedMap().forEach { (key, value) ->
                    if (key.startsWith("photos_")) {
                        val date = key.removePrefix("photos_")
                        val uris = runCatching { JSONArray(value as? String ?: "[]") }
                            .getOrElse { throw IllegalStateException("The photo list for $date is damaged.") }
                        val archivedUris = JSONArray()
                        for (photoIndex in 0 until uris.length()) {
                            val uriText = uris.optString(photoIndex)
                            if (uriText.isBlank()) continue
                            val entryName = "photos/$timelineIndex/$date/$photoIndex.bin"
                            val uri = Uri.parse(uriText)
                            val photoId = if (uri.scheme == "file") {
                                File(uri.path ?: "").nameWithoutExtension
                            } else {
                                "photo-${photoIndex + 1}"
                            }
                            val photoStream = try {
                                context.contentResolver.openInputStream(uri)
                                    ?: throw IllegalStateException("The photo stream could not be opened.")
                            } catch (error: Exception) {
                                throw IllegalStateException(
                                    "Backup stopped: timeline \"${timeline.name}\", date $date, photo ${photoIndex + 1} (ID $photoId) could not be read. No backup was created and the original timeline was not changed. ${error.message ?: "The photo file may be missing."}",
                                    error
                                )
                            }
                            zip.putNextEntry(ZipEntry(entryName))
                            photoStream.use { it.copyTo(zip) }
                            zip.closeEntry()
                            photoRefs.put(
                                JSONObject()
                                    .put("date", date)
                                    .put("index", photoIndex)
                                    .put("entry", entryName)
                            )
                            archivedUris.put("__VCD_PHOTO__")
                        }
                        preferenceObject.put(key, typed("string", archivedUris.toString()))
                    } else {
                        preferenceObject.put(key, encodePreference(value))
                    }
                }
                manifestTimelines.put(
                    JSONObject()
                        .put("name", timeline.name)
                        .put("first", timeline.first)
                        .put("last", timeline.last)
                        .put("columns", timeline.columns)
                        .put("color", timeline.color)
                        .put("lastEdited", timeline.lastEdited)
                        .put("createdAt", timeline.createdAt ?: JSONObject.NULL)
                        .put("preferences", preferenceObject)
                        .put("photos", photoRefs)
                )
            }
            val manifest = JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("type", if (master) "master" else "timeline")
                .put("createdAt", System.currentTimeMillis())
                .put("timelineCount", timelines.size)
                .put("timelines", manifestTimelines)
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.finish()
        }
    }

    fun read(context: Context, input: InputStream): BackupImportBundle {
        val stagingRoot = File(context.cacheDir, "vcd_import_${UUID.randomUUID()}")
        if (!stagingRoot.mkdirs()) throw IllegalStateException("Unable to prepare a temporary import folder.")
        try {
            var totalBytes = 0L
            var entryCount = 0
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ENTRIES) throw IllegalArgumentException("The backup contains too many files.")
                    val name = entry.name
                    if (name.isBlank() || name.startsWith("/") || name.contains("\\") ||
                        name.split('/').any { it == ".." || it.isBlank() }) {
                        throw IllegalArgumentException("The backup contains an unsafe file path.")
                    }
                    val target = File(stagingRoot, name).canonicalFile
                    val rootPath = stagingRoot.canonicalPath + File.separator
                    if (!target.canonicalPath.startsWith(rootPath)) {
                        throw IllegalArgumentException("The backup contains an unsafe file path.")
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                totalBytes += count
                                if (totalBytes > MAX_TOTAL_BYTES) {
                                    throw IllegalArgumentException("The backup is too large to import.")
                                }
                                out.write(buffer, 0, count)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val manifestFile = File(stagingRoot, MANIFEST)
            if (!manifestFile.isFile) throw IllegalArgumentException("This file is not a Virtual Calendar Diary backup.")
            val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
            if (manifest.optString("format") != FORMAT) {
                throw IllegalArgumentException("This file is not a Virtual Calendar Diary backup.")
            }
            val version = manifest.optInt("version", -1)
            if (version != VERSION) {
                throw IllegalArgumentException("This backup uses an unsupported format version ($version).")
            }
            val timelineArray = manifest.optJSONArray("timelines")
                ?: throw IllegalArgumentException("The backup does not contain timeline data.")
            if (timelineArray.length() !in 1..200) {
                throw IllegalArgumentException("The backup contains an invalid number of timelines.")
            }
            val imported = ArrayList<ImportedTimelineBackup>(timelineArray.length())
            for (i in 0 until timelineArray.length()) {
                val item = timelineArray.getJSONObject(i)
                val name = item.optString("name", "").trim()
                val reportName = name.ifBlank { "Timeline #${i + 1}" }
                val first = item.optString("first", "")
                val last = item.optString("last", "")
                val columns = item.optInt("columns", 3).coerceIn(1, 6)
                require(name.isNotBlank()) { "$reportName has no title." }
                require(runCatching { java.time.YearMonth.parse(first) }.isSuccess &&
                    runCatching { java.time.YearMonth.parse(last) }.isSuccess) {
                    "Timeline \"$reportName\" has an invalid date range."
                }
                require(!java.time.YearMonth.parse(last).isBefore(java.time.YearMonth.parse(first))) {
                    "Timeline \"$reportName\" has an invalid date range."
                }
                val monthCount = (java.time.YearMonth.parse(last).year - java.time.YearMonth.parse(first).year) * 12 +
                    java.time.YearMonth.parse(last).monthValue - java.time.YearMonth.parse(first).monthValue + 1
                require(monthCount in 1..240) { "Timeline \"$reportName\" exceeds the 240-month limit." }
                val preferences = item.optJSONObject("preferences")
                    ?: throw IllegalArgumentException("Timeline \"$reportName\" is missing its saved data.")
                val photoArray = item.optJSONArray("photos") ?: JSONArray()
                val photos = ArrayList<BackupPhotoRef>(photoArray.length())
                val photoSlots = mutableSetOf<Pair<String, Int>>()
                for (p in 0 until photoArray.length()) {
                    val photo = photoArray.getJSONObject(p)
                    val date = photo.getString("date")
                    java.time.LocalDate.parse(date)
                    val index = photo.getInt("index")
                    require(index in 0..9) { "Timeline \"$reportName\" has a photo entry with an invalid gallery position." }
                    require(photoSlots.add(date to index)) { "Timeline \"$reportName\" has a duplicate photo position." }
                    require(photoSlots.count { it.first == date } <= 10) { "Timeline \"$reportName\" has more than 10 photos on $date." }
                    val entry = photo.getString("entry")
                    require(entry.startsWith("photos/") && !entry.contains("..") && !entry.startsWith("/")) {
                        "Timeline \"$reportName\" contains an unsafe photo reference."
                    }
                    val stagedPhoto = File(stagingRoot, entry).canonicalFile
                    require(stagedPhoto.isFile && stagedPhoto.length() > 0L) {
                        "Timeline \"$reportName\" has a photo missing or incomplete in this backup."
                    }
                    photos.add(BackupPhotoRef(date, index, entry))
                }
                imported.add(
                    ImportedTimelineBackup(
                        name, first, last, columns,
                        item.optInt("color", 0xFF7350B4.toInt()),
                        item.optLong("lastEdited", System.currentTimeMillis()),
                        if (item.has("createdAt") && !item.isNull("createdAt")) item.optLong("createdAt") else null,
                        preferences, photos, stagingRoot
                    )
                )
            }
            val type = manifest.optString("type")
            require(type == "timeline" || type == "master") { "The backup type is not recognized." }
            if (type == "timeline" && imported.size != 1) {
                throw IllegalArgumentException("An individual timeline backup must contain exactly one timeline.")
            }
            return BackupImportBundle(type == "master", imported, stagingRoot)
        } catch (error: Exception) {
            stagingRoot.deleteRecursively()
            throw error
        }
    }

    /**
     * Installs one already-validated timeline under a fresh internal ID. The caller
     * updates calendar_home only after this returns successfully.
     */
    fun install(
        context: Context,
        imported: ImportedTimelineBackup,
        newId: String,
        displayedName: String
    ): BackupTimelineInfo {
        val photoRoot = File(context.filesDir, "timeline_photos/$newId")
        if (photoRoot.exists()) photoRoot.deleteRecursively()
        if (!photoRoot.mkdirs()) throw IllegalStateException("Unable to create private photo storage.")
        val prefs = context.getSharedPreferences("timeline_data_$newId", Context.MODE_PRIVATE)
        try {
            val photoUrisByDate = linkedMapOf<String, MutableList<Pair<Int, String>>>()
            imported.photos.forEach { photo ->
                val dateDir = File(photoRoot, photo.date)
                if (!dateDir.exists() && !dateDir.mkdirs()) {
                    throw IllegalStateException("Unable to prepare photo storage for ${photo.date}.")
                }
                val target = File(dateDir, "${UUID.randomUUID()}.img")
                FileInputStream(File(imported.stagingRoot, photo.entry)).use { source ->
                    FileOutputStream(target).use { destination -> source.copyTo(destination) }
                }
                if (!target.isFile || target.length() == 0L) {
                    throw IllegalStateException("A photo could not be restored.")
                }
                photoUrisByDate.getOrPut(photo.date) { mutableListOf() }
                    .add(photo.index to Uri.fromFile(target).toString())
            }

            val editor = prefs.edit().clear()
            val keys = imported.preferences.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.startsWith("photos_")) continue
                val encoded = imported.preferences.getJSONObject(key)
                putPreference(editor, key, encoded)
            }
            photoUrisByDate.forEach { (date, entries) ->
                val ordered = entries.sortedBy { it.first }.map { it.second }
                editor.putString("photos_$date", JSONArray(ordered).toString())
            }
            // Preserve explicitly empty photo lists too.
            val photoKeys = imported.preferences.keys()
            while (photoKeys.hasNext()) {
                val key = photoKeys.next()
                if (key.startsWith("photos_") && !photoUrisByDate.containsKey(key.removePrefix("photos_"))) {
                    editor.putString(key, "[]")
                }
            }
            editor.putString("first_month", imported.first)
                .putString("last_month", imported.last)
                .putInt("months_per_row", imported.columns)
            if (!editor.commit()) throw IllegalStateException("Timeline data could not be saved.")
            return BackupTimelineInfo(
                newId, displayedName, imported.first, imported.last,
                imported.columns, imported.color, imported.lastEdited, imported.createdAt
            )
        } catch (error: Exception) {
            prefs.edit().clear().commit()
            photoRoot.deleteRecursively()
            throw error
        }
    }

    fun deleteTimelineStorage(context: Context, timelineId: String) {
        context.getSharedPreferences("timeline_data_$timelineId", Context.MODE_PRIVATE)
            .edit().clear().commit()
        File(context.filesDir, "timeline_photos/$timelineId").deleteRecursively()
    }

    fun deleteRemovedPrivatePhotos(
        context: Context,
        timelineId: String,
        previousUris: List<String>,
        retainedUris: List<String>
    ) {
        val root = File(context.filesDir, "timeline_photos/$timelineId").canonicalFile
        val retained = retainedUris.toSet()
        previousUris.filterNot { it in retained }.forEach { value ->
            runCatching {
                val uri = Uri.parse(value)
                if (uri.scheme == "file") {
                    val file = File(uri.path ?: return@runCatching).canonicalFile
                    if (file.path.startsWith(root.path + File.separator)) file.delete()
                }
            }
        }
    }

    fun cleanupDatePhotos(context: Context, timelineId: String, date: String, retainedUris: List<String>) {
        val timelineRoot = File(context.filesDir, "timeline_photos/$timelineId").canonicalFile
        val directory = File(timelineRoot, date).canonicalFile
        // Refuse malformed paths or links that would escape this timeline's private folder.
        if (!directory.path.startsWith(timelineRoot.path + File.separator) || !directory.isDirectory) return
        val retained = retainedUris.toSet()
        directory.listFiles()?.forEach { file ->
            val uri = Uri.fromFile(file).toString()
            if (uri !in retained) runCatching { file.delete() }
        }
        directory.listFiles()?.takeIf { it.isEmpty() }?.let { runCatching { directory.delete() } }
    }

    private fun encodePreference(value: Any?): JSONObject = when (value) {
        is String -> typed("string", value)
        is Int -> typed("int", value)
        is Long -> typed("long", value)
        is Float -> typed("float", value)
        is Boolean -> typed("boolean", value)
        is Set<*> -> typed("string_set", JSONArray(value.map { it.toString() }))
        else -> throw IllegalArgumentException("A timeline contains an unsupported saved setting.")
    }

    private fun typed(type: String, value: Any): JSONObject =
        JSONObject().put("type", type).put("value", value)

    private fun putPreference(editor: SharedPreferences.Editor, key: String, encoded: JSONObject) {
        when (encoded.getString("type")) {
            "string" -> editor.putString(key, encoded.getString("value"))
            "int" -> editor.putInt(key, encoded.getInt("value"))
            "long" -> editor.putLong(key, encoded.getLong("value"))
            "float" -> editor.putFloat(key, encoded.getDouble("value").toFloat())
            "boolean" -> editor.putBoolean(key, encoded.getBoolean("value"))
            "string_set" -> {
                val array = encoded.getJSONArray("value")
                editor.putStringSet(key, (0 until array.length()).map { array.getString(it) }.toSet())
            }
            else -> throw IllegalArgumentException("The backup contains an unsupported setting type.")
        }
    }

    private fun safeName(value: String): String {
        val cleaned = value.replace(Regex("[^A-Za-z0-9._ ()-]"), "_")
            .trim().trim('_', '.')
        return cleaned.take(80).ifBlank { "Timeline" }
    }
}
