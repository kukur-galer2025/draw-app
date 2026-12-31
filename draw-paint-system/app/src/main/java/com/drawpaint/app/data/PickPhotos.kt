package com.drawpaint.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts

/** Pilih sampai [max] foto sekaligus. Hasilnya urut sesuai ketukan bila Android-nya bisa; selebihnya lihat [inOrder]. */
class PickPhotos(max: Int) : ActivityResultContracts.PickMultipleVisualMedia(max) {
    override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
        super.createIntent(context, input).apply { if (keepsOrder) putExtra(MediaStore.EXTRA_PICK_IMAGES_IN_ORDER, true) }

    companion object {
        private val keepsOrder: Boolean
            get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM ||
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 12

        /** Tanpa urutan ketukan, Android mengembalikan fotonya acak: urutkan dari yang paling lama diambil. Memblokir. */
        fun inOrder(context: Context, uris: List<Uri>): List<Uri> {
            if (keepsOrder || uris.size < 2) return uris
            // Yang diambil di detik yang sama (kiriman sekaligus, foto beruntun): nomor berkasnya yang menentukan.
            return byAge(uris.sortedBy { it.lastPathSegment?.toLongOrNull() ?: Long.MAX_VALUE }.map { uri ->
                uri to runCatching {
                    context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)
                        ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
                }.getOrNull()
            })
        }

        /** Yang waktunya tidak diketahui di belakang, dengan urutan semula. */
        internal fun <T> byAge(list: List<Pair<T, Long?>>): List<T> = list.sortedBy { it.second ?: Long.MAX_VALUE }.map { it.first }
    }
}
