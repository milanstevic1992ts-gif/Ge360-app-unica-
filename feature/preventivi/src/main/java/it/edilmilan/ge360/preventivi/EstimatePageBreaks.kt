package it.edilmilan.ge360.preventivi

/** Restituisce gruppi di righe intere usando le misure del layout Android. */
internal object EstimatePageBreaks {
    fun ranges(count: Int, limit: Int, top: (Int) -> Int, bottom: (Int) -> Int): List<IntRange> {
        val result = mutableListOf<IntRange>()
        var first = 0
        while (first < count) {
            val maxBottom = top(first) + limit
            var end = first + 1
            while (end < count && bottom(end) <= maxBottom) end++
            result += first until end
            first = end
        }
        return result
    }
}
