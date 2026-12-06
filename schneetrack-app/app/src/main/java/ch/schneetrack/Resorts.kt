package ch.schneetrack

/**
 * Kleine Liste von Schneesportgebieten mit ungefaehrem Mittelpunkt, damit ein
 * aufgezeichneter Tag von selbst einen sinnvollen Namen bekommt. Die Liste
 * laeuft offline und muss nicht vollstaendig sein: gefunden wird das naechste
 * Gebiet innerhalb von 18 km, und der Name laesst sich jederzeit von Hand
 * aendern.
 */
object Resorts {

    class Resort(val name: String, val lat: Double, val lon: Double)

    private val LIST = listOf(
        // Wallis
        Resort("Zermatt", 46.021, 7.749),
        Resort("Saas-Fee", 46.109, 7.929),
        Resort("Verbier", 46.096, 7.228),
        Resort("Nendaz", 46.183, 7.290),
        Resort("Crans-Montana", 46.308, 7.480),
        Resort("Anzère", 46.295, 7.397),
        Resort("Grimentz-Zinal", 46.177, 7.573),
        Resort("Leukerbad", 46.381, 7.629),
        Resort("Grächen", 46.195, 7.838),
        Resort("Bettmeralp", 46.391, 8.062),
        Resort("Riederalp", 46.379, 8.028),
        Resort("Belalp", 46.389, 7.971),
        Resort("Lötschental", 46.417, 7.816),
        Resort("Bellwald", 46.435, 8.144),
        Resort("Obergoms", 46.492, 8.258),

        // Berner Oberland
        Resort("Grindelwald", 46.624, 8.040),
        Resort("Wengen", 46.608, 7.922),
        Resort("Mürren-Schilthorn", 46.561, 7.892),
        Resort("Adelboden", 46.492, 7.560),
        Resort("Lenk", 46.459, 7.442),
        Resort("Gstaad", 46.472, 7.287),
        Resort("Zweisimmen", 46.556, 7.373),
        Resort("Meiringen-Hasliberg", 46.733, 8.212),
        Resort("Kandersteg", 46.497, 7.673),
        Resort("Jaunpass", 46.630, 7.333),

        // Zentralschweiz
        Resort("Engelberg-Titlis", 46.803, 8.424),
        Resort("Melchsee-Frutt", 46.772, 8.268),
        Resort("Andermatt-Sedrun", 46.633, 8.594),
        Resort("Sörenberg", 46.822, 8.038),
        Resort("Klewenalp", 46.953, 8.462),
        Resort("Stoos", 46.981, 8.661),
        Resort("Rigi", 47.058, 8.486),
        Resort("Sattel-Hochstuckli", 47.080, 8.635),
        Resort("Marbachegg", 46.854, 7.929),
        Resort("Gantrisch", 46.730, 7.470),

        // Ostschweiz und Glarus
        Resort("Flumserberg", 47.092, 9.283),
        Resort("Pizol", 46.972, 9.440),
        Resort("Amden", 47.152, 9.140),
        Resort("Braunwald", 46.942, 8.995),
        Resort("Elm", 46.920, 9.170),
        Resort("Toggenburg-Wildhaus", 47.202, 9.350),
        Resort("Atzmännig", 47.258, 8.962),
        Resort("Hoch-Ybrig", 47.030, 8.780),

        // Graubünden
        Resort("Laax-Flims", 46.842, 9.258),
        Resort("Arosa Lenzerheide", 46.782, 9.680),
        Resort("Davos Klosters", 46.801, 9.831),
        Resort("St. Moritz", 46.498, 9.829),
        Resort("Corvatsch-Silvaplana", 46.421, 9.818),
        Resort("Scuol", 46.797, 10.283),
        Resort("Samnaun-Ischgl", 46.944, 10.358),
        Resort("Savognin", 46.598, 9.597),
        Resort("Disentis", 46.703, 8.851),
        Resort("Vals", 46.619, 9.181),
        Resort("Splügen", 46.551, 9.320),
        Resort("San Bernardino", 46.462, 9.187),
        Resort("Lenzerheide", 46.730, 9.558),

        // Waadt und Freiburg
        Resort("Villars-Gryon", 46.300, 7.060),
        Resort("Les Diablerets", 46.331, 7.205),
        Resort("Leysin", 46.342, 7.016),
        Resort("Champéry", 46.173, 6.871),
        Resort("Les Crosets", 46.183, 6.842),
        Resort("Charmey", 46.620, 7.160),
        Resort("Moléson", 46.548, 7.019),
        Resort("Schwarzsee", 46.667, 7.283),

        // Tessin
        Resort("Airolo", 46.531, 8.594),
        Resort("Bosco Gurin", 46.317, 8.492),

        // Nachbarschaft
        Resort("Ischgl", 47.011, 10.292),
        Resort("St. Anton", 47.129, 10.263),
        Resort("Lech-Zürs", 47.208, 10.141),
        Resort("Serfaus", 47.039, 10.603),
        Resort("Sölden", 46.967, 11.008),
        Resort("Livigno", 46.538, 10.136),
        Resort("Bormio", 46.467, 10.373),
        Resort("Madesimo", 46.433, 9.355),
        Resort("Chamonix", 45.929, 6.871),
        Resort("Courmayeur", 45.792, 6.969)
    )

    /**
     * Sucht das naechstgelegene Gebiet zum Mittelpunkt einer Aufzeichnung.
     * Gibt null zurueck, wenn keines naeher als 18 km liegt.
     */
    fun nearest(pts: List<Pt>): String? {
        if (pts.isEmpty()) return null
        val lats = pts.map { it.lat }.sorted()
        val lons = pts.map { it.lon }.sorted()
        val mid = Pt(lats[lats.size / 2], lons[lons.size / 2], null, 0L)

        var best: Resort? = null
        var bestM = Double.MAX_VALUE
        for (r in LIST) {
            val m = Analyzer.dist(mid, Pt(r.lat, r.lon, null, 0L))
            if (m < bestM) {
                bestM = m
                best = r
            }
        }
        return if (best != null && bestM <= 18000.0) best.name else null
    }
}
