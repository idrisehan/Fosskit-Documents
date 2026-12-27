package com.fosskit.documents.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fosskit.documents.data.PreferencesManager
import com.fosskit.documents.engine.PdfReaderEngine
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.material.icons.outlined.Share
import com.fosskit.documents.ui.components.shareDocument

// ColorMatrix that cleanly inverts white paper to pure #000000 OLED black
private val OledInvertColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    uriString: String,
    preferencesManager: PreferencesManager,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val invertMode by preferencesManager.pdfOledInvert.collectAsState(initial = false)
    var engine by remember { mutableStateOf<PdfReaderEngine?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var showJumpDialog by remember { mutableStateOf(false) }

    // Zoom & horizontal pan state
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }

    val uri = remember(uriString) { Uri.parse(uriString) }
    val fileName = remember(uri) { resolveDisplayName(context, uri) }

    LaunchedEffect(uri) {
        isLoading = true
        errorMessage = null
        val result = PdfReaderEngine.open(context, uri)
        result.onSuccess { opened ->
            engine = opened
        }.onFailure { err ->
            errorMessage = err.localizedMessage ?: "Failed to open PDF"
        }
        isLoading = false
    }

    val currentEngine = engine
    DisposableEffect(currentEngine) {
        onDispose {
            currentEngine?.close()
        }
    }

    val currentPage by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceAtLeast(1) }
    }

    val screenWidthPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.toPx().toInt()
    }
    val renderWidthPx = (screenWidthPx * 1.5f).toInt().coerceIn(720, 1800)

    Scaffold(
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
                        val count = engine?.pageCount ?: 0
                        if (count > 0) {
                            Text(
                                text = "Page $currentPage of $count",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if ((engine?.pageCount ?: 0) > 1) {
                        IconButton(onClick = { showJumpDialog = true }) {
                            Icon(Icons.Outlined.FindInPage, contentDescription = "Jump to page")
                        }
                    }
                    IconButton(
                        onClick = {
                            scope.launch { preferencesManager.setPdfOledInvert(!invertMode) }
                        }
                    ) {
                        Icon(
                            imageVector = if (invertMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                            contentDescription = "Toggle OLED reading mode"
                        )
                    }
                    IconButton(onClick = { shareDocument(context, uri, "application/pdf") }) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share PDF")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            when {
                isLoading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                errorMessage != null -> {
                    Text(
                        text = errorMessage ?: "Unable to open PDF",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }

                engine != null -> {
                    val activeEngine = engine!!
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (scale > 1.05f) {
                                            scale = 1f
                                            offsetX = 0f
                                        } else {
                                            scale = 2.0f
                                        }
                                    }
                                )
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val pointerCount = event.changes.count { it.pressed }
                                        if (pointerCount >= 2) {
                                            val zoomChange = event.calculateZoom()
                                            val panChange = event.calculatePan()
                                            val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                            if (centroidSize > 0f) {
                                                val newScale = (scale * zoomChange).coerceIn(1f, 3.5f)
                                                scale = newScale
                                                if (newScale > 1f) {
                                                    val maxOffset = (size.width * (newScale - 1f)) / 2f
                                                    offsetX = (offsetX + panChange.x).coerceIn(-maxOffset, maxOffset)
                                                } else {
                                                    offsetX = 0f
                                                }
                                                event.changes.forEach {
                                                    if (it.positionChanged()) it.consume()
                                                }
                                            }
                                        } else if (scale > 1.05f && pointerCount == 1) {
                                            val panChange = event.calculatePan()
                                            if (abs(panChange.x) > abs(panChange.y)) {
                                                val maxOffset = (size.width * (scale - 1f)) / 2f
                                                offsetX = (offsetX + panChange.x).coerceIn(-maxOffset, maxOffset)
                                                event.changes.forEach {
                                                    if (it.positionChanged()) it.consume()
                                                }
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offsetX
                                },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(activeEngine.pageCount) { pageIndex ->
                                PdfPageCard(
                                    engine = activeEngine,
                                    pageIndex = pageIndex,
                                    targetWidthPx = renderWidthPx,
                                    invertMode = invertMode
                                )
                            }
                        }

                        // Floating zoom reset chip when zoomed in
                        if (scale > 1.05f) {
                            Surface(
                                onClick = {
                                    scale = 1f
                                    offsetX = 0f
                                },
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ZoomOutMap,
                                        contentDescription = "Reset zoom",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = String.format("%.1fx • Reset", scale),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showJumpDialog && engine != null) {
        JumpToPageDialog(
            currentPage = currentPage,
            pageCount = engine!!.pageCount,
            onDismiss = { showJumpDialog = false },
            onJump = { targetPage ->
                showJumpDialog = false
                scope.launch {
                    listState.scrollToItem((targetPage - 1).coerceIn(0, engine!!.pageCount - 1))
                }
            }
        )
    }
}

@Composable
private fun PdfPageCard(
    engine: PdfReaderEngine,
    pageIndex: Int,
    targetWidthPx: Int,
    invertMode: Boolean
) {
    var bitmap by remember(engine, pageIndex) { mutableStateOf<Bitmap?>(null) }
    var renderError by remember(engine, pageIndex) { mutableStateOf<String?>(null) }

    LaunchedEffect(engine, pageIndex, targetWidthPx) {
        renderError = null
        val result = kotlinx.coroutines.withTimeoutOrNull(6000L) {
            engine.renderPage(pageIndex, targetWidthPx)
        }
        if (result == null) {
            renderError = "Timed out rendering page ${pageIndex + 1}"
        } else {
            result
                .onSuccess { bitmap = it }
                .onFailure { renderError = it.message ?: it.javaClass.simpleName }
        }
    }

    val pageBg = if (invertMode) Color.Black else Color.White

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(pageBg),
        contentAlignment = Alignment.Center
    ) {
        val currentBitmap = bitmap
        when {
            currentBitmap != null && !currentBitmap.isRecycled -> {
                val ratio = currentBitmap.width.toFloat() / currentBitmap.height.toFloat().coerceAtLeast(1f)
                Image(
                    bitmap = currentBitmap.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    contentScale = ContentScale.FillWidth,
                    colorFilter = if (invertMode) OledInvertColorFilter else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio)
                )
            }
            renderError != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Page ${pageIndex + 1} error: $renderError",
                        color = Color.Red,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = Color.Gray
                    )
                }
            }
        }
    }
}

@Composable
private fun JumpToPageDialog(
    currentPage: Int,
    pageCount: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit
) {
    var input by remember { mutableStateOf(currentPage.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jump to Page") },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { value -> input = value.filter { it.isDigit() } },
                label = { Text("Page (1 - $pageCount)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = input.toIntOrNull()
                    if (parsed != null && parsed in 1..pageCount) {
                        onJump(parsed)
                    }
                }
            ) {
                Text("Go")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun resolveDisplayName(context: android.content.Context, uri: Uri): String {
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
                    return cursor.getString(idx)
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "PDF Document"
}