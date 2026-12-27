package com.fosskit.documents.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

private val SUPPORTED_EXTENSIONS = setOf(
    "pdf", "docx", "odt", "xlsx", "csv", "pptx", "md", "markdown", "txt"
)

private val SUPPORTED_MIMES = setOf(
    "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.oasis.opendocument.text",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "text/csv",
    "text/comma-separated-values",
    "application/csv",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "text/plain",
    "text/markdown",
    "text/x-markdown"
)

fun isSupportedDocument(context: Context, uri: Uri): Boolean {
    var displayName = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && !cursor.isNull(idx)) {
                    displayName = cursor.getString(idx)
                }
            }
        }
    }

    val ext = displayName.substringAfterLast('.', "").lowercase()
    if (ext.isNotEmpty()) {
        return ext in SUPPORTED_EXTENSIONS
    }

    val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
    return mime in SUPPORTED_MIMES
}

fun shareDocument(context: Context, uri: Uri, mimeType: String? = null) {
    val resolvedMime = mimeType ?: context.contentResolver.getType(uri) ?: "*/*"
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = resolvedMime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share document"))
}

@Composable
fun UnsavedChangesDialog(
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unsaved changes") },
        text = { Text("You have unsaved edits. Save before leaving?") },
        confirmButton = {
            TextButton(onClick = onSave) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard) {
                Text("Discard")
            }
        }
    )
}