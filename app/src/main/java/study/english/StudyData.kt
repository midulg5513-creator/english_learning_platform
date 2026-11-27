package study.english

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import java.io.File
import java.util.UUID

@Entity
data class Material(
    @PrimaryKey val id: String,
    val title: String,
    val format: String,
    val added: Long,
    val section: Int = 0
)

@Entity(indices = [Index("materialId")], foreignKeys = [ForeignKey(
    entity = Material::class, parentColumns = ["id"], childColumns = ["materialId"], onDelete = ForeignKey.CASCADE
)])
data class Annotation(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val materialId: String,
    val anchor: String,
    val kind: String,
    val body: String,
    val created: Long = System.currentTimeMillis()
)

@Dao
interface StudyDao {
    @Query("SELECT * FROM Material ORDER BY added DESC") fun materials(): Flow<List<Material>>
    @Query("SELECT * FROM Annotation WHERE materialId = :id ORDER BY created, id")
    suspend fun snapshot(id: String): List<Annotation>
    @Query("UPDATE Material SET section = :section WHERE id = :id")
    suspend fun position(id: String, section: Int)
    @Insert suspend fun add(material: Material)
    @Upsert suspend fun saveAll(notes: List<Annotation>)
    @Delete suspend fun deleteAll(notes: List<Annotation>)
}

@Database(entities = [Material::class, Annotation::class], version = 1, exportSchema = false)
abstract class StudyDatabase : RoomDatabase() {
    abstract fun study(): StudyDao
}

data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun encode() = JSONArray(listOf(left, top, right, bottom))
    companion object {
        fun decode(value: JSONArray) = Bounds(value.getDouble(0).toFloat(), value.getDouble(1).toFloat(),
            value.getDouble(2).toFloat(), value.getDouble(3).toFloat())
    }
}

data class Anchor(
    val section: Int, val start: Int = -1, val end: Int = -1,
    val quote: String = "", val rects: List<Bounds> = emptyList(), val resource: String = "",
    val locator: String = ""
) {
    fun encode() = JSONObject().put("section", section).put("start", start).put("end", end)
        .put("quote", quote).put("resource", resource)
        .put("rects", JSONArray(rects.map { it.encode() }))
        .put("locator", locator.takeIf(String::isNotEmpty)?.let(::JSONObject)).toString()

    companion object {
        fun decode(value: String): Anchor {
            val json = JSONObject(value)
            val boxes = json.optJSONArray("rects") ?: JSONArray()
            return Anchor(json.getInt("section"), json.optInt("start", -1), json.optInt("end", -1),
                json.optString("quote"), List(boxes.length()) { Bounds.decode(boxes.getJSONArray(it)) },
                json.optString("resource"), json.optJSONObject("locator")?.toString().orEmpty())
        }
    }
}

fun epubLocator(chapter: Section, start: Int, end: Int): String {
    val href = Url(chapter.resource) ?: return ""
    return Locator(href, MediaType.XHTML, chapter.title,
        Locator.Locations(progression = start.toDouble() / chapter.text.length.coerceAtLeast(1),
            otherLocations = mapOf("textStart" to start, "textEnd" to end)),
        Locator.Text(before = chapter.text.substring((start - 45).coerceAtLeast(0), start),
            highlight = chapter.text.substring(start, end),
            after = chapter.text.substring(end, (end + 45).coerceAtMost(chapter.text.length))))
        .toJSON().toString()
}

class StudyStore(val context: Context) {
    val database = Room.databaseBuilder(context, StudyDatabase::class.java, "study.db").build()
    val dao = database.study()
    private val library = File(context.filesDir, "library").apply { mkdirs() }

    fun file(material: Material) = File(library, "${material.id}.${material.format}")

    suspend fun import(uri: Uri): Material = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: error("无法读取文件名")
        val format = name.substringAfterLast('.', "").lowercase()
        require(format in setOf("pdf", "epub", "txt")) { "请选择 PDF、EPUB 或 UTF-8 TXT 文件" }
        val material = Material(UUID.randomUUID().toString(), name.substringBeforeLast('.'),
            format, System.currentTimeMillis())
        try {
            val input = resolver.openInputStream(uri) ?: error("无法打开文件")
            input.use { source -> file(material).outputStream().use { source.copyLimited(it, 150L * 1024 * 1024) } }
            validate(material)
            dao.add(material)
            material
        } catch (e: Exception) {
            file(material).delete()
            throw e
        }
    }

    fun validate(material: Material) {
        if (material.format == "pdf") PdfSession(file(material)).use { require(it.pageCount > 0) }
        else require(readSections(file(material), material.format).any { it.text.isNotBlank() }) { "文件没有可读取的文字" }
    }
}

internal fun java.io.InputStream.copyLimited(output: java.io.OutputStream, limit: Long): Long {
    var total = 0L
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return total
        total += count
        require(total <= limit) { "文件超过大小限制" }
        output.write(buffer, 0, count)
    }
}
