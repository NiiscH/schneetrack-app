package ch.schneetrack

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Gpx {

    private fun iso(t: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date(t))
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")

    fun build(day: Day): String {
        val b = StringBuilder(day.pts.size * 90 + 400)
        b.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        b.append("<gpx version=\"1.1\" creator=\"SchneeTrack\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        b.append("<metadata><time>").append(iso(day.t)).append("</time></metadata>\n")
        b.append("<trk><name>").append(esc(day.name)).append("</name><type>skiing</type><trkseg>\n")
        for (p in day.pts) {
            b.append("<trkpt lat=\"").append(p.lat).append("\" lon=\"").append(p.lon).append("\">")
            if (p.ele != null) b.append("<ele>").append(Math.round(p.ele * 10.0) / 10.0).append("</ele>")
            b.append("<time>").append(iso(p.t)).append("</time></trkpt>\n")
        }
        b.append("</trkseg></trk>\n</gpx>\n")
        return b.toString()
    }

    private fun safeName(day: Day): String {
        val raw = day.name.ifBlank { "schneesporttag" }
        val cleaned = raw.map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else '-' }
            .joinToString("").trim().replace(Regex(" +"), "_")
        return (if (cleaned.isBlank()) "schneesporttag" else cleaned) + "_" +
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(day.t)) + ".gpx"
    }

    /**
     * Schreibt die GPX-Datei nach Downloads/SchneeTrack und gibt den
     * sichtbaren Pfad zurueck, oder null bei einem Fehler.
     */
    fun export(c: Context, day: Day): String? {
        val name = safeName(day)
        val text = build(day)
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name)
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/gpx+xml")
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SchneeTrack")
                cv.put(MediaStore.Downloads.IS_PENDING, 1)
                val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                    ?: return null
                c.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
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
                File(dir, name).writeText(text)
                "Downloads/SchneeTrack/$name"
            }
        } catch (e: Exception) {
            null
        }
    }
}
