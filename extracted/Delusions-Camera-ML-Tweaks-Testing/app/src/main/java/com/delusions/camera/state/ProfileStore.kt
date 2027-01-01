package com.delusions.camera.state

import android.content.Context
import android.net.Uri
import com.delusions.camera.look.ImageAdjustments
import com.delusions.camera.look.Look
import com.delusions.camera.look.UserProfile
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Local profile storage with portable JSON backup and restore. */
class ProfileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("delusions_profiles", Context.MODE_PRIVATE)
    private val resolver = context.applicationContext.contentResolver

    fun load(): List<UserProfile> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(parseProfile(obj))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(profiles: List<UserProfile>) {
        val array = JSONArray()
        profiles.forEach { array.put(profileJson(it)) }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    fun exportTo(uri: Uri, profiles: List<UserProfile>) {
        val backup = JSONObject().apply {
            put("format", FORMAT)
            put("version", 1)
            put("profiles", JSONArray().also { array -> profiles.forEach { array.put(profileJson(it)) } })
        }
        resolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use {
            it.write(backup.toString(2))
        } ?: error("Cannot write backup file")
    }

    fun importFrom(uri: Uri, current: List<UserProfile>): List<UserProfile> {
        val raw = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Cannot read selected file")
        val root = JSONObject(raw)
        if (root.optString("format") != FORMAT) error("Not a DELUSIONS profile backup")
        val array = root.optJSONArray("profiles") ?: error("Backup contains no profiles")
        val merged = LinkedHashMap<String, UserProfile>()
        current.forEach { merged[it.id] = it }
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val profile = parseProfile(obj)
            merged[profile.id] = profile
        }
        return merged.values.toList()
    }

    private fun profileJson(p: UserProfile) = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        put("look", p.look.name)
        put("adjustments", p.adjustments.toJson())
        put("favorite", p.favorite)
    }

    private fun parseProfile(o: JSONObject): UserProfile {
        val look = runCatching {
            Look.valueOf(o.optString("look", Look.NONE.name))
        }.getOrDefault(Look.NONE)
        return UserProfile(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = o.optString("name", "PROFILE"),
            look = look,
            adjustments = ImageAdjustments.fromJson(o.optJSONObject("adjustments") ?: JSONObject()),
            favorite = o.optBoolean("favorite", false)
        )
    }

    companion object {
        private const val KEY = "user_profiles_v1"
        private const val FORMAT = "DELUSIONS_PROFILES"
    }
}
