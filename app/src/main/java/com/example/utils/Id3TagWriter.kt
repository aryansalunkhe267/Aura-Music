package com.example.utils

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

/**
 * Physical ID3 tag writer for MP3 files (ID3v2.4 output).
 *
 * Replaces / sets: TIT2 (title), TPE1 (artist), TALB (album), TCON (genre) and APIC (cover art).
 * Every OTHER frame already in the file (track number, year, lyrics, comments, existing cover art
 * when no new one is given, ...) is kept, so editing a title never throws away other data.
 */
object Id3TagWriter {

    private const val TAG = "Id3TagWriter"

    private class Frame(val id: String, val body: ByteArray)

    // Frames that are obsolete in v2.4 or that we always rewrite ourselves
    private val DROPPED = setOf("TYER", "TDAT", "TIME", "TRDA", "TSIZ", "RVAD", "EQUA", "IPLS")

    suspend fun writeTags(
        mp3File: File,
        title: String?,
        artist: String?,
        album: String?,
        coverArtBytes: ByteArray? = null,
        genre: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        if (!mp3File.exists() || !mp3File.canWrite()) {
            Log.e(TAG, "File does not exist or is not writable: ${mp3File.absolutePath}")
            return@withContext false
        }
        val tempFile = File(mp3File.parentFile, "${mp3File.name}.tagtmp")
        try {
            // ---- read the existing tag (if any) ----
            var audioOffset = 0L
            val kept = ArrayList<Frame>()
            RandomAccessFile(mp3File, "r").use { raf ->
                if (raf.length() >= 10) {
                    val h = ByteArray(10)
                    raf.readFully(h)
                    if (h[0] == 'I'.code.toByte() && h[1] == 'D'.code.toByte() && h[2] == '3'.code.toByte()) {
                        val major = h[3].toInt()
                        val flags = h[5].toInt()
                        val tagSize = synchsafe(h, 6)
                        audioOffset = 10L + tagSize + (if (major == 4 && (flags and 0x10) != 0) 10 else 0)
                        val canParse = (major == 3 || major == 4) && (flags and 0x80) == 0 && (flags and 0x40) == 0
                        if (canParse && tagSize in 1..(raf.length() - 10).toInt()) {
                            val body = ByteArray(tagSize)
                            raf.readFully(body)
                            var pos = 0
                            while (pos + 10 <= body.size) {
                                if (body[pos].toInt() == 0) break // padding
                                val id = String(body, pos, 4, StandardCharsets.ISO_8859_1)
                                val size = if (major == 4) synchsafe(body, pos + 4) else bigEndian(body, pos + 4)
                                val flag2 = body[pos + 9].toInt()
                                val bad = if (major == 4) (flag2 and 0x0F) != 0 else (flag2 and 0xC0) != 0
                                pos += 10
                                if (size < 0 || pos + size > body.size) break
                                if (!bad && id !in DROPPED) kept.add(Frame(id, body.copyOfRange(pos, pos + size)))
                                pos += size
                            }
                        }
                    }
                }
            }

            // ---- decide what we replace ----
            val replace = HashSet<String>()
            if (title != null) replace.add("TIT2")
            if (artist != null) replace.add("TPE1")
            if (album != null) replace.add("TALB")
            if (genre != null) replace.add("TCON")
            if (coverArtBytes != null && coverArtBytes.isNotEmpty()) replace.add("APIC")

            val frames = ByteArrayOutputStream()
            kept.filter { it.id !in replace }.forEach { writeFrame(frames, it.id, it.body) }
            if (!title.isNullOrBlank()) writeText(frames, "TIT2", title)
            if (!artist.isNullOrBlank()) writeText(frames, "TPE1", artist)
            if (!album.isNullOrBlank()) writeText(frames, "TALB", album)
            if (!genre.isNullOrBlank()) writeText(frames, "TCON", genre)
            if (coverArtBytes != null && coverArtBytes.isNotEmpty()) writeApic(frames, coverArtBytes)

            val data = frames.toByteArray()
            if (data.isEmpty()) return@withContext true

            val header = ByteArray(10)
            header[0] = 'I'.code.toByte(); header[1] = 'D'.code.toByte(); header[2] = '3'.code.toByte()
            header[3] = 0x04 // v2.4
            putSynchsafe(header, 6, data.size)

            FileOutputStream(tempFile).use { out ->
                out.write(header)
                out.write(data)
                FileInputStream(mp3File).use { input ->
                    var toSkip = audioOffset
                    while (toSkip > 0) {
                        val s = input.skip(toSkip)
                        if (s <= 0) break
                        toSkip -= s
                    }
                    val buf = ByteArray(32768)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                }
                out.flush()
            }

            if (tempFile.exists() && tempFile.length() > 0) {
                tempFile.copyTo(mp3File, overwrite = true)
                tempFile.delete()
                Log.i(TAG, "Updated ID3 tags in ${mp3File.name}")
                return@withContext true
            }
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing ID3 tags: ${e.message}", e)
            if (tempFile.exists()) tempFile.delete()
            false
        }
    }

    private fun synchsafe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or (b[off + 3].toInt() and 0x7F)

    private fun bigEndian(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun putSynchsafe(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v shr 21) and 0x7F).toByte()
        b[off + 1] = ((v shr 14) and 0x7F).toByte()
        b[off + 2] = ((v shr 7) and 0x7F).toByte()
        b[off + 3] = (v and 0x7F).toByte()
    }

    private fun writeText(out: ByteArrayOutputStream, id: String, text: String) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        val payload = ByteArray(1 + bytes.size)
        payload[0] = 0x03 // UTF-8 (valid in ID3v2.4) so Hindi / Punjabi / Marathi text survives
        System.arraycopy(bytes, 0, payload, 1, bytes.size)
        writeFrame(out, id, payload)
    }

    private fun writeApic(out: ByteArrayOutputStream, image: ByteArray) {
        val isPng = image.size > 4 && image[0] == 0x89.toByte() && image[1] == 'P'.code.toByte()
        val mime = (if (isPng) "image/png" else "image/jpeg").toByteArray(StandardCharsets.ISO_8859_1)
        val payload = ByteArrayOutputStream()
        payload.write(0x00)
        payload.write(mime); payload.write(0x00)
        payload.write(0x03) // front cover
        payload.write(0x00) // empty description
        payload.write(image)
        writeFrame(out, "APIC", payload.toByteArray())
    }

    private fun writeFrame(out: ByteArrayOutputStream, id: String, payload: ByteArray) {
        out.write(id.take(4).toByteArray(StandardCharsets.ISO_8859_1))
        val h = ByteArray(4)
        putSynchsafe(h, 0, payload.size)
        out.write(h)
        out.write(0x00); out.write(0x00)
        out.write(payload)
    }
}
