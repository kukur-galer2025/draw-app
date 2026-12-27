package com.drawpaint.app.data.cloud

import com.drawpaint.app.tr

/**
 * Alasan server menolak permintaan, sebagai kalimat untuk pengguna dalam bahasa aplikasinya. Pesan bawaan kerangkanya
 * berbahasa Inggris dan teknis, jadi tidak pernah ditampilkan apa adanya.
 */
internal object ServerWords {
    /** [said] = pesan dari server; kosong bila yang menjawab bukan aplikasinya (mis. nginx). */
    fun of(status: Int, said: String): String = when {
        said in SENTENCES -> tr(said)
        status == 413 -> tr("Berkasnya terlalu besar untuk server.")
        status == 503 -> tr("Server sedang diperbarui. Coba lagi sebentar lagi.")
        status >= 500 -> tr("Server sedang bermasalah. Coba lagi nanti.")
        said.isEmpty() -> tr("Server menjawab %1\$s", status)
        FRAMEWORK.any { said.startsWith(it) } -> tr("Server menolak permintaan ini.")
        else -> said
    }

    private val FRAMEWORK = listOf("The ", "No query results", "This action", "Unauthenticated", "Too Many", "Server Error", "Validation")

    /** Kalimat yang ditulis server untuk pengguna; dicatat di sini supaya punya terjemahan. */
    val SENTENCES = setOf(
        "AI menolak memproses isi halaman ini.",
        "AI sedang ramai. Coba lagi sebentar lagi.",
        "Alamat emailnya belum benar.",
        "Batas jumlah buku tercapai.",
        "Batas jumlah halaman tercapai.",
        "Batas jumlah komentar di buku ini tercapai.",
        "Batas jumlah template tercapai.",
        "Buku ini sudah mencapai batas anggota.",
        "Buku ini sudah tidak ada.",
        "Email atau kata sandinya salah.",
        "Email belum diisi.",
        "Email ini sudah punya akun. Masuk saja, atau pakai email lain.",
        "Email ini sudah punya akun. Masukkan kata sandinya sekali untuk menghubungkannya dengan Google.",
        "Email ini sudah terhubung ke akun Google lain. Masuk dengan kata sandi.",
        "Fitur AI belum aktif di server ini.",
        "Fitur AI sedang tidak bisa dipakai di server ini.",
        "Google sedang tidak bisa dihubungi. Coba lagi sebentar lagi.",
        "Google tidak mengenali permintaan masuk ini. Coba lagi.",
        "Impor PowerPoint dan Word belum aktif di server ini.",
        "Itu bukan akun Google yang dipakai untuk akun ini.",
        "Jatah AI-mu untuk hari ini sudah habis. Coba lagi besok.",
        "Jawaban AI tidak lengkap. Coba lagi dengan halaman yang lebih sedikit.",
        "Kata sandi baru harus berbeda dari yang sekarang.",
        "Kata sandi baru minimal 8 karakter.",
        "Kata sandi belum diisi.",
        "Kata sandi minimal 8 karakter.",
        "Kata sandi sekarang salah.",
        "Kata sandinya belum cocok.",
        "Kata yang dicari terlalu pendek.",
        "Kuota AI gratis untuk hari ini sudah habis. Coba lagi besok.",
        "Link undangan sudah dicabut.",
        "Link undangan sudah kedaluwarsa.",
        "Link undangan sudah mencapai batas pemakaian.",
        "Masuk dengan Google belum aktif di server ini.",
        "Nama belum diisi.",
        "Nama paling panjang 80 huruf.",
        "Pemilik tidak bisa keluar. Serahkan kepemilikan dulu atau hapus bukunya.",
        "Terlalu banyak link undangan aktif. Cabut yang lama dulu.",
        "Undangan tidak ditemukan.",
    )
}
