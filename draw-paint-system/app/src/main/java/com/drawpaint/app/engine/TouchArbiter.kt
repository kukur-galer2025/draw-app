package com.drawpaint.app.engine

import com.drawpaint.app.tr
import kotlin.math.hypot
import kotlin.math.max

/** Siapa yang menulis di kanvas: pen, jari, atau keduanya. */
enum class InputMode(val label: String, val note: String) {
    AUTO(tr("Otomatis"), tr("Jari menulis sampai pena pertama kali dipakai. Setelah itu pena menulis dan jari menggeser halaman.")),
    PEN_NAVIGATE(tr("Pena menulis, jari menggeser"), tr("Telapak boleh menempel di layar. Satu jari menggeser, dua jari memperbesar.")),
    PEN_ONLY(tr("Pena saja"), tr("Semua sentuhan jari di kertas diabaikan. Geser halaman dengan alat Geser.")),
    PEN_FINGER(tr("Pena dan jari menulis"), tr("Jari ikut menulis. Dua jari menggeser dan memperbesar.")),
    FINGER(tr("Jari saja"), tr("Untuk perangkat tanpa pena. Penolakan telapak tidak aktif.")),
}

/**
 * Seberapa curiga aplikasi terhadap sentuhan di dekat pen. [guardMs] = lama sentuhan masih dicurigai setelah pen diangkat;
 * [palmMm] = lebar sentuhan yang dicurigai sebagai telapak bila perangkat melaporkan ukurannya.
 */
enum class PalmGuard(val label: String, val guardMs: Long, val palmMm: Float) {
    LIGHT(tr("Ringan"), 150L, Float.MAX_VALUE),
    NORMAL(tr("Normal"), 400L, 24f),
    STRONG(tr("Kuat"), 900L, 17f),
}

/**
 * Menentukan peran setiap sentuhan di kanvas: menulis, menggeser, atau diabaikan. Tidak menyentuh kelas Android supaya
 * semua urutan telapak dan pen bisa diuji. Koordinat dalam piksel layar, waktu dalam milidetik event.
 *
 * Aturannya:
 * - Pen selalu menang: goresan jari atau geseran yang sedang berjalan berhenti, dan sentuhan lain yang sedang menempel
 *   dianggap telapak sampai diangkat, termasuk setelah pen diangkat untuk pindah huruf.
 * - Telapak tidak pernah menghalangi pen: goresan berikutnya tetap jalan walau telapak masih menempel.
 * - Sentuhan di dekat pen yang baru saja dipakai (atau sedang melayang) dicurigai ([Contact.guarded]): baru menggeser
 *   setelah bergerak jauh, dan ketukannya tidak dihitung.
 */
class TouchArbiter {
    enum class Role { DRAW, NAVIGATE, IGNORED }

    class Contact(val key: Long, val pen: Boolean, val x: Float, val y: Float, val at: Long) {
        var role = Role.IGNORED
            internal set
        var guarded = false
            internal set
        /** Jarak terjauh dari titik sentuh pertama (piksel). */
        var reach = 0f
            internal set
    }

    var mode = InputMode.AUTO
    var guard = PalmGuard.NORMAL
    /** Pen pernah dipakai di perangkat ini; menentukan arti [InputMode.AUTO]. */
    var penSeen = false
    /** Piksel layar per milimeter. */
    var pxPerMm = 10f
    /** Alat Tangan atau mode baca: pen pun menggeser halaman. */
    var navigateOnly = false

    private val contacts = LinkedHashMap<Long, Contact>()
    private var drawing: Contact? = null
    private var penX = 0f
    private var penY = 0f
    private var penAt = NEVER
    private var hovering = false
    private var smallestMm = Float.MAX_VALUE

    val fingerDraws: Boolean
        get() = when (mode) {
            InputMode.AUTO -> !penSeen
            InputMode.PEN_FINGER, InputMode.FINGER -> true
            else -> false
        }

    val penDown: Boolean get() = contacts.values.any { it.pen }

    fun roleOf(key: Long): Role = contacts[key]?.role ?: Role.IGNORED

    fun contact(key: Long): Contact? = contacts[key]

    val navigators: List<Contact> get() = contacts.values.filter { it.role == Role.NAVIGATE }

    fun down(key: Long, pen: Boolean, x: Float, y: Float, majorMm: Float, now: Long): Role {
        val c = Contact(key, pen, x, y, now)
        contacts[key] = c
        c.role = when {
            pen -> penRole(c)
            else -> fingerRole(c, majorMm)
        }
        return c.role
    }

    private fun penRole(c: Contact): Role {
        penMoved(c.x, c.y, c.at)
        hovering = false
        if (drawing?.pen == true) return Role.IGNORED
        // Semua yang sudah menempel saat pen datang adalah telapak atau jari penyangga.
        for (o in contacts.values) if (o !== c) o.role = Role.IGNORED
        if (navigateOnly) { drawing = null; return Role.NAVIGATE }
        drawing = c
        return Role.DRAW
    }

    private fun fingerRole(c: Contact, majorMm: Float): Role {
        if (majorMm > 0f) smallestMm = minOf(smallestMm, majorMm)
        if (penDown) return Role.IGNORED
        if (mode == InputMode.PEN_ONLY && !navigateOnly) return Role.IGNORED
        if (mode != InputMode.FINGER) {
            val near = hypot(c.x - penX, c.y - penY) < REACH_MM * pxPerMm
            val recent = near && penAt != NEVER && (hovering || c.at - penAt < guard.guardMs)
            // Ukuran sentuhan hanya dipercaya bila perangkat pernah melaporkan sentuhan yang jelas lebih kecil.
            val wide = majorMm >= guard.palmMm && smallestMm < guard.palmMm * 0.6f
            c.guarded = recent || wide
        }
        if (navigateOnly || !fingerDraws) return Role.NAVIGATE
        val current = drawing
        if (current != null) {
            // Jari kedua yang datang cepat = cubit. Yang datang saat goresan sudah jalan = telapak penulis.
            if (c.at - current.at > LATE_MS && current.reach > LATE_MM * pxPerMm) return Role.IGNORED
            current.role = Role.NAVIGATE
            drawing = null
            return Role.NAVIGATE
        }
        if (navigators.any { it !== c }) return Role.NAVIGATE
        if (c.guarded) return Role.IGNORED
        drawing = c
        return Role.DRAW
    }

    fun move(key: Long, x: Float, y: Float, now: Long) {
        val c = contacts[key] ?: return
        c.reach = maxOf(c.reach, hypot(x - c.x, y - c.y))
        if (c.pen) penMoved(x, y, now)
    }

    /** Kontak diangkat atau dibatalkan. Mengembalikan peran terakhirnya. */
    fun up(key: Long, now: Long): Role {
        val c = contacts.remove(key) ?: return Role.IGNORED
        if (drawing === c) drawing = null
        if (c.pen) penAt = now
        return c.role
    }

    fun hover(x: Float, y: Float, now: Long, inside: Boolean) {
        hovering = inside
        penMoved(x, y, now)
    }

    /** Buang semua kontak milik satu perangkat masukan (aliran sentuhnya dibatalkan atau dimulai dari awal). */
    fun drop(belongs: (Long) -> Boolean) {
        val gone = contacts.values.filter { belongs(it.key) }
        for (c in gone) { contacts.remove(c.key); if (drawing === c) drawing = null }
    }

    /**
     * Seberapa jauh (dp) sentuhan harus bergerak sebelum halaman ikut bergeser. Jari yang sengaja menggeser langsung
     * bergerak; yang diam dulu, atau yang dicurigai, harus bergerak lebih jauh.
     */
    fun slopDp(moving: List<Contact>, startedAt: Long, now: Long) =
        if (moving.any { it.guarded } || now - startedAt > REST_MS) GUARD_DP else SLOP_DP

    /**
     * Pen mendarat (atau sistem membatalkan sentuhan) selagi halaman digeser. True bila geseran itu ulah telapak yang sedang
     * mengatur posisi, jadi halamannya dikembalikan. Geseran yang cepat dan jauh, atau sudah lama, dianggap disengaja.
     * [travelMm] = jarak yang ditempuh di layar, [movedAt] = saat halaman mulai bergerak.
     */
    fun undoesGesture(moving: List<Contact>, startedAt: Long, movedAt: Long, travelMm: Float, now: Long): Boolean {
        val age = now - movedAt
        if (age > ROLLBACK_MS) return false
        return moving.any { it.guarded } || movedAt - startedAt > REST_MS ||
            travelMm < SHORT_MM || travelMm / max(1L, age) * 1000f < SLOW_MM_PER_S
    }

    /** Ketukan jari hanya sah bila tidak ada telapak yang sedang menempel dan tidak ada yang dicurigai. */
    fun tapAllowed(tapped: List<Contact>) = tapped.none { it.guarded } && contacts.values.none { it.role == Role.IGNORED }

    private fun penMoved(x: Float, y: Float, now: Long) { penX = x; penY = y; penAt = now }

    companion object {
        /** Nomor pointer hanya unik per perangkat masukan; pen dan jari sering berasal dari dua perangkat. */
        fun key(device: Int, pointer: Int) = (device.toLong() shl 16) or pointer.toLong()
        fun deviceOf(key: Long) = (key shr 16).toInt()
        fun pointerOf(key: Long) = (key and 0xFFFF).toInt()

        private const val NEVER = Long.MIN_VALUE / 4
        /** Telapak yang menyangga pen selalu lebih dekat dari ini. */
        private const val REACH_MM = 110f
        private const val LATE_MS = 250L
        private const val LATE_MM = 4f
        private const val ROLLBACK_MS = 1500L
        private const val SLOP_DP = 8f
        private const val GUARD_DP = 30f
        private const val REST_MS = 350L
        private const val SHORT_MM = 10f
        private const val SLOW_MM_PER_S = 45f
    }
}
