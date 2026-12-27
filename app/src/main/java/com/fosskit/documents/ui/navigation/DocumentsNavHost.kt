package com.fosskit.documents.ui.navigation

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fosskit.documents.data.DocumentRepository
import com.fosskit.documents.data.PreferencesManager
import com.fosskit.documents.ui.screens.DocumentEditorScreen
import com.fosskit.documents.ui.screens.HomeScreen
import com.fosskit.documents.ui.screens.PdfViewerScreen
import com.fosskit.documents.ui.screens.SettingsAboutScreen
import com.fosskit.documents.ui.screens.SettingsAppearanceScreen
import com.fosskit.documents.ui.screens.SettingsEditorScreen
import com.fosskit.documents.ui.screens.SettingsHomeScreen
import com.fosskit.documents.ui.screens.SettingsStorageScreen
import com.fosskit.documents.ui.screens.SlideViewerScreen
import com.fosskit.documents.ui.screens.SpreadsheetEditorScreen

@Composable
fun DocumentsNavHost(
    preferencesManager: PreferencesManager,
    incomingUri: Uri?,
    incomingMimeType: String?,
    onIncomingIntentHandled: () -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val repository = remember(context, preferencesManager) {
        DocumentRepository(context.applicationContext, preferencesManager)
    }

    LaunchedEffect(incomingUri, incomingMimeType) {
        if (incomingUri != null) {
            val item = repository.recordOpenedDocument(incomingUri, incomingMimeType)
            val route = resolveRouteForUri(item.uriString, item.mimeType)
            navController.navigate(route) {
                launchSingleTop = true
            }
            onIncomingIntentHandled()
        }
    }

    NavHost(
        navController = navController,
        startDestination = NavRoutes.HOME,
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None }
    ) {
        composable(NavRoutes.HOME) {
            HomeScreen(
                repository = repository,
                onOpenDocument = { uriString, mimeType ->
                    val route = resolveRouteForUri(uriString, mimeType)
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                },
                onSettingsClick = { navController.navigate(NavRoutes.SETTINGS) }
            )
        }

        composable(
            route = NavRoutes.PDF_VIEWER,
            arguments = listOf(navArgument("uri") { type = NavType.StringType; defaultValue = "" })
        ) { entry ->
            val uri = entry.arguments?.getString("uri").orEmpty()
            PdfViewerScreen(
                uriString = uri,
                preferencesManager = preferencesManager,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = NavRoutes.DOC_EDITOR,
            arguments = listOf(navArgument("uri") { type = NavType.StringType; defaultValue = "" })
        ) { entry ->
            val uri = entry.arguments?.getString("uri").orEmpty()
            DocumentEditorScreen(
                uriString = uri,
                preferencesManager = preferencesManager,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = NavRoutes.SHEET_EDITOR,
            arguments = listOf(navArgument("uri") { type = NavType.StringType; defaultValue = "" })
        ) { entry ->
            val uri = entry.arguments?.getString("uri").orEmpty()
            SpreadsheetEditorScreen(
                uriString = uri,
                preferencesManager = preferencesManager,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = NavRoutes.SLIDE_VIEWER,
            arguments = listOf(navArgument("uri") { type = NavType.StringType; defaultValue = "" })
        ) { entry ->
            val uri = entry.arguments?.getString("uri").orEmpty()
            SlideViewerScreen(
                uriString = uri,
                onBack = { navController.popBackStack() }
            )
        }

        composable(NavRoutes.SETTINGS) {
            SettingsHomeScreen(
                onBack = { navController.popBackStack() },
                onOpenAppearance = { navController.navigate(NavRoutes.SETTINGS_APPEARANCE) },
                onOpenEditor = { navController.navigate(NavRoutes.SETTINGS_EDITOR) },
                onOpenStorage = { navController.navigate(NavRoutes.SETTINGS_STORAGE) },
                onOpenAbout = { navController.navigate(NavRoutes.SETTINGS_ABOUT) }
            )
        }

        composable(NavRoutes.SETTINGS_APPEARANCE) {
            SettingsAppearanceScreen(
                preferencesManager = preferencesManager,
                onBack = { navController.popBackStack() }
            )
        }

        composable(NavRoutes.SETTINGS_EDITOR) {
            SettingsEditorScreen(
                preferencesManager = preferencesManager,
                onBack = { navController.popBackStack() }
            )
        }

        composable(NavRoutes.SETTINGS_STORAGE) {
            SettingsStorageScreen(
                repository = repository,
                onBack = { navController.popBackStack() }
            )
        }

        composable(NavRoutes.SETTINGS_ABOUT) {
            SettingsAboutScreen(
                onBack = { navController.popBackStack() }
            )
        }
    }
}

fun resolveRouteForUri(uriString: String, mimeType: String?): String {
    val lowerUri = uriString.lowercase()
    val lowerMime = mimeType?.lowercase().orEmpty()

    return when {
        lowerMime == "application/pdf" || lowerUri.endsWith(".pdf") ->
            NavRoutes.pdfViewer(uriString)

        lowerMime.contains("spreadsheet") ||
                lowerMime.contains("csv") ||
                lowerUri.endsWith(".xlsx") ||
                lowerUri.endsWith(".csv") ->
            NavRoutes.sheetEditor(uriString)

        lowerMime.contains("presentation") ||
                lowerUri.endsWith(".pptx") ->
            NavRoutes.slideViewer(uriString)

        else ->
            NavRoutes.docEditor(uriString)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceholderScreen(
    title: String,
    subtitle: String,
    showSettings: Boolean = false,
    onSettingsClick: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (showSettings && onSettingsClick != null) {
                        IconButton(onClick = onSettingsClick) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}