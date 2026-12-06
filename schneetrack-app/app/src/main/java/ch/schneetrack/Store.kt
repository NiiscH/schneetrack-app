package ch.schneetrack

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Ein gespeicherter Schneesporttag. */
class Day(
    val id: String,
    var name: String,
    val pts: List<Pt>,
    /** Freitext des Benutzers zum Tag. */
    var note: String = "",
    /** Schlagwoerter zu Schnee und Wetter, mit Komma getrennt. */
    var tags: String = ""
) {
    val t: Long get() = if (pts.isEmpty()) 0L else pts[0].t
    val tEnd: Long get() = if (pts.isEmpty()) 0L else pts[pts.size - 1].t

    /** Wird beim Laden einmal berechnet und gemerkt. */
    val stats: Stats by lazy { Analyzer.analyze(pts) }
}

object Store {

    private fun dir(c: Context): File {
        val d = File(c.filesDir, "days")
        if (!d.exists()) d.mkdirs()
        return d
    }

    fun load(c: Context): MutableList<Day> {
        val out = ArrayList<Day>()
        val files = dir(c).listFiles() ?: return out
        for (f in files) {
            if (!f.name.endsWith(".json")) continue
            try {
                out.add(fromJson(JSONObject(f.readText())))
            } catch (e: Exception) {
                // beschaedigte Datei ueberspringen statt abstuerzen
            }
        }
        out.sortBy { it.t }
        return out
    }

    fun save(c: Context, day: Day) {
        File(dir(c), day.id + ".json").writeText(toJson(day).toString())
    }

    // ---------- Papierkorb ----------

    private fun trashDir(c: Context): File {
        val d = File(c.filesDir, "trash")
        if (!d.exists()) d.mkdirs()
        return d
    }

    /** Verschiebt einen Tag in den Papierkorb statt ihn zu loeschen. */
    fun delete(c: Context, id: String) {
        val f = File(dir(c), "$id.json")
        if (!f.exists()) return
        try {
            val target = File(trashDir(c), id + "__" + System.currentTimeMillis() + ".json")
            f.copyTo(target, overwrite = true)
            f.delete()
        } catch (e: Exception) {
            f.delete()
        }
    }

    /** Eintraege im Papierkorb, neueste zuerst: Tag plus Loeschzeitpunkt. */
    fun trash(c: Context): List<Pair<Day, Long>> {
        val out = ArrayList<Pair<Day, Long>>()
        val files = trashDir(c).listFiles() ?: return out
        for (f in files) {
            if (!f.name.endsWith(".json")) continue
            val when_ = f.name.substringAfterLast("__").removeSuffix(".json").toLongOrNull()
                ?: f.lastModified()
            try {
                out.add(Pair(fromJson(JSONObject(f.readText())), when_))
            } catch (e: Exception) {
            }
        }
        out.sortByDescending { it.second }
        return out
    }

    /** Holt einen Tag aus dem Papierkorb zurueck. */
    fun untrash(c: Context, id: String): Boolean {
        val files = trashDir(c).listFiles() ?: return false
        for (f in files) {
            if (f.name.startsWith(id + "__")) {
                try {
                    f.copyTo(File(dir(c), "$id.json"), overwrite = true)
                    f.delete()
                    return true
                } catch (e: Exception) {
                    return false
                }
            }
        }
        return false
    }

    fun purgeFromTrash(c: Context, id: String) {
        trashDir(c).listFiles()?.forEach { if (it.name.startsWith(id + "__")) it.delete() }
    }

    fun emptyTrash(c: Context) {
        trashDir(c).listFiles()?.forEach { it.delete() }
    }

    /** Raeumt Eintraege aelter als 30 Tage weg; beim Start aufzurufen. */
    fun purgeOldTrash(c: Context) {
        val limit = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        trashDir(c).listFiles()?.forEach { f ->
            val when_ = f.name.substringAfterLast("__").removeSuffix(".json").toLongOrNull()
                ?: f.lastModified()
            if (when_ < limit) f.delete()
        }
    }

    /** Laufende Aufnahme sichern, damit ein Absturz nichts kostet. */
    fun saveLive(c: Context, pts: List<Pt>) {
        try {
            File(c.filesDir, "live.json").writeText(ptsToJson(pts).toString())
        } catch (e: Exception) {
        }
    }

    fun loadLive(c: Context): List<Pt> {
        val f = File(c.filesDir, "live.json")
        if (!f.exists()) return emptyList()
        return try {
            ptsFromJson(JSONArray(f.readText()))
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clearLive(c: Context) {
        File(c.filesDir, "live.json").delete()
    }

    private fun toJson(d: Day): JSONObject {
        val o = JSONObject()
        o.put("id", d.id)
        o.put("name", d.name)
        o.put("note", d.note)
        o.put("tags", d.tags)
        o.put("pts", ptsToJson(d.pts))
        return o
    }

    private fun fromJson(o: JSONObject): Day =
        Day(
            o.getString("id"),
            o.optString("name", "Schneesporttag"),
            ptsFromJson(o.getJSONArray("pts")),
            o.optString("note", ""),
            o.optString("tags", "")
        )

    /** Punkte kompakt als [t, lat, lon, ele] - spart viel Platz. */
    private fun ptsToJson(pts: List<Pt>): JSONArray {
        val a = JSONArray()
        for (p in pts) {
            val e = JSONArray()
            e.put(p.t)
            e.put(Math.round(p.lat * 100000.0) / 100000.0)
            e.put(Math.round(p.lon * 100000.0) / 100000.0)
            if (p.ele == null) e.put(JSONObject.NULL) else e.put(Math.round(p.ele * 10.0) / 10.0)
            a.put(e)
        }
        return a
    }

    private fun ptsFromJson(a: JSONArray): List<Pt> {
        val out = ArrayList<Pt>(a.length())
        for (i in 0 until a.length()) {
            val e = a.getJSONArray(i)
            val ele = if (e.isNull(3)) null else e.getDouble(3)
            out.add(Pt(e.getDouble(1), e.getDouble(2), ele, e.getLong(0)))
        }
        return out
    }

    fun newId(): String = "d" + System.currentTimeMillis() + "_" + (1000..9999).random()
}
