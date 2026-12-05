package com.findxstd.warp

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** size null berarti penyedia file tidak memberi tahu ukurannya. */
data class Picked(val uri: Uri, val name: String, val size: Long?, val isFolder: Boolean, val fileCount: Int)

class SelectionModel(app: Application) : AndroidViewModel(app) {
    val items = mutableStateListOf<Picked>()
    var loading by mutableStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)

    fun addFiles(uris: List<Uri>) = load(uris) { uri ->
        val context = getApplication<Application>()
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (!c.moveToFirst()) null
            else Picked(uri, c.getString(0) ?: "file", if (c.isNull(1)) null else c.getLong(1), false, 1)
        }
    }

    fun addFolder(uri: Uri) = load(listOf(uri)) {
        val root = DocumentFile.fromTreeUri(getApplication(), it) ?: return@load null
        var count = 0
        var size = 0L
        val queue = ArrayDeque(listOf(root))
        while (queue.isNotEmpty()) {
            for (child in queue.removeFirst().listFiles()) {
                if (child.isDirectory) queue.add(child) else { count++; size += child.length() }
                check(count <= 50_000) { "terlalu banyak file" }
            }
        }
        Picked(it, root.name ?: "folder", size, true, count)
    }

    private fun load(uris: List<Uri>, read: (Uri) -> Picked?) {
        viewModelScope.launch {
            loading++
            for (uri in uris) {
                if (items.any { it.uri == uri }) continue
                val picked = withContext(Dispatchers.IO) { runCatching { read(uri) }.getOrNull() }
                if (picked == null) error = "Sebagian item tidak bisa dibaca."
                else if (items.none { it.uri == uri }) items.add(picked)
            }
            loading--
        }
    }
}
