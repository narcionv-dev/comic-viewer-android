package com.kkabi.comicviewer.localapi

import android.content.Context
import com.kkabi.comicviewer.core.parser.ConfiguredSiteSource
import com.kkabi.comicviewer.core.parser.ConfiguredSiteSourceProvider
import org.json.JSONArray
import org.json.JSONObject

/** 동일한 데이터 구조를 쓰는 주소 목록. 사용자 입력 외 서비스 이름·주소는 보관하지 않는다. */
object ConfiguredSiteSourceSettings : ConfiguredSiteSourceProvider {
    private const val PREFS = "configured_site_sources_v1"
    private const val KEY_SOURCES = "sources_json"
    const val MAX_SOURCES = 10

    private val lock = Any()
    @Volatile private var initialized = false
    @Volatile private var current: List<ConfiguredSiteSource> = emptyList()

    @JvmStatic
    fun initialize(context: Context) {
        synchronized(lock) {
            current = decode(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SOURCES, null))
            initialized = true
        }
    }

    @JvmStatic
    fun load(context: Context): List<ConfiguredSiteSource> {
        initialize(context)
        return sources()
    }

    override fun sources(): List<ConfiguredSiteSource> {
        if (!initialized) return emptyList()
        return synchronized(lock) { current.sortedBy { it.priority }.toList() }
    }

    @JvmStatic
    fun save(context: Context, values: List<ConfiguredSiteSource>): Boolean {
        if (values.size > MAX_SOURCES) return false
        val normalized = try {
            values.map { source ->
                val name = source.name.trim()
                require(name.isNotEmpty() && name.length <= 80)
                require(source.priority in 1..999)
                val baseUrl = ApiSettings.normalizeConfiguredSourceBaseUrl(source.baseUrl)
                ConfiguredSiteSource(name, baseUrl, source.enabled, source.priority)
            }.sortedBy { it.priority }
        } catch (_: RuntimeException) {
            return false
        }
        if (normalized.map { it.baseUrl.lowercase() }.distinct().size != normalized.size) return false
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val encoded = encode(normalized)
            val before = prefs.getString(KEY_SOURCES, null)
            if (before == encoded) {
                current = normalized
                initialized = true
                return true
            }
            if (!prefs.edit().putString(KEY_SOURCES, encoded).commit()) return false
            current = normalized
            initialized = true
            ApiSettings.configuredSourcesChanged()
            return true
        }
    }

    private fun encode(values: List<ConfiguredSiteSource>): String {
        val array = JSONArray()
        for (source in values) {
            array.put(
                JSONObject()
                    .put("name", source.name)
                    .put("baseUrl", source.baseUrl)
                    .put("enabled", source.enabled)
                    .put("priority", source.priority)
            )
        }
        return array.toString()
    }

    private fun decode(raw: String?): List<ConfiguredSiteSource> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until minOf(array.length(), MAX_SOURCES)) {
                    val item = array.optJSONObject(index) ?: continue
                    val name = item.optString("name").trim()
                    val base = ApiSettings.normalizeConfiguredSourceBaseUrl(item.optString("baseUrl"))
                    val priority = item.optInt("priority", index + 1).coerceIn(1, 999)
                    if (name.isNotEmpty() && name.length <= 80) {
                        add(ConfiguredSiteSource(name, base, item.optBoolean("enabled", true), priority))
                    }
                }
            }.distinctBy { it.baseUrl.lowercase() }.sortedBy { it.priority }
        }.getOrDefault(emptyList())
    }
}
