package com.torrentpro.app.data.engine

/**
 * Turns a folder chosen in Android's folder picker into a real path. libtorrent writes files
 * by path and cannot use the `content://` address the picker returns.
 */
object FolderPaths {
    private const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
    private const val DOWNLOADS = "com.android.providers.downloads.documents"
    private val SD_CARD_ID = Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}")

    /** Null when the folder is not on this device's storage, such as a cloud drive. */
    fun fromTree(authority: String?, documentId: String, primaryRoot: String, downloadsDir: String): String? =
        when (authority) {
            EXTERNAL_STORAGE -> {
                val volume = documentId.substringBefore(':')
                val root = when {
                    ':' !in documentId -> null
                    volume.equals("primary", ignoreCase = true) -> primaryRoot
                    volume.equals("home", ignoreCase = true) -> "$primaryRoot/Documents"
                    SD_CARD_ID.matches(volume) -> "/storage/$volume"
                    else -> null
                }
                root?.let { join(it, documentId.substringAfter(':')) }
            }
            DOWNLOADS -> when {
                documentId == "downloads" -> downloadsDir
                documentId.startsWith("raw:$primaryRoot/") ->
                    join(primaryRoot, documentId.removePrefix("raw:$primaryRoot/"))
                else -> null
            }
            else -> null
        }

    private fun join(root: String, relative: String): String? {
        val parts = relative.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) return null
        return if (parts.isEmpty()) root else root + "/" + parts.joinToString("/")
    }
}
