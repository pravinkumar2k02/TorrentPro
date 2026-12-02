package com.torrentpro.app.data.engine

/** The part of a file asked for by an HTTP Range header. [end] is inclusive. */
data class HttpRange(val start: Long, val end: Long, val isPartial: Boolean) {
    val length: Long get() = end - start + 1

    companion object {
        /**
         * Reads `bytes=a-b`, `bytes=a-` and `bytes=-n`. Without a usable header the whole file
         * is returned. Null means the range lies outside the file.
         */
        fun parse(header: String?, total: Long): HttpRange? {
            if (total <= 0) return null
            val whole = HttpRange(0, total - 1, isPartial = false)
            if (header == null || !header.startsWith("bytes=")) return whole
            val spec = header.removePrefix("bytes=").substringBefore(',').trim()
            if ('-' !in spec) return whole
            val first = spec.substringBefore('-').trim()
            val last = spec.substringAfter('-').trim()
            if (first.isEmpty()) {
                val suffix = last.toLongOrNull() ?: return whole
                if (suffix <= 0) return null
                return HttpRange(maxOf(0, total - suffix), total - 1, isPartial = true)
            }
            val start = first.toLongOrNull() ?: return whole
            val end = if (last.isEmpty()) total - 1 else last.toLongOrNull() ?: return whole
            if (start < 0 || start >= total || start > end) return null
            return HttpRange(start, minOf(end, total - 1), isPartial = true)
        }
    }
}
