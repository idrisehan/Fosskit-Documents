package com.fosskit.documents.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class DocumentRepository(
    private val context: Context,
    private val preferencesManager: PreferencesManager
) {

    val documentsFlow: Flow<List<DocumentItem>> = combine(
        preferencesManager.recentFilesJson,
        preferencesManager.favoriteUrisJson
    ) { recentsJson, favsJson ->
        val pinnedSet = parseStringSet(favsJson)
        parseRecentItems(recentsJson).map { item ->
            item.copy(isPinned = pinnedSet.contains(item.uriString))
        }.sortedByDescending { it.lastOpenedMillis }
    }

    suspend fun recordOpenedDocument(uri: Uri, explicitMimeType: String? = null): DocumentItem {
        takePersistablePermission(uri)

        val meta = queryUriMetadata(uri, explicitMimeType)
        val current = parseRecentItems(preferencesManager.recentFilesJson.first()).toMutableList()
        current.removeAll { it.uriString == meta.uriString }
        current.add(0, meta)

        // Keep up to 50 recent documents
        val trimmed = current.take(50)
        preferencesManager.saveRecentFilesJson(serializeRecentItems(trimmed))
        return meta
    }

    suspend fun togglePin(uriString: String) {
        val pinned = parseStringSet(preferencesManager.favoriteUrisJson.first()).toMutableSet()
        if (pinned.contains(uriString)) {
            pinned.remove(uriString)
        } else {
            pinned.add(uriString)
        }
        preferencesManager.saveFavoriteUrisJson(serializeStringSet(pinned))
    }

    suspend fun removeFromRecents(uriString: String) {
        val current = parseRecentItems(preferencesManager.recentFilesJson.first()).toMutableList()
        current.removeAll { it.uriString == uriString }
        preferencesManager.saveRecentFilesJson(serializeRecentItems(current))

        val pinned = parseStringSet(preferencesManager.favoriteUrisJson.first()).toMutableSet()
        if (pinned.remove(uriString)) {
            preferencesManager.saveFavoriteUrisJson(serializeStringSet(pinned))
        }
    }

    suspend fun clearRecents() {
        preferencesManager.saveRecentFilesJson("[]")
        preferencesManager.saveFavoriteUrisJson("[]")
    }

    suspend fun initializeNewFile(uri: Uri, template: NewFileTemplate) = withContext(Dispatchers.IO) {
        takePersistablePermission(uri)
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                when (template) {
                    NewFileTemplate.MARKDOWN -> out.write("# Untitled\n\n".toByteArray(Charsets.UTF_8))
                    NewFileTemplate.TEXT -> out.write("".toByteArray(Charsets.UTF_8))
                    NewFileTemplate.CSV -> out.write("Column 1,Column 2,Column 3\n,,\n".toByteArray(Charsets.UTF_8))
                    NewFileTemplate.DOCX -> com.fosskit.documents.engine.DocumentTextEngine.writeDocxToStream(out, "")
                    NewFileTemplate.XLSX -> com.fosskit.documents.engine.SpreadsheetEngine.writeXlsxToStream(
                        out,
                        listOf(listOf("Column 1", "Column 2", "Column 3"))
                    )
                }
            }
        }
    }

    private fun takePersistablePermission(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }.onFailure {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }

    private fun queryUriMetadata(uri: Uri, explicitMimeType: String?): DocumentItem {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
        var sizeBytes = 0L

        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        val resolvedMime = explicitMimeType
            ?: context.contentResolver.getType(uri)
            ?: "application/octet-stream"

        return DocumentItem(
            uriString = uri.toString(),
            name = displayName,
            mimeType = resolvedMime,
            type = DocType.fromNameAndMime(displayName, resolvedMime),
            sizeBytes = sizeBytes,
            lastOpenedMillis = System.currentTimeMillis()
        )
    }

    private fun parseRecentItems(json: String): List<DocumentItem> {
        val list = mutableListOf<DocumentItem>()
        runCatching {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val uri = obj.optString("uri", "")
                if (uri.isBlank()) continue
                val name = obj.optString("name", "Document")
                val mime = obj.optString("mime", "application/octet-stream")
                val typeName = obj.optString("type", "")
                val docType = runCatching { DocType.valueOf(typeName) }
                    .getOrElse { DocType.fromNameAndMime(name, mime) }

                list.add(
                    DocumentItem(
                        uriString = uri,
                        name = name,
                        mimeType = mime,
                        type = docType,
                        sizeBytes = obj.optLong("size", 0L),
                        lastOpenedMillis = obj.optLong("lastOpened", 0L)
                    )
                )
            }
        }
        return list
    }

    private fun serializeRecentItems(items: List<DocumentItem>): String {
        val array = JSONArray()
        items.forEach { item ->
            val obj = JSONObject().apply {
                put("uri", item.uriString)
                put("name", item.name)
                put("mime", item.mimeType)
                put("type", item.type.name)
                put("size", item.sizeBytes)
                put("lastOpened", item.lastOpenedMillis)
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun parseStringSet(json: String): Set<String> {
        val set = mutableSetOf<String>()
        runCatching {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val value = array.optString(i, "")
                if (value.isNotBlank()) set.add(value)
            }
        }
        return set
    }

    private fun serializeStringSet(set: Set<String>): String {
        val array = JSONArray()
        set.forEach { array.put(it) }
        return array.toString()
    }
}