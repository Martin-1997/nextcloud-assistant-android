package com.zeitlerit.ncassistant.ui.share

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import com.zeitlerit.ncassistant.domain.SharedKind

/** Text and/or files shared into the app from another app ("Share → Nextcloud Assistant"). */
data class SharedContent(
    val text: String? = null,
    val files: List<Uri> = emptyList(),
    val mimeType: String? = null,
) {
    val kind: SharedKind get() = SharedKind.of(mimeType)

    fun toBundle(): Bundle =
        Bundle().apply {
            putString(KEY_TEXT, text)
            putParcelableArrayList(KEY_FILES, ArrayList(files))
            putString(KEY_MIME_TYPE, mimeType)
        }

    companion object {
        private const val KEY_TEXT = "text"
        private const val KEY_FILES = "files"
        private const val KEY_MIME_TYPE = "mime_type"

        fun fromBundle(bundle: Bundle): SharedContent =
            SharedContent(
                text = bundle.getString(KEY_TEXT),
                files = BundleCompat.getParcelableArrayList(bundle, KEY_FILES, Uri::class.java).orEmpty(),
                mimeType = bundle.getString(KEY_MIME_TYPE),
            )

        /**
         * Reads an ACTION_SEND / ACTION_SEND_MULTIPLE intent; null for any other
         * intent or one without usable content. The sender grants read access to
         * the files for as long as the receiving activity lives.
         */
        fun fromIntent(intent: Intent?): SharedContent? {
            val files =
                when (intent?.action) {
                    Intent.ACTION_SEND ->
                        listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                    Intent.ACTION_SEND_MULTIPLE ->
                        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                    else -> return null
                }
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
            if (files.isEmpty() && text == null) return null
            return SharedContent(text = text, files = files, mimeType = intent.type)
        }
    }
}
