package eu.teele.neugesplitter

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Size
import androidx.core.content.FileProvider
import eu.teele.neugesplitter.domain.comment.Attachment
import eu.teele.neugesplitter.domain.value.AttachmentName
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.sync.AttachmentFiles
import eu.teele.neugesplitter.work.Syncing
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Attaching files to comments and showing them (EN-11): a file is kept on the device as it is
 * attached, with a preview where one is cheap to make, and fetched from the backend when opened.
 */
class Attachments(
    private val context: Context,
    private val files: AttachmentFiles,
    /** An attachment held or fetched, no larger than the limit, as [Syncing.attachment] has it. */
    private val fetch: suspend (GroupId, AttachmentName, Long) -> File?,
) {

    /**
     * Keeps the file at [uri] for group [group], with a preview if it is an image or its provider
     * has a thumbnail. Neither goes up before [unsend].
     *
     * @throws IOException if it could not be read.
     */
    suspend fun attach(group: GroupId, uri: Uri): Attachment =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val held = files.of(group)
            val type = resolver.getType(uri) ?: GENERIC
            val kept =
                held.keep(unsend = false) { out ->
                    val input = resolver.openInputStream(uri) ?: throw IOException("no $uri")
                    input.use { it.copyTo(out) }
                }
            val preview =
                if (type in SHOWN && kept.size <= PREVIEW) kept.name
                else {
                    previewed(resolver, uri, type, held.file(kept.name)!!)?.let { bytes ->
                        held.keep(unsend = false) { it.write(bytes) }.name
                    }
                }
            Attachment(kept.name, displayName(resolver, uri), type, kept.size, preview)
        }

    /** Marks [attachments] and their previews to go up, before the event naming them is written. */
    fun unsend(group: GroupId, attachments: List<Attachment>) {
        val held = files.of(group)
        for (attachment in attachments) {
            held.unsend(attachment.name)
            attachment.preview?.let(held::unsend)
        }
    }

    /** [attachment]'s preview, or null if it has none, it is too large or it does not decode. */
    suspend fun preview(group: GroupId, attachment: Attachment): Bitmap? {
        val name = attachment.preview ?: return null
        val file = file(group, name, PREVIEW) ?: return null
        return withContext(Dispatchers.Default) { decoded(file, PREVIEW_SIDE, PREVIEW_PIXELS) }
    }

    /**
     * [attachment] itself, no larger than it says; null if it is not held and cannot be fetched.
     */
    suspend fun file(group: GroupId, attachment: Attachment): File? =
        file(group, attachment.name, attachment.size)

    /** [file] as an image no larger than [side] on its longer side, if it decodes as one. */
    suspend fun image(file: File, side: Int): Bitmap? =
        withContext(Dispatchers.Default) { decoded(file, side, SHOWN_PIXELS) }

    /** Where another app reads [file] as [attachment] from, for as long as it is granted. */
    fun uri(file: File, attachment: Attachment): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.attachments", file)
            .buildUpon()
            .appendQueryParameter(AttachmentProvider.NAME, attachment.file)
            .appendQueryParameter(AttachmentProvider.TYPE, attachment.type)
            .build()

    /** What is held as [name], or else fetched no larger than [limit]; null if neither can be. */
    suspend fun file(group: GroupId, name: AttachmentName, limit: Long): File? =
        try {
            files.of(group).file(name) ?: fetch(group, name, limit)
        } catch (_: Exception) {
            // Malformed or unreachable alike: there is nothing to show.
            null
        }

    private fun previewed(
        resolver: ContentResolver,
        uri: Uri,
        type: String,
        file: File,
    ): ByteArray? {
        val bitmap =
            try {
                if (type.startsWith("image/")) decoded(file, PREVIEW_SIDE, MADE_PIXELS)
                else resolver.loadThumbnail(uri, Size(PREVIEW_SIDE, PREVIEW_SIDE), null)
            } catch (_: Exception) {
                null
            } ?: return null
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, bytes)
        bitmap.recycle()
        return bytes.toByteArray().takeIf { it.size <= PREVIEW }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment ?: ""

    companion object {
        /** The most a preview may be, beyond which a receiver ignores it (format-spec 9). */
        const val PREVIEW: Long = 200L * 1024

        private const val GENERIC = "application/octet-stream"
        private const val PREVIEW_SIDE = 640
        private const val QUALITY = 80

        /** What a small image is its own preview as, being what every receiver decodes. */
        private val SHOWN = setOf("image/jpeg", "image/png", "image/webp", "image/gif")

        /** Beyond these many pixels, an image gets no preview made, so as not to take long. */
        private const val MADE_PIXELS = 100_000_000L

        /** A preview this large is none a sender made in good faith. */
        private const val PREVIEW_PIXELS = 4_000_000L

        private const val SHOWN_PIXELS = 250_000_000L

        /**
         * [file] decoded to no more than [side] on its longer side, unless it has over [pixels].
         */
        private fun decoded(file: File, side: Int, pixels: Long): Bitmap? =
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    val width = info.size.width
                    val height = info.size.height
                    if (width.toLong() * height > pixels) throw IOException("too many pixels")
                    val scale = side.toDouble() / maxOf(width, height)
                    if (scale < 1) {
                        decoder.setTargetSize(
                            maxOf(1, (width * scale).toInt()),
                            maxOf(1, (height * scale).toInt()),
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } catch (_: Exception) {
                null
            }
    }
}

/**
 * Hands held attachments to other apps, under the name and type they were attached with rather than
 * the hash they are kept as.
 */
class AttachmentProvider : FileProvider() {

    override fun getType(uri: Uri): String? = uri.getQueryParameter(TYPE) ?: super.getType(uri)

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = super.query(uri, projection, selection, selectionArgs, sortOrder)
        val name = uri.getQueryParameter(NAME) ?: return cursor
        return cursor.use {
            val named = MatrixCursor(it.columnNames, 1)
            if (it.moveToFirst()) {
                named.addRow(
                    it.columnNames.mapIndexed { i, column ->
                        if (column == OpenableColumns.DISPLAY_NAME) name else it.getLong(i)
                    }
                )
            }
            named
        }
    }

    companion object {
        const val NAME = "name"
        const val TYPE = "type"
    }
}
