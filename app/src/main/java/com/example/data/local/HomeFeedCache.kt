package com.example.data.local

import android.content.Context
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseItemType
import com.example.data.model.HomeShelf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Last good Home feed on disk, so the next app start shows real content instantly and refreshes behind it
 * (stale-while-revalidate) instead of starting from an empty skeleton every time.
 */
object HomeFeedCache {
    private const val FILE_NAME = "home_feed_v1.json"
    private const val MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000

    fun save(context: Context, shelves: List<HomeShelf>) {
        if (shelves.isEmpty()) return
        runCatching {
            val root = JSONObject()
            root.put("savedAt", System.currentTimeMillis())
            val arr = JSONArray()
            shelves.forEach { shelf ->
                val items = JSONArray()
                shelf.items.forEach { c ->
                    items.put(
                        JSONObject()
                            .put("id", c.id)
                            .put("title", c.title)
                            .put("subtitle", c.subtitle)
                            .put("thumb", c.thumbnailUrl)
                            .put("type", c.type.name)
                            .put("dur", c.durationSeconds)
                            .put("params", c.params ?: JSONObject.NULL)
                            .put("explicit", c.isExplicit)
                    )
                }
                arr.put(JSONObject().put("title", shelf.title).put("subtitle", shelf.subtitle).put("items", items))
            }
            root.put("shelves", arr)
            val target = File(context.cacheDir, FILE_NAME)
            val tmp = File(context.cacheDir, "$FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        }
    }

    data class CachedHomeFeed(val shelves: List<HomeShelf>, val savedAtMs: Long)

    fun load(context: Context): List<HomeShelf>? = loadWithTimestamp(context)?.shelves

    fun loadWithTimestamp(context: Context): CachedHomeFeed? = runCatching {
        val file = File(context.cacheDir, FILE_NAME)
        if (!file.exists()) return@runCatching null
        val root = JSONObject(file.readText())
        val savedAt = root.optLong("savedAt", 0L)
        if (System.currentTimeMillis() - savedAt > MAX_AGE_MS) return@runCatching null
        val arr = root.getJSONArray("shelves")
        val shelves = (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val itemsJson = o.getJSONArray("items")
            val items = (0 until itemsJson.length()).mapNotNull { j ->
                val c = itemsJson.getJSONObject(j)
                val type = runCatching { BrowseItemType.valueOf(c.getString("type")) }.getOrNull()
                    ?: return@mapNotNull null
                BrowseCard(
                    id = c.getString("id"),
                    title = c.getString("title"),
                    subtitle = c.optString("subtitle", ""),
                    thumbnailUrl = c.optString("thumb", ""),
                    type = type,
                    durationSeconds = c.optInt("dur", 0),
                    params = if (c.isNull("params")) null else c.optString("params"),
                    isExplicit = c.optBoolean("explicit", false)
                )
            }
            if (items.isEmpty()) null else HomeShelf(o.getString("title"), o.optString("subtitle", ""), items)
        }
        shelves.takeIf { it.isNotEmpty() }?.let { CachedHomeFeed(it, savedAt) }
    }.getOrNull()
}
