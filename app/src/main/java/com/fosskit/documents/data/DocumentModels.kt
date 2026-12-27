package com.fosskit.documents.data

enum class DocType(val label: String, val badge: String) {
    PDF("PDF", "PDF"),
    DOCX("Word", "DOCX"),
    ODT("OpenDocument", "ODT"),
    XLSX("Spreadsheet", "XLSX"),
    CSV("CSV", "CSV"),
    PPTX("Slides", "PPTX"),
    MARKDOWN("Markdown", "MD"),
    TEXT("Text", "TXT");

    companion object {
        fun fromNameAndMime(name: String, mimeType: String?): DocType {
            val lowerName = name.lowercase()
            val lowerMime = mimeType?.lowercase().orEmpty()

            return when {
                lowerName.endsWith(".pdf") || lowerMime == "application/pdf" -> PDF
                lowerName.endsWith(".docx") || lowerMime.contains("wordprocessingml") -> DOCX
                lowerName.endsWith(".odt") || lowerMime.contains("opendocument.text") -> ODT
                lowerName.endsWith(".xlsx") || lowerMime.contains("spreadsheetml") -> XLSX
                lowerName.endsWith(".csv") || lowerMime.contains("csv") -> CSV
                lowerName.endsWith(".pptx") || lowerMime.contains("presentationml") -> PPTX
                lowerName.endsWith(".md") || lowerName.endsWith(".markdown") || lowerMime.contains("markdown") -> MARKDOWN
                else -> TEXT
            }
        }
    }
}

enum class DocumentFilter(val label: String) {
    ALL("All"),
    PDF("PDF"),
    DOCS("Docs"),
    SHEETS("Sheets"),
    SLIDES("Slides"),
    TEXT("Text");

    fun matches(type: DocType): Boolean = when (this) {
        ALL -> true
        PDF -> type == DocType.PDF
        DOCS -> type == DocType.DOCX || type == DocType.ODT
        SHEETS -> type == DocType.XLSX || type == DocType.CSV
        SLIDES -> type == DocType.PPTX
        TEXT -> type == DocType.TEXT || type == DocType.MARKDOWN
    }
}

data class DocumentItem(
    val uriString: String,
    val name: String,
    val mimeType: String,
    val type: DocType,
    val sizeBytes: Long,
    val lastOpenedMillis: Long,
    val isPinned: Boolean = false
)

enum class NewFileTemplate(
    val title: String,
    val subtitle: String,
    val defaultName: String,
    val mimeType: String
) {
    MARKDOWN("Markdown Document", "Clean notes with live preview (.md)", "Untitled.md", "text/markdown"),
    TEXT("Plain Text", "Simple unformatted text (.txt)", "Untitled.txt", "text/plain"),
    DOCX("Word Document", "Standard OOXML document (.docx)", "Untitled.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    CSV("CSV Spreadsheet", "Comma-separated table (.csv)", "Untitled.csv", "text/csv"),
    XLSX("Excel Spreadsheet", "Standard OOXML workbook (.xlsx)", "Untitled.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
}