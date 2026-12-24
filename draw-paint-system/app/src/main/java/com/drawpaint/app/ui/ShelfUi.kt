package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.Shelf
import com.drawpaint.app.data.ShelfFilter
import com.drawpaint.app.data.ShelfSort

/** Baris filter rak: cari judul, urutan, Semua / Favorit / Tanpa folder / folder / tag. */
@Composable
fun ShelfBar(
    books: List<Notebook>,
    filter: ShelfFilter,
    sort: ShelfSort,
    query: String,
    onFilter: (ShelfFilter) -> Unit,
    onSort: (ShelfSort) -> Unit,
    onQuery: (String) -> Unit,
) {
    val folders = Shelf.folders(books)
    val tags = Shelf.tags(books)
    var sortMenu by remember { mutableStateOf(false) }
    val favs = books.count { it.favorite }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query, onValueChange = { onQuery(it.take(60)) }, singleLine = true,
                placeholder = { Text(tr("Cari judul, folder, atau tag")) },
                leadingIcon = { Icon(ToolIcons.of("search"), null, Modifier.size(20.dp), tint = TextSecondary) },
                trailingIcon = if (query.isEmpty()) null else ({ IconAction("close", tr("Hapus pencarian"), tint = TextSecondary) { onQuery("") } }),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.widthIn(max = 420.dp).weight(1f, fill = false).fillMaxWidth(),
            )
            Box {
                ToolButton("⇅  ${sort.label}") { sortMenu = true }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    ShelfSort.entries.forEach { s -> DropdownMenuItem(text = { Text(s.label) }, onClick = { sortMenu = false; onSort(s) }) }
                }
            }
        }
        if (favs > 0 || folders.isNotEmpty() || tags.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Semua %1\$s", books.size), selected = filter == ShelfFilter.All) { onFilter(ShelfFilter.All) }
            if (favs > 0) ToolButton(tr("★ Favorit %1\$s", favs), selected = filter == ShelfFilter.Favorites) { onFilter(ShelfFilter.Favorites) }
            if (folders.isNotEmpty()) {
                val unfiled = books.count { it.folder.isBlank() }
                if (unfiled > 0) ToolButton(tr("Tanpa folder %1\$s", unfiled), selected = filter == ShelfFilter.Unfiled) { onFilter(ShelfFilter.Unfiled) }
            }
            folders.forEach { (name, n) ->
                ToolButton("📁 $name $n", selected = filter == ShelfFilter.Folder(name)) { onFilter(ShelfFilter.Folder(name)) }
            }
            tags.forEach { (name, n) ->
                ToolButton("#$name $n", selected = filter == ShelfFilter.Tag(name)) { onFilter(ShelfFilter.Tag(name)) }
            }
        }
    }
}

/** Pilih folder yang ada, buat folder baru, atau keluarkan dari folder. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FolderDialog(nb: Notebook, folders: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Pindahkan \"%1\$s\"", nb.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (folders.isNotEmpty()) {
                    Text(tr("Folder yang ada"), fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        folders.forEach { f -> ToolButton("📁 $f", selected = nb.folder == f) { onPick(f) } }
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it.take(Shelf.MAX_NAME) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(tr("Folder baru, misal: Semester 3")) })
                Text(tr("Susunan folder ini hanya terlihat olehmu, dan ikut ke perangkat lain di akun yang sama."), color = TextSecondary, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = Shelf.cleanFolder(name).isNotEmpty(), onClick = { onPick(Shelf.cleanFolder(name)) }) { Text(tr("Buat & pindahkan")) }
        },
        dismissButton = {
            Row {
                if (nb.folder.isNotEmpty()) TextButton(onClick = { onPick("") }) { Text(tr("Keluarkan dari folder")) }
                TextButton(onClick = onDismiss) { Text(tr("Batal")) }
            }
        },
    )
}

/** Atur tag: ketik dipisah koma, atau ketuk tag yang sudah dipakai buku lain. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsDialog(nb: Notebook, known: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    var text by remember { mutableStateOf(Shelf.formatTags(nb.tags)) }
    val current = Shelf.parseTags(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Tag \"%1\$s\"", nb.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it.take(300) }, modifier = Modifier.fillMaxWidth(), label = { Text(tr("Pisahkan dengan koma")) },
                    placeholder = { Text(tr("kalkulus, uts, semester-3")) })
                val others = known.filter { it !in current }
                if (others.isNotEmpty()) {
                    Text(tr("Ketuk untuk menambah"), fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        others.take(24).forEach { t -> ToolButton("#$t") { text = Shelf.formatTags(current + t) } }
                    }
                }
                if (current.size >= Shelf.MAX_TAGS) Text(tr("Maksimal %1\$s tag per buku.", Shelf.MAX_TAGS), color = TextSecondary, fontSize = 11.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(current) }) { Text(tr("Simpan")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}
