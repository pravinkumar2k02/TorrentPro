package com.torrentpro.app.data.engine

/** A file that is still downloading, as the stream server sees it. */
interface StreamSource {
    /** Size the file will have when it is complete. */
    val totalBytes: Long

    /** Bytes readable from [position] right now, at most [max]. 0 means they are not here yet. */
    fun availableBytes(position: Long, max: Long): Long

    /** Asks for the data from [position] onwards to be downloaded next. */
    fun prioritize(position: Long)
}

/** Maps positions in one file of a torrent onto the torrent's pieces. */
object PieceMath {

    fun pieceAt(fileOffset: Long, pieceLength: Int, position: Long): Int =
        ((fileOffset + position) / pieceLength).toInt()

    /**
     * How many bytes starting at [position] in the file are covered by pieces already
     * downloaded, without a gap, up to [max].
     */
    fun availableBytes(
        fileOffset: Long,
        fileSize: Long,
        pieceLength: Int,
        position: Long,
        max: Long,
        havePiece: (Int) -> Boolean
    ): Long {
        if (pieceLength <= 0 || position < 0 || position >= fileSize || max <= 0) return 0
        val wanted = minOf(max, fileSize - position)
        var available = 0L
        while (available < wanted) {
            val absolute = fileOffset + position + available
            val piece = (absolute / pieceLength).toInt()
            if (!havePiece(piece)) break
            available += (piece + 1L) * pieceLength - absolute
        }
        return minOf(available, wanted)
    }
}
