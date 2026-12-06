package ch.schneetrack

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sichert alle Schneesporttage als ZIP in den Downloads-Ordner und liest sie
 * von dort wieder ein. Gesichert werden die Rohdaten der App, der Rueckweg
 * stellt also Namen, Notizen und Punkte vollstaendig wieder her.
 */
object Backup {

    private fun daysDir(c: Context): File {
        val d = File(c.filesDir, "days")
        if (!d.exists()) d.mkdirs()
        return d
    }

    /** Schreibt die Sicherung und gibt den sichtbaren Pfad zurueck. */
    fun export(c: Context): String? {
        val files = daysDir(c).listFiles()?.filter { it.name.endsWith(".json") } ?: emptyList()
        if (files.isEmpty()) return null

        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val name = "schneetrack-sicherung-$stamp.zip"

        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            for (f in files) {
                zip.putNextEntry(ZipEntry("days/" + f.name))
                zip.write(f.readBytes())
                zip.closeEntry()
            }
        }
        val bytes = buffer.toByteArray()

        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name)
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SchneeTrack")
                cv.put(MediaStore.Downloads.IS_PENDING, 1)
                val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                    ?: return null
                c.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                cv.clear()
                cv.put(MediaStore.Downloads.IS_PENDING, 0)
                c.contentResolver.update(uri, cv, null, null)
                "Downloads/SchneeTrack/$name"
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "SchneeTrack"
                )
                dir.mkdirs()
                File(dir, name).writeBytes(bytes)
                "Downloads/SchneeTrack/$name"
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Liest eine Sicherung ein und gibt zurueck, wie viele Tage dazukamen. */
    fun restore(c: Context, ins: InputStream): Int {
        var count = 0
        val dir = daysDir(c)
        ZipInputStream(ins).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val short = entry.name.substringAfterLast('/')
                if (!entry.isDirectory && short.endsWith(".json") && !short.startsWith(".")) {
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val read = zip.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                    val text = out.toString("UTF-8")
                    // nur uebernehmen, wenn es sich wirklich um einen Tag handelt
                    if (text.contains("\"pts\"") && text.contains("\"id\"")) {
                        File(dir, short).writeText(text)
                        count++
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return count
    }
}
