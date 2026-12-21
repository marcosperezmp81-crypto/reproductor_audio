package com.example.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale

data class ScannedFolderResult(
    val folderName: String,
    val tracks: List<AudioTrackEntity>,
)

class AudioFolderScanner(private val context: Context) {

    private val artworkDir: File by lazy {
        File(context.cacheDir, "artwork").apply { mkdirs() }
    }

    suspend fun scanFolder(treeUri: Uri): ScannedFolderResult = withContext(Dispatchers.IO) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootFolderName = queryFolderDisplayName(treeUri, rootDocId)
            ?: extractFallbackFolderName(rootDocId)

        val discovered = mutableListOf<RawAudioFile>()
        val visitedDirs = mutableSetOf<String>()

        scanDirectoryRecursive(
            treeUri = treeUri,
            parentDocId = rootDocId,
            currentFolderName = rootFolderName,
            depth = 0,
            visitedDirs = visitedDirs,
            outFiles = discovered,
        )

        val sorted = discovered.sortedWith(
            compareBy(String.CASE_INSENSITIVE_ORDER) { "${it.folderName}/${it.fileName}" },
        )

        val tracks = sorted.mapIndexed { index, raw ->
            buildTrackEntity(raw, index)
        }

        ScannedFolderResult(
            folderName = rootFolderName,
            tracks = tracks,
        )
    }

    private fun scanDirectoryRecursive(
        treeUri: Uri,
        parentDocId: String,
        currentFolderName: String,
        depth: Int,
        visitedDirs: MutableSet<String>,
        outFiles: MutableList<RawAudioFile>,
    ) {
        if (depth > MAX_RECURSION_DEPTH || !visitedDirs.add(parentDocId)) return

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

            while (cursor.moveToNext()) {
                if (idIdx < 0 || nameIdx < 0 || mimeIdx < 0) continue
                val docId = cursor.getString(idIdx) ?: continue
                val displayName = cursor.getString(nameIdx) ?: continue
                val mimeType = cursor.getString(mimeIdx) ?: ""

                if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (!displayName.startsWith(".")) {
                        scanDirectoryRecursive(
                            treeUri = treeUri,
                            parentDocId = docId,
                            currentFolderName = displayName,
                            depth = depth + 1,
                            visitedDirs = visitedDirs,
                            outFiles = outFiles,
                        )
                    }
                } else if (isSupportedAudioFile(displayName, mimeType)) {
                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val extension = extractExtension(displayName)
                    outFiles.add(
                        RawAudioFile(
                            uri = fileUri,
                            fileName = displayName,
                            folderName = currentFolderName,
                            extension = extension,
                        ),
                    )
                }
            }
        }
    }

    private fun queryFolderDisplayName(treeUri: Uri, rootDocId: String): String? {
        return try {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            context.contentResolver.query(docUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractFallbackFolderName(docId: String): String {
        val afterColon = docId.substringAfter(':', docId)
        val segment = afterColon.trimEnd('/').substringAfterLast('/')
        return segment.ifBlank { "Carpeta" }
    }

    private fun buildTrackEntity(raw: RawAudioFile, sortOrder: Int): AudioTrackEntity {
        val baseName = raw.fileName.substringBeforeLast('.').ifBlank { raw.fileName }
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var durationMs = 0L
        var artworkPath: String? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, raw.uri)
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L

            val embeddedArt = retriever.embeddedPicture
            if (embeddedArt != null && embeddedArt.isNotEmpty()) {
                artworkPath = saveArtworkToCache(raw.uri.toString(), embeddedArt)
            }
        } catch (_: Exception) {
            // Keep clean filename-derived metadata if the file tags cannot be parsed.
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
                // Ignore release errors on malformed media containers.
            }
        }

        val resolvedExtension = raw.extension.uppercase(Locale.ROOT).ifBlank { "AUDIO" }

        return AudioTrackEntity(
            uri = raw.uri.toString(),
            title = title ?: baseName,
            artist = artist ?: "",
            album = album ?: "",
            folderName = raw.folderName,
            fileName = raw.fileName,
            fileExtension = resolvedExtension,
            durationMs = durationMs,
            sortOrder = sortOrder,
            artworkPath = artworkPath,
        )
    }

    private fun saveArtworkToCache(uriString: String, bytes: ByteArray): String? {
        return try {
            val fileName = "${sha256Short(uriString)}.art"
            val target = File(artworkDir, fileName)
            if (!target.exists() || target.length() == 0L) {
                target.writeBytes(bytes)
            }
            target.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun isSupportedAudioFile(displayName: String, mimeType: String): Boolean {
        val lowerMime = mimeType.lowercase(Locale.ROOT)
        if (lowerMime.startsWith("audio/")) return true
        val ext = extractExtension(displayName)
        return ext in SUPPORTED_AUDIO_EXTENSIONS
    }

    private fun extractExtension(fileName: String): String {
        val dotIndex = fileName.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex == fileName.length - 1) return ""
        return fileName.substring(dotIndex + 1).lowercase(Locale.ROOT)
    }

    private data class RawAudioFile(
        val uri: Uri,
        val fileName: String,
        val folderName: String,
        val extension: String,
    )

    companion object {
        private const val MAX_RECURSION_DEPTH = 8
        private val SUPPORTED_AUDIO_EXTENSIONS = setOf(
            "mp3", "wav", "flac", "ogg", "oga", "m4a", "aac", "opus",
            "wma", "aiff", "aif", "alac", "ape", "amr", "mid", "midi",
            "mka", "mp2", "3ga", "caf", "wv",
        )
    }
}
