package com.fosskit.documents.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Share
import com.fosskit.documents.ui.components.UnsavedChangesDialog
import com.fosskit.documents.ui.components.shareDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SaveAs
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fosskit.documents.data.DocType
import com.fosskit.documents.data.PreferencesManager
import com.fosskit.documents.engine.DocumentTextEngine
import com.fosskit.documents.engine.PdfExporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentEditorScreen(
    uriString: String,
    preferencesManager: PreferencesManager,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val autoSave by preferencesManager.autoSave.collectAsState(initial = true)
    val editorFontSize by preferencesManager.editorFontSize.collectAsState(initial = 15)

    var activeUri by remember(uriString) { mutableStateOf(Uri.parse(uriString)) }
    var fileName by remember(activeUri) { mutableStateOf(queryDisplayName(context, activeUri)) }
    val docType = remember(fileName, activeUri) {
        DocType.fromNameAndMime(fileName, context.contentResolver.getType(activeUri))
    }
    val isReadOnly = docType == DocType.ODT

    var isLoading by remember { mutableStateOf(true) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var hasUnsavedChanges by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var isPreviewMode by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    BackHandler(enabled = hasUnsavedChanges && !isReadOnly) {
        showUnsavedDialog = true
    }

    // Undo / Redo stacks
    val undoStack = remember { mutableStateListOf<String>() }
    val redoStack = remember { mutableStateListOf<String>() }

    // Find-in-document state
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var currentMatchIndex by remember { mutableIntStateOf(0) }

    val matchPositions = remember(textValue.text, findQuery) {
        if (findQuery.isBlank()) emptyList()
        else {
            val positions = mutableListOf<Int>()
            var idx = textValue.text.indexOf(findQuery, ignoreCase = true)
            while (idx >= 0) {
                positions.add(idx)
                idx = textValue.text.indexOf(findQuery, startIndex = idx + 1, ignoreCase = true)
            }
            positions
        }
    }

    LaunchedEffect(activeUri) {
        isLoading = true
        val result = DocumentTextEngine.readDocument(context, activeUri, docType)
        result.onSuccess { loaded ->
            textValue = TextFieldValue(loaded)
            undoStack.clear()
            redoStack.clear()
            hasUnsavedChanges = false
        }.onFailure { err ->
            snackbarHostState.showSnackbar(err.localizedMessage ?: "Failed to read document")
        }
        isLoading = false
    }

    // Debounced auto-save
    LaunchedEffect(textValue.text, autoSave, hasUnsavedChanges) {
        if (autoSave && hasUnsavedChanges && !isReadOnly && !isLoading) {
            delay(1500)
            DocumentTextEngine.writeDocument(context, activeUri, docType, textValue.text)
                .onSuccess { hasUnsavedChanges = false }
        }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val destUri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && destUri != null) {
            scope.launch {
                val destName = queryDisplayName(context, destUri)
                val destType = DocType.fromNameAndMime(destName, context.contentResolver.getType(destUri))
                DocumentTextEngine.writeDocument(context, destUri, destType, textValue.text)
                    .onSuccess {
                        activeUri = destUri
                        fileName = destName
                        hasUnsavedChanges = false
                        snackbarHostState.showSnackbar("Saved as $destName")
                    }
                    .onFailure {
                        snackbarHostState.showSnackbar("Save As failed")
                    }
            }
        }
    }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val destUri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && destUri != null) {
            scope.launch {
                val baseTitle = fileName.substringBeforeLast('.')
                PdfExporter.exportTextToPdf(context, destUri, baseTitle, textValue.text)
                    .onSuccess { snackbarHostState.showSnackbar("Exported to PDF") }
                    .onFailure { snackbarHostState.showSnackbar("PDF export failed") }
            }
        }
    }

    val wordCount = remember(textValue.text) {
        val trimmed = textValue.text.trim()
        if (trimmed.isEmpty()) 0 else trimmed.split(Regex("\\s+")).size
    }
    val charCount = textValue.text.length

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = fileName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = when {
                                isReadOnly -> "${docType.badge} • Read-only"
                                hasUnsavedChanges -> "${docType.badge} • Unsaved"
                                else -> "${docType.badge} • Saved"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (hasUnsavedChanges && !isReadOnly) {
                            showUnsavedDialog = true
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!isReadOnly && !isPreviewMode) {
                        IconButton(
                            enabled = undoStack.isNotEmpty(),
                            onClick = {
                                if (undoStack.isNotEmpty()) {
                                    redoStack.add(textValue.text)
                                    val previous = undoStack.removeAt(undoStack.lastIndex)
                                    textValue = TextFieldValue(previous, TextRange(previous.length))
                                    hasUnsavedChanges = true
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo")
                        }
                        IconButton(
                            enabled = redoStack.isNotEmpty(),
                            onClick = {
                                if (redoStack.isNotEmpty()) {
                                    undoStack.add(textValue.text)
                                    val next = redoStack.removeAt(redoStack.lastIndex)
                                    textValue = TextFieldValue(next, TextRange(next.length))
                                    hasUnsavedChanges = true
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo")
                        }
                    }

                    if (docType == DocType.MARKDOWN || docType == DocType.TEXT) {
                        IconButton(onClick = { isPreviewMode = !isPreviewMode }) {
                            Icon(
                                imageVector = if (isPreviewMode) Icons.Outlined.Edit else Icons.Outlined.Visibility,
                                contentDescription = if (isPreviewMode) "Edit mode" else "Preview Markdown"
                            )
                        }
                    }

                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Find in document") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    showFindBar = !showFindBar
                                }
                            )
                            if (!isReadOnly) {
                                DropdownMenuItem(
                                    text = { Text("Save") },
                                    leadingIcon = { Icon(Icons.Outlined.Save, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        scope.launch {
                                            DocumentTextEngine.writeDocument(context, activeUri, docType, textValue.text)
                                                .onSuccess {
                                                    hasUnsavedChanges = false
                                                    snackbarHostState.showSnackbar("Saved")
                                                }
                                                .onFailure {
                                                    snackbarHostState.showSnackbar("Unable to save directly — try Save As")
                                                }
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Save As...") },
                                leadingIcon = { Icon(Icons.Outlined.SaveAs, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    val saveMime = when (docType) {
                                        DocType.DOCX -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                        DocType.MARKDOWN -> "text/markdown"
                                        else -> "text/plain"
                                    }
                                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                        addCategory(Intent.CATEGORY_OPENABLE)
                                        type = saveMime
                                        putExtra(Intent.EXTRA_TITLE, fileName)
                                    }
                                    saveAsLauncher.launch(intent)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export to PDF") },
                                leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    val pdfName = "${fileName.substringBeforeLast('.')}.pdf"
                                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                        addCategory(Intent.CATEGORY_OPENABLE)
                                        type = "application/pdf"
                                        putExtra(Intent.EXTRA_TITLE, pdfName)
                                    }
                                    exportPdfLauncher.launch(intent)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share") },
                                leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    shareDocument(context, activeUri)
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            if (showFindBar) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = findQuery,
                            onValueChange = {
                                findQuery = it
                                currentMatchIndex = 0
                            },
                            placeholder = { Text("Find...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (matchPositions.isEmpty()) "0/0" else "${currentMatchIndex + 1}/${matchPositions.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(
                            enabled = matchPositions.isNotEmpty(),
                            onClick = {
                                val next = (currentMatchIndex - 1 + matchPositions.size) % matchPositions.size
                                currentMatchIndex = next
                                val pos = matchPositions[next]
                                textValue = textValue.copy(selection = TextRange(pos, pos + findQuery.length))
                            }
                        ) {
                            Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Previous match")
                        }
                        IconButton(
                            enabled = matchPositions.isNotEmpty(),
                            onClick = {
                                val next = (currentMatchIndex + 1) % matchPositions.size
                                currentMatchIndex = next
                                val pos = matchPositions[next]
                                textValue = textValue.copy(selection = TextRange(pos, pos + findQuery.length))
                            }
                        ) {
                            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Next match")
                        }
                        IconButton(onClick = {
                            showFindBar = false
                            findQuery = ""
                        }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close find")
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    isLoading -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }

                    isPreviewMode -> {
                        MarkdownPreviewPane(
                            markdown = textValue.text,
                            fontSizeSp = editorFontSize
                        )
                    }

                    else -> {
                        val scrollState = rememberScrollState()
                        BasicTextField(
                            value = textValue,
                            onValueChange = { updated ->
                                if (!isReadOnly) {
                                    if (updated.text != textValue.text) {
                                        undoStack.add(textValue.text)
                                        if (undoStack.size > 40) undoStack.removeAt(0)
                                        redoStack.clear()
                                        hasUnsavedChanges = true
                                    }
                                    textValue = updated
                                }
                            },
                            readOnly = isReadOnly,
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = editorFontSize.sp,
                                lineHeight = (editorFontSize * 1.5f).sp,
                                fontFamily = if (docType == DocType.MARKDOWN) FontFamily.Monospace else FontFamily.Default
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                                .padding(horizontal = 18.dp, vertical = 14.dp)
                        )
                    }
                }
            }

            // Bottom Word & Character Count Status Bar
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$wordCount words • $charCount chars",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (isPreviewMode) "Preview" else "Editor",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    if (showUnsavedDialog) {
        UnsavedChangesDialog(
            onSave = {
                showUnsavedDialog = false
                scope.launch {
                    DocumentTextEngine.writeDocument(context, activeUri, docType, textValue.text)
                        .onSuccess {
                            hasUnsavedChanges = false
                            onBack()
                        }
                        .onFailure {
                            snackbarHostState.showSnackbar("Unable to save directly — try Save As")
                        }
                }
            },
            onDiscard = {
                showUnsavedDialog = false
                onBack()
            },
            onDismiss = { showUnsavedDialog = false }
        )
    }
}

@Composable
private fun MarkdownPreviewPane(
    markdown: String,
    fontSizeSp: Int
) {
    val lines = remember(markdown) { markdown.split("\n") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        lines.forEach { rawLine ->
            val line = rawLine.trimEnd()
            when {
                line.startsWith("### ") -> Text(
                    text = parseInlineMarkdown(line.removePrefix("### ")),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                line.startsWith("## ") -> Text(
                    text = parseInlineMarkdown(line.removePrefix("## ")),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                line.startsWith("# ") -> Text(
                    text = parseInlineMarkdown(line.removePrefix("# ")),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                line.startsWith("> ") -> Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = parseInlineMarkdown(line.removePrefix("> ")),
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = fontSizeSp.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                line.startsWith("- ") || line.startsWith("* ") -> Row {
                    Text("•  ", fontSize = fontSizeSp.sp, color = MaterialTheme.colorScheme.primary)
                    Text(
                        text = parseInlineMarkdown(line.drop(2)),
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.5f).sp
                    )
                }
                line.isBlank() -> Spacer(modifier = Modifier.height(4.dp))
                else -> Text(
                    text = parseInlineMarkdown(line),
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.5f).sp
                )
            }
        }
    }
}

private fun parseInlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(text.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(text.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace))
                    append(text.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String {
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
                if (idx >= 0 && !cursor.isNull(idx)) return cursor.getString(idx)
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "Untitled.txt"
}