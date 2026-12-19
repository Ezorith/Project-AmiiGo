package com.amiigo.harmattan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Now Playing wallpaper (Customize Today → Wallpaper): while music plays, the wallpaper is the
 * artist's photo, or the album art when no photo is found. Players only share the album art with
 * other apps, so the photo is looked up by artist name on Deezer's public API (no account or key),
 * and kept on the phone so each artist is only looked up once.
 */
object NowPlayingWall {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val listeners = mutableListOf<() -> Unit>()

    /** What to show instead of the chosen picture, or null to show that. */
    @Volatile var picture: Bitmap? = null
        private set
    private var shownKey: String? = null
    private var lookingUp: String? = null

    private fun prefs() = app.getSharedPreferences("home", Context.MODE_PRIVATE)
    fun enabled(ctx: Context) = ctx.getSharedPreferences("home", Context.MODE_PRIVATE).getBoolean("wallpaper_now_playing", false)
    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putBoolean("wallpaper_now_playing", on).apply()
        update()
    }

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        MediaWatcher.addListener { update() }
        update()
    }

    fun addListener(l: () -> Unit) { listeners += l }
    private fun changed() = main.post { listeners.forEach { it() } }

    /** The artist the photo is for: the first name of "A, B & C feat. D". */
    private fun mainArtist(s: String?): String? = s
        ?.split(Regex("\\s*(,|&|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bx\\b|/|;)\\s*", RegexOption.IGNORE_CASE))
        ?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    fun update() {
        if (!::app.isInitialized) return
        if (!enabled(app) || !MediaWatcher.playing) {
            if (picture != null || shownKey != null) { picture = null; shownKey = null; changed() }
            return
        }
        val artist = mainArtist(MediaWatcher.artist)
        val art = MediaWatcher.art
        val key = (artist ?: "") + "|" + (MediaWatcher.title ?: "")
        if (artist == null) { show(art, key); return }
        val cached = photoFile(artist)
        when {
            cached.exists() && cached.length() > 0 -> {
                if (shownKey != "photo|$artist") io.execute {
                    BitmapFactory.decodeFile(cached.path)?.let { b -> main.post { picture = b; shownKey = "photo|$artist"; changed() } }
                }
            }
            noPhoto(artist) -> show(art, key)
            else -> {
                // Album art now; the photo replaces it once found.
                show(art, key)
                if (lookingUp != artist) { lookingUp = artist; io.execute { fetch(artist) } }
            }
        }
    }

    private fun show(b: Bitmap?, key: String) {
        if (shownKey == key && picture === b) return
        picture = b; shownKey = key; changed()
    }

    private fun dir() = File(app.filesDir, "artists").apply { mkdirs() }
    private fun slug(artist: String) = Integer.toHexString(artist.lowercase().trim().hashCode())
    private fun photoFile(artist: String) = File(dir(), slug(artist) + ".jpg")
    private fun noneFile(artist: String) = File(dir(), slug(artist) + ".none")
    /** A lookup that found nothing is remembered for a week. */
    private fun noPhoto(artist: String) = noneFile(artist).let { it.exists() && System.currentTimeMillis() - it.lastModified() < 7 * 24 * 3600_000L }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

    private fun fetch(artist: String) {
        val ok = runCatching {
            val q = URLEncoder.encode(artist, "UTF-8")
            val json = get("https://api.deezer.com/search/artist?limit=5&q=$q").decodeToString()
            val data = org.json.JSONObject(json).optJSONArray("data") ?: return@runCatching false
            val want = norm(artist)
            var url: String? = null
            for (i in 0 until data.length()) {
                val o = data.getJSONObject(i)
                if (norm(o.optString("name")) != want) continue
                // Deezer's stand-in for artists without a photo has an empty image id ("/artist//").
                url = o.optString("picture_xl").takeIf { it.startsWith("http") && !it.contains("/artist//") }
                break
            }
            val u = url ?: return@runCatching false
            val bytes = get(u)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching false
            val tmp = File(dir(), slug(artist) + ".tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(photoFile(artist))
        }.getOrDefault(false)
        if (!ok) runCatching { noneFile(artist).writeText("") }
        main.post { lookingUp = null; update() }
    }

    private fun get(u: String): ByteArray = (URL(u).openConnection() as HttpURLConnection).run {
        connectTimeout = 8000; readTimeout = 10000
        setRequestProperty("User-Agent", "HarmattanHome")
        if (responseCode != 200) throw java.io.IOException("HTTP $responseCode")
        inputStream.use { it.readBytes() }
    }
}
