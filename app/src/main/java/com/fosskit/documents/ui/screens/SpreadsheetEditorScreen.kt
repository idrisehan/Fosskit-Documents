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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SaveAs
import androidx.compose.material.icons.outlined.SortByAlpha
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fosskit.documents.data.DocType
import com.fosskit.documents.data.PreferencesManager
import com.fosskit.documents.engine.PdfExporter
import com.fosskit.documents.engine.SheetData
import com.fosskit.documents.engine.SpreadsheetEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpreadsheetEditorScreen(
    uriString: String,
    preferencesManager: PreferencesManager,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val autoSave by preferencesManager.autoSave.collectAsState(initial = true)

    var activeUri by remember(uriString) { mutableStateOf(Uri.parse(uriString)) }
    var fileName by remember(activeUri) { mutableStateOf(resolveSheetName(context, activeUri)) }
    val docType = remember(fileName, activeUri) {
        DocType.fromNameAndMime(fileName, context.contentResolver.getType(activeUri))
    }

    var isLoading by remember { mutableStateOf(true) }
    var sheetData by remember { mutableStateOf(SheetData(emptyList()).normalized()) }
    var hasUnsavedChanges by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = hasUnsavedChanges) {
        showUnsavedDialog = true
    }

    // Selection state
    var selectedRow by remember { mutableIntStateOf(0) }
    var selectedCol by remember { mutableIntStateOf(0) }

    // Filter & Sort state
    var showFilterBar by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }
    var sortAscending by remember { mutableStateOf(true) }
    var showMenu by remember { mutableStateOf(false) }

    // Undo / Redo stacks
    val undoStack = remember { mutableStateListOf<SheetData>() }
    val redoStack = remember { mutableStateListOf<SheetData>() }

    val horizontalScrollState = rememberScrollState()

    fun commitSheetChange(newData: SheetData) {
        undoStack.add(sheetData)
        if (undoStack.size > 30) undoStack.removeAt(0)
        redoStack.clear()
        sheetData = newData
        hasUnsavedChanges = true
    }

    LaunchedEffect(activeUri) {
        isLoading = true
        SpreadsheetEngine.readSpreadsheet(context, activeUri, docType)
            .onSuccess { loaded ->
                sheetData = loaded
                undoStack.clear()
                redoStack.clear()
                hasUnsavedChanges = false
            }
            .onFailure { err ->
                snackbarHostState.showSnackbar(err.localizedMessage ?: "Failed to load spreadsheet")
            }
        isLoading = false
    }

    // Debounced auto-save
    LaunchedEffect(sheetData, autoSave, hasUnsavedChanges) {
        if (autoSave && hasUnsavedChanges && !isLoading) {
            delay(1800)
            SpreadsheetEngine.writeSpreadsheet(context, activeUri, docType, sheetData)
                .onSuccess { hasUnsavedChanges = false }
        }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val destUri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && destUri != null) {
            scope.launch {
                val destName = resolveSheetName(context, destUri)
                val destType = DocType.fromNameAndMime(destName, context.contentResolver.getType(destUri))
                SpreadsheetEngine.writeSpreadsheet(context, destUri, destType, sheetData)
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
                val title = fileName.substringBeforeLast('.')
                PdfExporter.exportTextToPdf(context, destUri, title, sheetData.toPlainTextTable())
                    .onSuccess { snackbarHostState.showSnackbar("Exported to PDF") }
                    .onFailure { snackbarHostState.showSnackbar("PDF export failed") }
            }
        }
    }

    val selectedCellValue = sheetData.rows
        .getOrNull(selectedRow)
        ?.getOrNull(selectedCol)
        .orEmpty()

    val selectedCellRef = "${SpreadsheetEngine.columnIndexToLetters(selectedCol)}${selectedRow + 1}"

    // Indexed rows after optional filtering
    val displayedRows = remember(sheetData, filterQuery) {
        val indexed = sheetData.rows.mapIndexed { idx, row -> idx to row }
        if (filterQuery.isBlank()) indexed
        else indexed.filter { (_, row) ->
            row.any { it.contains(filterQuery.trim(), ignoreCase = true) }
        }
    }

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
                            text = if (hasUnsavedChanges) "${docType.badge} • Unsaved" else "${docType.badge} • Saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (hasUnsavedChanges) {
                            showUnsavedDialog = true
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        enabled = undoStack.isNotEmpty(),
                        onClick = {
                            if (undoStack.isNotEmpty()) {
                                redoStack.add(sheetData)
                                sheetData = undoStack.removeAt(undoStack.lastIndex)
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
                                undoStack.add(sheetData)
                                sheetData = redoStack.removeAt(redoStack.lastIndex)
                                hasUnsavedChanges = true
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo")
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Options")
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Filter rows") },
                                leadingIcon = { Icon(Icons.Outlined.FilterList, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    showFilterBar = !showFilterBar
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    val colLetter = SpreadsheetEngine.columnIndexToLetters(selectedCol)
                                    Text("Sort Col $colLetter (${if (sortAscending) "A→Z" else "Z→A"})")
                                },
                                leadingIcon = { Icon(Icons.Outlined.SortByAlpha, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    if (sheetData.rows.size > 1) {
                                        val header = sheetData.rows.first()
                                        val body = sheetData.rows.drop(1)
                                        val nonEmpty = body.filter { row -> row.any { it.isNotBlank() } }
                                        val empty = body.filter { row -> row.all { it.isBlank() } }
                                        val sorted = if (sortAscending) {
                                            nonEmpty.sortedBy { it.getOrNull(selectedCol).orEmpty().lowercase() }
                                        } else {
                                            nonEmpty.sortedByDescending { it.getOrNull(selectedCol).orEmpty().lowercase() }
                                        }
                                        sortAscending = !sortAscending
                                        commitSheetChange(SheetData(listOf(header) + sorted + empty))
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Add Row") },
                                leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    val newRow = List(sheetData.colCount) { "" }
                                    commitSheetChange(SheetData(sheetData.rows + listOf(newRow)))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Add Column") },
                                leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    val expanded = sheetData.rows.map { it + "" }
                                    commitSheetChange(SheetData(expanded))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Save") },
                                leadingIcon = { Icon(Icons.Outlined.Save, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    scope.launch {
                                        SpreadsheetEngine.writeSpreadsheet(context, activeUri, docType, sheetData)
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
                            DropdownMenuItem(
                                text = { Text("Save As...") },
                                leadingIcon = { Icon(Icons.Outlined.SaveAs, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    val mime = if (docType == DocType.XLSX) {
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                    } else {
                                        "text/csv"
                                    }
                                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                        addCategory(Intent.CATEGORY_OPENABLE)
                                        type = mime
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
            // Optional Filter Bar
            if (showFilterBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = { Text("Filter rows...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        filterQuery = ""
                        showFilterBar = false
                    }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close filter")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            // Active Cell Editor Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = selectedCellRef,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                OutlinedTextField(
                    value = selectedCellValue,
                    onValueChange = { newVal ->
                        val updatedRows = sheetData.rows.mapIndexed { rIdx, row ->
                            if (rIdx == selectedRow) {
                                row.mapIndexed { cIdx, cell ->
                                    if (cIdx == selectedCol) newVal else cell
                                }
                            } else row
                        }
                        commitSheetChange(SheetData(updatedRows))
                    },
                    placeholder = { Text("Enter value...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val cellWidth = 124.dp
                val rowHeaderWidth = 44.dp
                val cellHeight = 40.dp

                // Column Header Row (A, B, C...)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Box(
                        modifier = Modifier
                            .width(rowHeaderWidth)
                            .height(34.dp)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "#",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(modifier = Modifier.horizontalScroll(horizontalScrollState)) {
                        for (c in 0 until sheetData.colCount) {
                            val isSelectedCol = c == selectedCol
                            Box(
                                modifier = Modifier
                                    .width(cellWidth)
                                    .height(34.dp)
                                    .background(
                                        if (isSelectedCol) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainer
                                    )
                                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                    .clickable { selectedCol = c },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = SpreadsheetEngine.columnIndexToLetters(c),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelectedCol) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelectedCol) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Scrollable Data Rows
                LazyColumn(modifier = Modifier.weight(1f)) {
                    itemsIndexed(displayedRows, key = { _, pair -> pair.first }) { _, (originalRowIdx, row) ->
                        val isSelectedRow = originalRowIdx == selectedRow
                        Row(modifier = Modifier.fillMaxWidth()) {
                            // Row Number Header
                            Box(
                                modifier = Modifier
                                    .width(rowHeaderWidth)
                                    .height(cellHeight)
                                    .background(
                                        if (isSelectedRow) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                    .clickable { selectedRow = originalRowIdx },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${originalRowIdx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelectedRow) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Row Cells
                            Row(modifier = Modifier.horizontalScroll(horizontalScrollState)) {
                                row.forEachIndexed { colIdx, cellValue ->
                                    val isSelectedCell = originalRowIdx == selectedRow && colIdx == selectedCol
                                    Box(
                                        modifier = Modifier
                                            .width(cellWidth)
                                            .height(cellHeight)
                                            .background(
                                                if (isSelectedCell) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.background
                                            )
                                            .border(
                                                width = if (isSelectedCell) 1.5.dp else 0.5.dp,
                                                color = if (isSelectedCell) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outlineVariant
                                            )
                                            .clickable {
                                                selectedRow = originalRowIdx
                                                selectedCol = colIdx
                                            }
                                            .padding(horizontal = 8.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = cellValue,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Status Bar
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${displayedRows.size} rows • ${sheetData.colCount} cols",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Cell $selectedCellRef",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }

    if (showUnsavedDialog) {
        UnsavedChangesDialog(
            onSave = {
                showUnsavedDialog = false
                scope.launch {
                    SpreadsheetEngine.writeSpreadsheet(context, activeUri, docType, sheetData)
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

private fun resolveSheetName(context: android.content.Context, uri: Uri): String {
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
    return uri.lastPathSegment?.substringAfterLast('/') ?: "Untitled.csv"
}