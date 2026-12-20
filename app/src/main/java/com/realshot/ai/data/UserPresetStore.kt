package com.realshot.ai.data

import android.content.Context
import com.realshot.ai.engine.EditParams
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Preset pengguna: menyimpan PARAMETER edit (bukan gambar hasil render). */
class UserPreset(val id: String, val name: String, val createdAt: Long, val params: EditParams, val source: String)

class UserPresetStore(ctx: Context) {
    private val file = File(ctx.filesDir, "user_presets.json")

    fun list(): List<UserPreset> = try {
        if (!file.exists()) emptyList() else {
            val a = JSONArray(file.readText())
            (0 until a.length()).mapNotNull { i -> parse(a.optJSONObject(i)) }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun parse(o: JSONObject?): UserPreset? {
        o ?: return null
        val id = o.optString("id").ifEmpty { return null }
        return UserPreset(id, o.optString("name", "Preset"), o.optLong("createdAt"), EditParams.fromJson(o.optJSONObject("params")), o.optString("source", ""))
    }

    private fun write(l: List<UserPreset>) {
        val a = JSONArray()
        for (p in l) a.put(JSONObject().put("id", p.id).put("name", p.name).put("createdAt", p.createdAt).put("source", p.source).put("params", p.params.toJson()))
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(file)) { file.writeText(a.toString()); tmp.delete() }
    }

    fun add(name: String, params: EditParams, source: String): UserPreset {
        val p = UserPreset(UUID.randomUUID().toString().take(10), name.trim().ifBlank { "Preset saya" }, System.currentTimeMillis(), params, source)
        write(list() + p)
        return p
    }

    fun rename(id: String, name: String) {
        write(list().map { if (it.id == id) UserPreset(it.id, name.trim().ifBlank { it.name }, it.createdAt, it.params, it.source) else it })
    }

    fun delete(id: String) = write(list().filter { it.id != id })

    companion object {
        private const val MAGIC = "realshot_preset"

        fun toShareText(p: UserPreset): String =
            JSONObject().put(MAGIC, 1).put("name", p.name).put("params", p.params.toJson()).toString()

        /** Mengembalikan (nama, parameter) atau null bila teks bukan preset RealShot yang valid. */
        fun parseShareText(text: String): Pair<String, EditParams>? = try {
            val o = JSONObject(text.trim())
            if (o.optInt(MAGIC, 0) != 1) null else {
                val p = o.optJSONObject("params") ?: return null
                o.optString("name", "Preset impor") to EditParams.fromJson(p)
            }
        } catch (_: Exception) {
            null
        }
    }
}
