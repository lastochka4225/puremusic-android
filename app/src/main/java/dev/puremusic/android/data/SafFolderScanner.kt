package dev.puremusic.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import dev.puremusic.android.domain.FolderImport

/**
 * Обход папки, выбранной через системный SAF-пикер (OpenDocumentTree):
 * сохраняет разрешение на дерево (чтобы треки читались после перезапуска)
 * и рекурсивно собирает аудиофайлы. Скрытые папки и файлы (начинающиеся с «.»)
 * пропускаются, глубина ограничена.
 */
class SafFolderScanner(private val context: Context) {
    fun persistTreePermission(treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    fun scan(treeUri: Uri): List<FolderImport.Candidate> {
        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return emptyList()
        val out = ArrayList<FolderImport.Candidate>()
        walk(root, 0, out)
        return FolderImport.select(out, emptySet())
    }

    private fun walk(dir: DocumentFile, depth: Int, out: MutableList<FolderImport.Candidate>) {
        if (depth > MAX_DEPTH) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                walk(child, depth + 1, out)
            } else if (child.isFile && FolderImport.isAudio(name, child.type)) {
                out += FolderImport.Candidate(
                    uri = child.uri.toString(),
                    name = name,
                    sizeBytes = child.length(),
                    mime = child.type,
                )
            }
        }
    }

    private companion object {
        const val MAX_DEPTH = 16
    }
}
