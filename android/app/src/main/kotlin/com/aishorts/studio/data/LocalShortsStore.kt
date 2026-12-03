package com.aishorts.studio.data

import android.content.Context
import com.aishorts.studio.network.VideoItem
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

class LocalShortsStore(context: Context) {

  private val gson = Gson()
  private val rootDir = File(context.filesDir, "shorts_studio").apply { mkdirs() }
  private val videosDir = File(rootDir, "videos").apply { mkdirs() }
  private val thumbsDir = File(rootDir, "thumbs").apply { mkdirs() }
  private val indexFile = File(rootDir, "library.json")
  private val lock = Any()

  fun videoFile(videoId: String): File = File(videosDir, "$videoId.mp4")

  fun thumbFile(videoId: String): File = File(thumbsDir, "$videoId.jpg")

  fun coverFile(videoId: String): File = File(thumbsDir, "${videoId}_cover.png")

  fun listVideos(): List<VideoItem> =
    synchronized(lock) {
      readAllUnlocked()
        .filter { File(it.file_path).exists() }
        .sortedByDescending { it.created_at }
    }

  fun upsertVideo(item: VideoItem): VideoItem =
    synchronized(lock) {
      val updated = readAllUnlocked().filterNot { it.id == item.id }.toMutableList()
      updated.add(0, item)
      writeAllUnlocked(updated)
      item
    }

  fun deleteVideo(videoId: String): Boolean =
    synchronized(lock) {
      val existing = readAllUnlocked()
      val remaining = existing.filterNot { it.id == videoId }
      writeAllUnlocked(remaining)
      videoFile(videoId).delete()
      thumbFile(videoId).delete()
      coverFile(videoId).delete()
      File(thumbsDir, "${videoId}_cover.jpg").delete()
      remaining.size != existing.size
    }

  private fun readAllUnlocked(): List<VideoItem> {
    if (!indexFile.exists()) return emptyList()
    return try {
      val json = indexFile.readText()
      val type = object : TypeToken<List<VideoItem>>() {}.type
      gson.fromJson<List<VideoItem>>(json, type) ?: emptyList()
    } catch (_: Exception) {
      emptyList()
    }
  }

  private fun writeAllUnlocked(items: List<VideoItem>) {
    indexFile.writeText(gson.toJson(items))
  }
}
