package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.data.model.TopicLeaf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

private const val TAG = "TopicTreeLoader"
private const val TOPIC_TREE_ASSET_PATH = "topic_tree.json"

object TopicTreeLoader {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cachedLeaves: List<TopicLeaf>? = null

    fun loadOnce(context: Context): List<TopicLeaf> {
        cachedLeaves?.let { return it }
        return synchronized(this) {
            cachedLeaves ?: parseFromAssets(context.applicationContext).also { loaded ->
                cachedLeaves = loaded
            }
        }
    }

    fun parseJson(rawJson: String): List<TopicLeaf> {
        val array: JsonArray = json.parseToJsonElement(rawJson).jsonArray
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val leafId = obj["leaf_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val specialtyTrack = obj["specialty_track"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val target = obj["new_items_target"]?.jsonPrimitive?.intOrNull ?: 0
            val families = (obj["exam_families"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                ?: emptyList()
            if (leafId.isEmpty() || name.isEmpty() || specialtyTrack.isEmpty()) {
                null
            } else {
                TopicLeaf(
                    leafId = leafId,
                    name = name,
                    specialtyTrack = specialtyTrack,
                    examFamilies = families,
                    newItemsTarget = target
                )
            }
        }
    }

    private fun parseFromAssets(context: Context): List<TopicLeaf> {
        return try {
            val raw = context.assets.open(TOPIC_TREE_ASSET_PATH).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            parseJson(raw)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load $TOPIC_TREE_ASSET_PATH", e)
            emptyList()
        }
    }
}
