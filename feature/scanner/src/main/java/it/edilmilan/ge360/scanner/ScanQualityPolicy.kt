package it.edilmilan.ge360.scanner

internal object ScanQualityPolicy {
    const val MAX_OCR_PAGES = 50
    const val MAX_PDF_BYTES = 100L * 1024 * 1024
    const val MAX_RENDER_EDGE = 2400
    enum class PageState { READ, NO_TEXT, FAILED }
    data class Page(val index: Int, val state: PageState, val text: String = "")
    data class Report(val pageCount: Int, val pages: List<Page>, val error: String? = null) {
        val text: String get() = pages.sortedBy { it.index }.joinToString("\n\n") { it.text }
        val readCount: Int get() = pages.count { it.state == PageState.READ }
        val incomplete: Boolean get() = error != null || pageCount <= 0 ||
            pages.size != pageCount || pages.any { it.state != PageState.READ }
        fun summary(): String {
            if (pageCount <= 0) return "PDF non analizzato · controlla il documento"
            val unread = pages.filter { it.state != PageState.READ }.map { it.index + 1 }
            return "$readCount/$pageCount pagine con testo" +
                (if (unread.isEmpty()) "" else " · verifica pagine " + unread.joinToString(", ")) +
                (if (pages.size < pageCount) " · ${pageCount - pages.size} non analizzate" else "") +
                (if (error != null) " · lettura interrotta" else "")
        }
    }
    fun page(index: Int, text: String?): Page = when {
        text == null -> Page(index, PageState.FAILED)
        text.isBlank() -> Page(index, PageState.NO_TEXT)
        else -> Page(index, PageState.READ, text)
    }
    fun renderSize(width: Int, height: Int): Pair<Int, Int> {
        require(width > 0 && height > 0)
        val factor = MAX_RENDER_EDGE.toDouble() / maxOf(width, height)
        return (width * factor).toInt().coerceIn(1, MAX_RENDER_EDGE) to
            (height * factor).toInt().coerceIn(1, MAX_RENDER_EDGE)
    }
    fun validId(id: String): Boolean = runCatching { java.util.UUID.fromString(id).toString() == id }.getOrDefault(false)
    fun visibleInScope(requested: String, actual: String): Boolean = requested.isBlank() || requested == actual
    fun mayCreateExpense(type: String, alreadyLinked: Boolean): Boolean = alreadyLinked || type !in setOf("FIR", "DDT")
}
