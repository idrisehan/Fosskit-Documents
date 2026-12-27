package com.fosskit.documents

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fosskit.documents.data.AppAccent
import com.fosskit.documents.data.AppThemeMode
import com.fosskit.documents.data.PreferencesManager
import com.fosskit.documents.ui.navigation.DocumentsNavHost
import com.fosskit.documents.ui.theme.FosskitDocumentsTheme

class MainActivity : ComponentActivity() {

    private var incomingUri by mutableStateOf<Uri?>(null)
    private var incomingMimeType by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        val preferencesManager = PreferencesManager(applicationContext)

        setContent {
            val themeMode by preferencesManager.themeMode.collectAsState(initial = AppThemeMode.OLED)
            val accent by preferencesManager.accent.collectAsState(initial = AppAccent.MONOCHROME)

            FosskitDocumentsTheme(
                themeMode = themeMode,
                accent = accent
            ) {
                DocumentsNavHost(
                    preferencesManager = preferencesManager,
                    incomingUri = incomingUri,
                    incomingMimeType = incomingMimeType,
                    onIncomingIntentHandled = {
                        incomingUri = null
                        incomingMimeType = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW || intent?.action == Intent.ACTION_EDIT) {
            val uri = intent.data ?: return
            incomingUri = uri
            incomingMimeType = intent.type ?: contentResolver.getType(uri)
        }
    }
}