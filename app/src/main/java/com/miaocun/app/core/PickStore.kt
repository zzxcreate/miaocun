package com.miaocun.app.core

import android.content.Context
import com.miaocun.app.douyin.MediaItem
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * 图文作品的待选列表：解析完成后先存到文件，等用户在「选择页」里挑。
 *
 * 之所以落盘而不是只放内存：后台解析完成后如果 App 进程被系统杀掉，
 * 用户点通知仍能把列表读回来。
 */
object PickStore {

    private const val FILE_NAME = "pending_pick.json"

    fun save(context: Context, items: List<MediaItem>, title: String) {
        runCatching {
            val array = JSONArray()
            items.forEach { item ->
                array.put(
                    JSONObject()
                        .put("url", item.url)
                        .put("kind", item.kind.name)
                        .put("title", item.title)
                )
            }
            val root = JSONObject()
                .put("title", title)
                .put("items", array)
            file(context).writeText(root.toString(), Charsets.UTF_8)
        }
    }

    fun load(context: Context): List<MediaItem> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val array = root.optJSONArray("items") ?: return emptyList()
            val out = ArrayList<MediaItem>()
            for (i in 0 until array.length()) {
                val node = array.optJSONObject(i) ?: continue
                val url = node.optString("url")
                if (!url.startsWith("http")) continue
                val kind = if (node.optString("kind") == "VIDEO") {
                    MediaItem.Kind.VIDEO
                } else {
                    MediaItem.Kind.IMAGE
                }
                out.add(MediaItem(url, kind, node.optString("title")))
            }
            out
        }.getOrDefault(emptyList())
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    private fun file(context: Context): File = File(context.filesDir, FILE_NAME)
}
