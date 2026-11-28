package study.english

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.*
import androidx.room.migration.Migration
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

@Entity(
    indices = [Index("folderId")],
    foreignKeys = [ForeignKey(
        entity = StudyFolder::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.SET_NULL
    )]
)
data class Material(
    @PrimaryKey val id: String,
    val title: String,
    val format: String,
    val added: Long,
    val section: Int = 0,
    val folderId: String? = null
)

@Entity(
    indices = [Index("parentId")],
    foreignKeys = [ForeignKey(
        entity = StudyFolder::class, parentColumns = ["id"], childColumns = ["parentId"], onDelete = ForeignKey.SET_NULL
    )]
)
data class StudyFolder(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String? = null,
    val created: Long = System.currentTimeMillis()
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
    @Query("SELECT * FROM StudyFolder ORDER BY created, name") fun folders(): Flow<List<StudyFolder>>
    @Query("UPDATE Material SET folderId = :folderId WHERE id = :id")
    suspend fun moveMaterial(id: String, folderId: String?)
    @Query("UPDATE Material SET title = :title WHERE id = :id")
    suspend fun renameMaterial(id: String, title: String)
    @Query("DELETE FROM Material WHERE id = :id")
    suspend fun deleteMaterial(id: String)
    @Insert suspend fun addFolder(folder: StudyFolder)
    @Query("UPDATE StudyFolder SET name = :name WHERE id = :id")
    suspend fun renameFolder(id: String, name: String)
    @Query("UPDATE StudyFolder SET parentId = :parentId WHERE id = :id")
    suspend fun moveFolder(id: String, parentId: String?)
    @Query("UPDATE Material SET folderId = :parentId WHERE folderId = :folderId")
    suspend fun moveFolderMaterials(folderId: String, parentId: String?)
    @Query("UPDATE StudyFolder SET parentId = :parentId WHERE parentId = :folderId")
    suspend fun moveChildFolders(folderId: String, parentId: String?)
    @Query("DELETE FROM StudyFolder WHERE id = :id")
    suspend fun deleteFolder(id: String)
    @Query("SELECT * FROM Annotation WHERE materialId = :id ORDER BY created, id")
    suspend fun snapshot(id: String): List<Annotation>
    @Query("UPDATE Material SET section = :section WHERE id = :id")
    suspend fun position(id: String, section: Int)
    @Insert suspend fun add(material: Material)
    @Upsert suspend fun saveAll(notes: List<Annotation>)
    @Delete suspend fun deleteAll(notes: List<Annotation>)
}

@Database(entities = [Material::class, Annotation::class, StudyFolder::class], version = 2, exportSchema = false)
abstract class StudyDatabase : RoomDatabase() {
    abstract fun study(): StudyDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS StudyFolder (id TEXT NOT NULL, name TEXT NOT NULL, " +
                        "parentId TEXT, created INTEGER NOT NULL, PRIMARY KEY(id), " +
                        "FOREIGN KEY(parentId) REFERENCES StudyFolder(id) ON UPDATE NO ACTION ON DELETE SET NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_StudyFolder_parentId ON StudyFolder(parentId)")
                db.execSQL(
                    "ALTER TABLE Material ADD COLUMN folderId TEXT REFERENCES StudyFolder(id) " +
                        "ON UPDATE NO ACTION ON DELETE SET NULL"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_Material_folderId ON Material(folderId)")
            }
        }
    }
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
    val database = Room.databaseBuilder(context, StudyDatabase::class.java, "study.db")
        .addMigrations(StudyDatabase.MIGRATION_1_2)
        .build()
    val dao = database.study()
    private val library = File(context.filesDir, "library").apply { mkdirs() }

    fun file(material: Material) = File(library, "${material.id}.${material.format}")

    suspend fun import(uri: Uri, folderId: String? = null): Material = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: error("无法读取文件名")
        val format = name.substringAfterLast('.', "").lowercase()
        require(format in setOf("pdf", "epub", "txt")) { "请选择 PDF、EPUB 或 UTF-8 TXT 文件" }
        val material = Material(UUID.randomUUID().toString(), name.substringBeforeLast('.'),
            format, System.currentTimeMillis(), folderId = folderId)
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

    suspend fun delete(material: Material) {
        dao.deleteMaterial(material.id)
        withContext(Dispatchers.IO) { file(material).delete() }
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
