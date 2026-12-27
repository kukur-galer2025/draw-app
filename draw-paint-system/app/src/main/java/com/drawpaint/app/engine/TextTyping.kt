package com.drawpaint.app.engine

/**
 * Aturan mengetik di kotak teks: daftar yang terbentuk sendiri, enter di butir kosong, hapus di awal butir. Menerima
 * perubahan apa adanya dari papan ketik dan menjawab teks yang seharusnya beserta letak kursornya.
 */
object TextTyping {
    class Typed(val body: RichText, val cursor: Int)

    private const val MARK = RichText.MARK

    /** [removed] huruf mulai [start] diganti [added]. [style] = gaya yang dipilih untuk huruf berikutnya, null = ikuti sekitarnya. */
    fun type(body: RichText, start: Int, removed: Int, added: String, style: CharStyle? = null): Typed {
        // Papan ketik sering mengirim ulang seluruh kata: yang dinilai hanya bagian yang benar-benar berubah.
        val old = body.text.substring(start, start + removed)
        val head = old.commonPrefixWith(added).length
        val tail = old.substring(head).commonSuffixWith(added.substring(head)).length
        val at = start + head
        val gone = old.substring(head, old.length - tail)
        val fresh = added.substring(head, added.length - tail)
        val cursor = start + added.length
        val index = body.paraAt(at)
        val para = body.paras[index]

        // Hapus tepat di awal butir: tandanya hilang dulu, barisnya tetap.
        if (fresh.isEmpty() && gone == "\n" && body.paras[index + 1].list != ListKind.NONE) return leave(body, at + 1)
        if (fresh.isEmpty() && gone == MARK.toString() && written(body, index).isEmpty()) return leave(body.splice(at, 1, ""), at)
        // Enter di butir kosong: keluar dari daftarnya, atau naik satu tingkat.
        if (fresh == "\n" && gone.isEmpty() && para.list != ListKind.NONE && written(body, index).isEmpty()) return leave(body, at, step = true)

        var next = body.splice(start, removed, added, style)
        var place = cursor
        if (fresh.endsWith(" ")) {
            val i = next.paraAt(cursor)
            val from = next.paraStart(i)
            val kind = if (next.paras[i].list != ListKind.NONE) null else starter(next.text.substring(from, cursor))
            if (kind != null) {
                next = next.splice(from, cursor - from, "").repara(from, from) { it.copy(list = kind) }
                place = from
            }
        }
        return marked(next, place)
    }

    /** Ketikan di awal baris yang memulai daftar. */
    fun starter(text: String): ListKind? = when (text) {
        "- ", "* ", "• " -> ListKind.BULLET
        "1. ", "1) " -> ListKind.NUMBER
        "[] ", "[ ] " -> ListKind.CHECK
        else -> null
    }

    /** Hapus di awal kotak teks: tidak ada huruf yang terhapus, tetapi butirnya kembali menjadi baris biasa. Null = bukan butir. */
    fun eraseAtStart(body: RichText): Typed? = if (body.paras[0] == Para()) null else marked(body.repara(0, 0) { Para() }, 0)

    /** Ubah paragraf yang tersentuh pilihan [start]..[end], dengan tanda bantu di baris kosong terakhir. */
    fun repara(body: RichText, start: Int, end: Int, change: (Para) -> Para): Typed = marked(body.repara(start, end, change), end)

    /** Isi paragraf ke-[index] tanpa tanda bantu. */
    fun written(body: RichText, index: Int) = body.text.substring(body.paraStart(index), body.paraEnd(index)).replace(MARK.toString(), "")

    private fun leave(body: RichText, at: Int, step: Boolean = false): Typed {
        val start = body.paraStart(body.paraAt(at))
        val out = body.repara(at, at) { if (step && it.level > 0) it.copy(level = it.level - 1) else it.copy(list = ListKind.NONE, level = 0) }
        val end = out.paraEnd(out.paraAt(at))
        // Baris kosong yang tidak lagi berupa butir tidak perlu tanda bantu.
        if (written(out, out.paraAt(at)).isEmpty() && end > start && out.paras[out.paraAt(at)] == Para()) return marked(out.splice(start, end - start, ""), start)
        return marked(out, at.coerceAtMost(out.length))
    }

    /**
     * Baris terakhir yang kosong tidak punya huruf untuk ditempeli tanda daftar atau perataannya, jadi diberi [RichText.MARK].
     */
    private fun marked(body: RichText, cursor: Int): Typed {
        val last = body.paras.lastIndex
        if (body.paras[last] == Para() || body.paraStart(last) < body.length) return Typed(body, cursor)
        val out = body.splice(body.length, 0, MARK.toString())
        return Typed(out, if (cursor == body.length) out.length else cursor)
    }
}
