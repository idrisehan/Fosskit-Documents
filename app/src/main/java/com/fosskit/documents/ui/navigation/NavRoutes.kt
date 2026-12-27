package com.fosskit.documents.ui.navigation

import android.net.Uri

object NavRoutes {
    const val HOME = "home"
    const val PDF_VIEWER = "pdf_viewer?uri={uri}"
    const val DOC_EDITOR = "doc_editor?uri={uri}"
    const val SHEET_EDITOR = "sheet_editor?uri={uri}"
    const val SLIDE_VIEWER = "slide_viewer?uri={uri}"
    const val SETTINGS = "settings"
    const val SETTINGS_APPEARANCE = "settings_appearance"
    const val SETTINGS_EDITOR = "settings_editor"
    const val SETTINGS_STORAGE = "settings_storage"
    const val SETTINGS_ABOUT = "settings_about"

    fun pdfViewer(uri: String): String = "pdf_viewer?uri=${Uri.encode(uri)}"
    fun docEditor(uri: String): String = "doc_editor?uri=${Uri.encode(uri)}"
    fun sheetEditor(uri: String): String = "sheet_editor?uri=${Uri.encode(uri)}"
    fun slideViewer(uri: String): String = "slide_viewer?uri=${Uri.encode(uri)}"
}