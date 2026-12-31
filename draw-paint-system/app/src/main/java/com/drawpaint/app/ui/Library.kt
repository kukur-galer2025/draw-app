package com.drawpaint.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import com.drawpaint.app.ClassReminders
import com.drawpaint.app.R
import com.drawpaint.app.data.AppSettings
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.BoardTemplate
import com.drawpaint.app.data.BookBoard
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.ArtworkSummary
import com.drawpaint.app.data.Backup
import com.drawpaint.app.data.BookLock
import com.drawpaint.app.data.FolderNode
import com.drawpaint.app.data.FolderStore
import com.drawpaint.app.data.Folders
import com.drawpaint.app.data.LastPage
import com.drawpaint.app.data.LayeredImport
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.SampleBook
import com.drawpaint.app.data.Shelf
import com.drawpaint.app.data.ShelfFilter
import com.drawpaint.app.data.ShelfSort
import com.drawpaint.app.data.Trash
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.ShelfSync
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.tr
import com.drawpaint.app.trMany
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.drawpaint.app.I18n
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Tempat di perpustakaan: menentukan isi panel utama. */
sealed interface Place {
    data object Home : Place
    data object All : Place
    data object Recent : Place
    data object Favorites : Place
    data object Books : Place
    data object Boards : Place
    data object Documents : Place
    data object Sketches : Place
    data object Templates : Place
    /** Kotak centang dari semua buku. */
    data object Tasks : Place
    data class Folder(val path: String) : Place
    data class Tag(val name: String) : Place
    data object Trash : Place
    data object Settings : Place
    /** Daftar folder, tag, dan sisanya di HP (isi panel samping sebagai halaman). */
    data object Browse : Place

    val title: String get() = when (this) {
        Home -> tr("Beranda")
        All -> tr("Semua catatan")
        Recent -> tr("Terbaru")
        Favorites -> trMany("Favorit")
        Books -> trMany("Buku catatan")
        Boards -> trMany("Papan tulis")
        Documents -> tr("Dokumen PDF")
        Sketches -> trMany("Sketsa")
        Templates -> trMany("Template")
        Tasks -> trMany("Tugas")
        is Folder -> Folders.name(path)
        is Tag -> "#$name"
        Trash -> tr("Sampah")
        Settings -> tr("Pengaturan")
        Browse -> tr("Jelajah")
    }

    val icon: String get() = when (this) {
        Home -> "home"; All -> "notes"; Recent -> "clock"; Favorites -> "star"; Books -> "book"; Boards -> "whiteboard"; Documents -> "pdf"
        Sketches -> "sketchbook"; Templates -> "template"; Tasks -> "tasks"; is Folder -> "folder"; is Tag -> "tag"; Trash -> "delete"
        Settings -> "settings"; Browse -> "sidebar"
    }

    /** Saringan buku untuk tempat ini; null = bukan daftar buku. */
    val filter: ShelfFilter? get() = when (this) {
        All -> ShelfFilter.All; Favorites -> ShelfFilter.Favorites; Books -> ShelfFilter.Books; Boards -> ShelfFilter.Boards; Documents -> ShelfFilter.Documents
        is Folder -> ShelfFilter.Folder(path); is Tag -> ShelfFilter.Tag(name)
        else -> null
    }
}

/** Isi perpustakaan hasil baca dari penyimpanan. */
data class LibraryData(
    val books: List<Notebook> = emptyList(),
    val sketches: List<ArtworkSummary> = emptyList(),
    /** Folder buatan pengguna (termasuk yang kosong); yang berisi buku terbaca dari bukunya. */
    val made: List<String> = emptyList(),
    val links: Map<String, CloudLink> = emptyMap(),
    val lastPages: Map<String, LastPage> = emptyMap(),
) {
    val folders: List<FolderNode> by lazy { Folders.tree(made, books) }
    val folderPaths: List<String> by lazy { folders.map { it.path } }
    val tags: List<Pair<String, Int>> by lazy { Shelf.tags(books) }

    /** Kapan terakhir dibuka atau diubah. */
    fun touched(nb: Notebook) = maxOf(nb.updatedAt, lastPages[nb.id]?.at ?: 0L)

    /** Buku yang terakhir dibuka, untuk "Lanjutkan menulis". */
    val current: Notebook? by lazy { LastPage.latest(books, lastPages) }
}

/** Keadaan perpustakaan. Bertahan selama aplikasi berjalan, juga saat sebuah buku sedang dibuka. */
@Stable
class LibraryState(private val settings: AppSettings) {
    var place by mutableStateOf<Place>(Place.Home)
        private set
    private val trail = ArrayDeque<Place>()
    var query by mutableStateOf("")
    var list by mutableStateOf(settings.shelfList)
        private set
    var sort by mutableStateOf(settings.shelfSort)
        private set
    var sidebar by mutableStateOf(settings.sidebarOpen)
        private set
    /** Folder yang ditutup di pohon panel samping. */
    var closed by mutableStateOf(emptySet<String>())
    /** Item yang dipilih ("b:<id>" buku, "s:<id>" sketsa); null = tidak sedang memilih. */
    var picked by mutableStateOf<Set<String>?>(null)
    /** Naik setiap kali pengguna memilih tujuan, juga tujuan yang sama. */
    var visits by mutableIntStateOf(0)
        private set
    /** Folder yang sedang dibuka: tempat semua yang baru disimpan. "" = di luar folder. */
    val folder get() = (place as? Place.Folder)?.path.orEmpty()
    val canGoBack get() = picked != null || query.isNotEmpty() || place != Place.Home

    private val grids = HashMap<Place, LazyGridState>()
    /** Posisi gulir tiap tempat; kembali dari sebuah buku tidak melompat ke atas. */
    fun grid(p: Place) = grids.getOrPut(p) { LazyGridState() }

    fun go(to: Place) {
        query = ""; picked = null; visits++
        if (to == place) return
        grids.remove(to)
        if (to == Place.Home) trail.clear() else { trail.addLast(place); if (trail.size > 20) trail.removeFirst() }
        place = to
    }

    /** Tombol kembali; false = sudah di Beranda. */
    fun back(): Boolean {
        when {
            picked != null -> picked = null
            query.isNotEmpty() -> query = ""
            place == Place.Home -> return false
            else -> place = trail.removeLastOrNull() ?: Place.Home
        }
        return true
    }

    fun showList(v: Boolean) { list = v; settings.shelfList = v }
    fun sortBy(v: ShelfSort) { sort = v; settings.shelfSort = v }
    fun openSidebar(v: Boolean) { sidebar = v; settings.sidebarOpen = v }
    fun toggle(key: String) { val p = picked ?: emptySet(); picked = if (key in p) p - key else p + key }

    /** Folder [from] menjadi [to] ("" = hilang): layar yang sedang menampilkannya ikut pindah. */
    fun folderMoved(from: String, to: String) {
        fun map(p: Place): Place = if (p is Place.Folder && Folders.isUnder(p.path, from)) Folders.moved(p.path, from, to).let { if (it.isEmpty()) Place.All else Place.Folder(it) } else p
        place = map(place)
        for (i in trail.indices) trail[i] = map(trail[i])
        closed = closed.map { Folders.moved(it, from, to) }.toSet()
    }
}

/** Hal yang ditangani di luar perpustakaan (membuka buku, akun, cloud). */
class LibraryActions(
    /** [page] null = halaman terakhir yang dibuka. */
    val openBook: (book: Notebook, page: Int?) -> Unit,
    val openSketch: (id: String, image: Uri?) -> Unit,
    /** Buka sketsa langsung di lembar ekspornya: hanya kanvas yang menghitung semua jenis layernya. */
    val exportSketch: (id: String) -> Unit,
    /** PDF, PowerPoint, atau Word menjadi buku catatan; nama null = nama filenya, folder "" = di luar folder. */
    val importDoc: (uri: Uri, name: String?, folder: String) -> Unit,
    val quickNote: () -> Unit,
    val account: () -> Unit,
    val join: () -> Unit,
    /** Cari di isi halaman (tulisan tangan, teks PDF). */
    val searchInside: (String) -> Unit,
    val alerts: () -> Unit,
    val share: (Notebook) -> Unit,
    val openPlace: (NoteRequest.Place) -> Unit,
)

/** Data dan semua tindakan perpustakaan. Pekerjaan berkas berjalan di latar belakang; hasilnya disampaikan lewat [toast]. */
@Stable
class Library(
    val context: Context, val scope: CoroutineScope, val store: ArtworkStore, val notebooks: NotebookStore,
    val settings: AppSettings, val cloud: Cloud, val state: LibraryState, val actions: LibraryActions,
) {
    private val folderStore = FolderStore(store)

    /** null = belum selesai dibaca. */
    var data by mutableStateOf<LibraryData?>(null)
        private set
    var version by mutableIntStateOf(0)
        private set
    /** Pekerjaan yang membuat pengguna harus menunggu. */
    var busy by mutableStateOf<String?>(null)
        private set

    fun refresh() { version++ }

    suspend fun load() {
        data = withContext(Dispatchers.IO) {
            val books = notebooks.list()
            LibraryData(books, store.list(), folderStore.list(), books.mapNotNull { nb -> CloudLink.load(store, nb.id)?.let { nb.id to it } }.toMap(), settings.lastPages)
        }
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    private fun failed(e: Throwable) = toast(tr("Gagal: %1\$s", reasonOf(e)))

    private fun <T> io(message: String? = null, done: (T) -> Unit = {}, block: suspend () -> T) {
        if (message != null) busy = message
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { block() } }
            if (message != null) busy = null
            refresh()
            r.onSuccess(done).onFailure(::failed)
        }
    }

    private val signedIn get() = cloud.account.user.value != null

    /** Rak ikut ke perangkat lain di akun yang sama. Gagal (offline) tidak apa: dikirim saat sinkron berikutnya. */
    private fun push(ids: List<String>) {
        if (!signedIn || ids.isEmpty()) return
        scope.launch(Dispatchers.IO) { ids.forEach { runCatching { ShelfSync.pushShelf(cloud, store, notebooks, it) } } }
    }

    // ---------------------------------------------------------------- rak

    fun shelf(books: List<Notebook>, change: (Notebook) -> Notebook) = io(done = { push(books.map { it.id }) }) {
        books.forEach { notebooks.updateShelf(it, change) }
    }

    fun favorite(books: List<Notebook>) { val on = books.any { !it.favorite }; shelf(books) { it.copy(favorite = on) } }

    fun moveTo(books: List<Notebook>, folder: String) {
        val path = Folders.existing(data?.folderPaths.orEmpty(), Folders.normalize(folder)) ?: Folders.normalize(folder)
        shelf(books) { it.copy(folder = path) }
        toast(if (path.isEmpty()) tr("Dikeluarkan dari folder") else tr("Dipindah ke \"%1\$s\"", Folders.name(path)))
    }

    fun local(nb: Notebook, change: (Notebook) -> Notebook, done: () -> Unit = {}) = io(done = { _: Notebook -> done() }) { notebooks.updateLocal(nb, change) }

    fun toggleLock(nb: Notebook) {
        if (nb.locked) BookLock.authenticate(context, tr("Buka kunci \"%1\$s\"", nb.name)) { ok ->
            if (ok) local(nb, { it.copy(locked = false) }) { toast(tr("Kunci buku dibuka")) }
        } else if (!BookLock.available(context)) {
            toast(tr("Atur dulu kunci layar perangkat (PIN, pola, sandi, atau sidik jari) di Pengaturan, lalu coba lagi"))
        } else local(nb, { it.copy(locked = true) }) { toast(tr("Buku dikunci. Membukanya perlu sidik jari atau kunci layar.")) }
    }

    fun rename(nb: Notebook, name: String) {
        io(done = { _: Notebook -> push(listOf(nb.id)) }) { notebooks.rename(nb, name) }
        val link = data?.links?.get(nb.id)
        if (link != null && link.role.canEdit) scope.launch {
            runCatching { cloud.renameRemote(link.remoteId, name) }.onFailure { toast(tr("Judul di cloud belum diubah: %1\$s", cloudError(it))) }
        }
    }

    fun duplicate(nb: Notebook) = io(tr("Menggandakan…"), done = { copy: Notebook -> toast(tr("\"%1\$s\" dibuat", copy.name)) }) {
        notebooks.duplicate(notebooks.load(nb.id), tr("%1\$s (salinan)", nb.name).take(60))
    }

    fun create(name: String, paper: PaperSpec, template: String, cover: String, folder: String, start: BoardTemplate? = null) = io(tr("Menyiapkan buku…"), { nb: Notebook -> actions.openBook(nb, 0) }) {
        notebooks.create(name, paper, template, start?.plan()).copy(cover = cover, folder = folder, shelfUpdatedAt = System.currentTimeMillis()).also { notebooks.save(it) }
    }

    /** Salinan [nb] sebagai papan tulis; bukunya sendiri tidak berubah. */
    fun toBoard(nb: Notebook) {
        busy = tr("Menyusun halaman…")
        io(tr("Menyusun halaman…"), { made: Notebook -> actions.openBook(made, 0) }) {
            val book = notebooks.load(nb.id)
            val name = tr("%1\$s (papan)", book.name.take(50))
            BookBoard.make(store, notebooks, book, name) { n -> busy = tr("Menyusun halaman %1\$s dari %2\$s…", n, book.pages.size) }
                .copy(cover = Covers.auto(name).code(), shelfUpdatedAt = System.currentTimeMillis()).also { notebooks.save(it) }
        }
    }

    fun sample() = io(tr("Menyiapkan buku…"), { nb: Notebook -> actions.openBook(nb, 0) }) { SampleBook.create(store, notebooks, context.getString(R.string.sample_book_name)) }

    /** Pindahkan ke Sampah. [alsoRemote] = hapus juga di cloud, jadi hilang di semua perangkat dan anggota. */
    fun delete(books: List<Notebook>, sketches: List<ArtworkSummary> = emptyList(), alsoRemote: Boolean = false) {
        scope.launch {
            var gone = 0
            for (nb in books) {
                val link = data?.links?.get(nb.id)
                if (link != null) {
                    if (alsoRemote && link.role == CloudRole.OWNER) {
                        val e = runCatching { cloud.deleteRemote(link.remoteId) }.exceptionOrNull()
                        if (e != null) { toast(tr("Gagal menghapus di cloud: %1\$s", cloudError(e))); continue }
                    }
                    // Jangan diunduh lagi oleh sinkron otomatis.
                    cloud.account.ignored = cloud.account.ignored + link.remoteId
                }
                withContext(Dispatchers.IO) { runCatching { notebooks.delete(nb, remoteDeleted = alsoRemote && link?.role == CloudRole.OWNER) } }.onSuccess { gone++ }.onFailure(::failed)
            }
            for (s in sketches) withContext(Dispatchers.IO) { runCatching { Trash(store).putArtwork(s.id, s.name) } }.onSuccess { gone++ }.onFailure(::failed)
            refresh()
            val name = (books.map { it.name } + sketches.map { it.name }).singleOrNull()
            if (gone > 0) toast(if (name != null) tr("\"%1\$s\" dipindah ke Sampah", name) else tr("%1\$s item dipindah ke Sampah", gone))
        }
    }

    // ---------------------------------------------------------------- folder

    fun newFolder(path: String) {
        val clean = Folders.normalize(path)
        if (clean.isEmpty()) return
        if (Folders.existing(data?.folderPaths.orEmpty(), clean) != null) { toast(tr("Folder \"%1\$s\" sudah ada", Folders.name(clean))); return }
        io<Unit> { folderStore.add(clean) }
    }

    fun moveFolder(from: String, to: String) {
        val clean = Folders.normalize(to)
        if (clean == from) return
        if (!Folders.canMove(data?.folderPaths.orEmpty(), from, clean)) { toast(tr("Folder tidak bisa dipindah ke sana")); return }
        io(done = { ids: List<String> -> state.folderMoved(from, clean); push(ids) }) { folderStore.move(notebooks, from, clean) }
    }

    fun deleteFolder(path: String) = io(done = { ids: List<String> -> state.folderMoved(path, Folders.parent(path)); push(ids); toast(tr("Folder dihapus. Isinya tetap ada.")) }) {
        folderStore.dissolve(notebooks, path)
    }

    // ---------------------------------------------------------------- sketsa

    fun newSketch(name: String, w: Int, h: Int) = io(done = { id: String -> actions.openSketch(id, null) }) { store.create(name, w, h) }
    fun sketchFromImage(uri: Uri) = io(done = { id: String? -> if (id != null) actions.openSketch(id, uri) else toast(tr("Gambar tidak bisa dibuka")) }) { createFromImage(context, store, uri) }
    fun rename(s: ArtworkSummary, name: String) = io<Unit> { store.rename(s.id, name) }
    fun duplicate(s: ArtworkSummary) = io<String> { store.duplicate(s.id) }

    /** FL-05, FL-06: PSD atau ORA menjadi sketsa berlayer. */
    fun openLayered(uri: Uri) = io(tr("Membuka file berlayer…"), { (id, n): Pair<String, Int> -> toast(tr("%1\$s layer diimpor", n)); actions.openSketch(id, null) }) {
        LayeredImport.sketch(context, store, uri, MAX_CANVAS)
    }

    /** Dokumen menjadi buku baru; buku atau cadangan Prima-Notes dibuka apa adanya. */
    fun importAny(uri: Uri) {
        val folder = state.folder
        scope.launch { if (withContext(Dispatchers.IO) { Backup.isBackup(context, uri) }) restoreBackup(uri) else actions.importDoc(uri, null, folder) }
    }

    /** Jalankan [then] setelah pemiliknya membuka kunci buku ini, atau langsung bila bukunya tidak dikunci. */
    fun unlocked(nb: Notebook, then: () -> Unit) {
        if (!nb.locked) then() else BookLock.authenticate(context, tr("Buka kunci \"%1\$s\"", nb.name)) { ok -> if (ok) then() }
    }

    /** FL-08: pulihkan dari berkas cadangan. */
    fun restoreBackup(uri: Uri) = io(tr("Memulihkan cadangan…"), { n: Int -> toast(tr("%1\$s item dipulihkan", n)) }) {
        context.contentResolver.openInputStream(uri)!!.use { Backup.restore(store, it) }
    }

    // ---------------------------------------------------------------- jadwal & tanggal penting

    val notificationsBlocked get() = Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    fun reschedule() { scope.launch(Dispatchers.IO) { runCatching { ClassReminders.rescheduleAll(context) } } }
}

// ---------------------------------------------------------------- gambar mini

/** Gambar mini halaman dan sketsa; yang sudah pernah tampil langsung muncul tanpa berkedip saat digulir. */
internal object Thumbs {
    private class Kept(val stamp: Long, val bitmap: Bitmap)

    private val cache = object : LruCache<String, Kept>((Runtime.getRuntime().maxMemory() / 1024 / 12).toInt()) {
        override fun sizeOf(key: String, value: Kept) = value.bitmap.byteCount / 1024
    }

    fun cached(key: String): Bitmap? = cache.get(key)?.bitmap
    fun keep(key: String, b: Bitmap) { cache.put(key, Kept(0, b)) }

    /** Isi [file] dengan sisi terpanjang sekitar [side] piksel, dibaca ulang hanya kalau berkasnya berubah. Memblokir. */
    fun load(file: File, side: Int = 480): Bitmap? {
        val stamp = file.lastModified()
        cache.get(file.path)?.let { if (it.stamp == stamp) return it.bitmap }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= side) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        // Tampil lebih kecil dari ukurannya; tanpa ini garis tipisnya putus-putus.
        bmp.setHasMipMap(true)
        cache.put(file.path, Kept(stamp, bmp))
        return bmp
    }
}

/** Isi [file]; diperiksa lagi setiap [version] berubah, dan gambar lama tetap tampil sampai yang baru siap. */
@Composable
internal fun rememberThumb(file: File?, version: Long): ImageBitmap? {
    var bmp by remember(file) { mutableStateOf(file?.let { Thumbs.cached(it.path) }) }
    LaunchedEffect(file, version) { bmp = file?.let { withContext(Dispatchers.IO) { runCatching { Thumbs.load(it) }.getOrNull() } } }
    return remember(bmp) { bmp?.asImageBitmap() }
}

/** Gambar mini halaman [page] sebuah buku. */
@Composable
internal fun rememberPageThumb(store: ArtworkStore, nb: Notebook, page: String?): ImageBitmap? =
    rememberThumb(if (nb.locked) null else page?.let { File(store.dir(it), "thumb.png") }, nb.updatedAt)

// ---------------------------------------------------------------- waktu

/** "Baru saja", "12 menit lalu", "3 jam lalu", "Kemarin", "4 hari lalu", "12 Des", "12 Des 2025". */
internal fun ago(time: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val then = Instant.ofEpochMilli(time).atZone(zone); val here = Instant.ofEpochMilli(now).atZone(zone)
    val minutes = (now - time) / 60_000
    val days = ChronoUnit.DAYS.between(then.toLocalDate(), here.toLocalDate())
    return when {
        minutes < 1 -> tr("Baru saja")
        minutes < 60 -> tr("%1\$s menit lalu", minutes)
        days <= 0 -> tr("%1\$s jam lalu", minutes / 60)
        days == 1L -> tr("Kemarin")
        days < 7 -> tr("%1\$s hari lalu", days)
        else -> then.format(DateTimeFormatter.ofPattern(if (then.year == here.year) "d MMM" else "d MMM yyyy", I18n.locale))
    }
}
