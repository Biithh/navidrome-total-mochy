// read-only check of the module against a real Navidrome server. Run it with .\live-check.ps1:
// it reads the server from NAVIDROME_URL / NAVIDROME_USER / NAVIDROME_PASS, changes nothing on the
// server (no likes, no playlists, no play counts) and never prints the password or the links' tokens.

package com.navidrometotal.module

import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleStorage
import com.mochyy.mochymusic.module.TrackQuery
import com.mochyy.mochymusic.module.bridge.BridgedModule
import com.mochyy.mochymusic.module.bridge.ModuleSide
import com.mochyy.mochymusic.module.catalog.AlbumItem
import com.mochyy.mochymusic.module.catalog.ArtistItem
import com.mochyy.mochymusic.module.catalog.CatalogLocale
import com.mochyy.mochymusic.module.catalog.SearchFilter
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import com.mochyy.mochymusic.module.CatalogSessionConfig
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlin.system.exitProcess

private class RealHost : ModuleHost {
    private val saved = HashMap<String, String>()
    override val storage = object : ModuleStorage {
        override fun get(key: String) = saved[key]
        override fun set(key: String, value: String?) {
            if (value == null) saved.remove(key) else saved[key] = value
        }
    }
    override val folder: File = File(System.getProperty("java.io.tmpdir"))
    override fun log(message: String) {}

    override fun http(request: HttpRequest): HttpResponse {
        val c = URI(request.url).toURL().openConnection() as HttpURLConnection
        c.requestMethod = request.method
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        request.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        val code = c.responseCode
        val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
        val headers = c.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.joinToString(",") }
        return HttpResponse(code, body, headers)
    }
}

private var failures = 0
private fun ok(what: String, detail: String) = println("  OK    $what: $detail")
private fun bad(what: String, detail: String) { failures++; println("  FALLO $what: $detail") }
private fun check(what: String, good: Boolean, detail: String) = if (good) ok(what, detail) else bad(what, detail)

/** fetches the first bytes of a link the module made, to see the server really answers it; the link itself is never printed */
private fun probe(url: String, range: Boolean): Pair<Int, String?> = runCatching {
    val c = URI(url).toURL().openConnection() as HttpURLConnection
    c.connectTimeout = 15_000
    c.readTimeout = 30_000
    if (range) c.setRequestProperty("Range", "bytes=0-65535")
    val code = c.responseCode
    val type = c.contentType
    (if (code >= 400) c.errorStream else c.inputStream)?.use { s -> s.readNBytes(65536) }
    c.disconnect()
    code to type
}.getOrElse { -1 to it.javaClass.simpleName }

fun main(): Unit = runBlocking {
    val url = System.getenv("NAVIDROME_URL").orEmpty()
    val user = System.getenv("NAVIDROME_USER").orEmpty()
    val pass = System.getenv("NAVIDROME_PASS").orEmpty()
    if (url.isBlank() || user.isBlank() || pass.isEmpty()) {
        println("Faltan NAVIDROME_URL, NAVIDROME_USER o NAVIDROME_PASS. Ejecuta .\\live-check.ps1")
        exitProcess(2)
    }

    // the module goes through Mochy's real JSON bridge, exactly like inside the app
    val m = BridgedModule.open(ModuleSide(), NavidromeTotalModule::class.java.name)
    m.attach(RealHost())
    // scrobble off: this check doesn't count any plays on the server
    m.onFields(mapOf("server_url" to url, "username" to user, "password" to pass, "scrobble" to "false"))
    m.configureSession(CatalogSessionConfig(locale = CatalogLocale("ES", "es")))

    println("\n== Conexión")
    when (val state = m.verifyAccount()) {
        is AccountState.SignedIn -> ok("Cuenta", state.label)
        is AccountState.Expired -> { bad("Cuenta", state.reason); exitProcess(1) }
        else -> { bad("Cuenta", "sin datos"); exitProcess(1) }
    }

    println("\n== Inicio")
    val home = m.home(null, null)
    check("Estanterías", home.sections.isNotEmpty(), home.sections.joinToString { "${it.title} (${it.items.size})" })
    check("Chips de géneros", true, home.chips.orEmpty().joinToString { it.title }.ifEmpty { "(el servidor no tiene géneros)" })

    val anyAlbum = home.sections.flatMap { it.items }.filterIsInstance<AlbumItem>().firstOrNull()
    val anyArtist = home.sections.flatMap { it.items }.filterIsInstance<ArtistItem>().firstOrNull()

    println("\n== Álbum")
    if (anyAlbum == null) bad("Álbum", "Inicio no trae ningún álbum") else {
        val page = m.album(anyAlbum.browseId, true)
        if (page == null) bad("Página del álbum", anyAlbum.title) else {
            check("Página del álbum", page.songs.isNotEmpty(), "«${page.album.title}» de ${page.album.artists?.joinToString { it.name }}: ${page.songs.size} canciones")
            page.songs.take(5).forEach { println("          · ${it.title} (${it.duration ?: "?"} s)") }
            val (code, type) = probe(page.album.thumbnail, range = false)
            check("Portada", code == 200 && type?.startsWith("image") == true, "HTTP $code, $type")

            val pick = page.songs.getOrNull(1) ?: page.songs.first()
            val next = m.next(WatchEndpoint(videoId = pick.id, playlistId = page.album.playlistId), null)
            check("Cola del álbum", next != null && next.items.getOrNull(next.currentIndex ?: -1)?.id == pick.id,
                "elegida «${pick.title}», cola de ${next?.items?.size} canciones")

            val stream = m.resolveAudioStream(pick.id, null, "AUTO", false, false, false, false)
            if (stream == null) bad("Stream", "sin respuesta") else {
                val (sCode, sType) = probe(stream.streamUrl, range = true)
                check("Stream", sCode == 200 || sCode == 206, "${stream.clientName}, ${stream.mimeType}, HTTP $sCode, $sType")
            }

            val lyrics = m.lyrics(TrackQuery(title = pick.title, artists = pick.artists.map { it.name }, videoId = pick.id))
            ok("Letra", if (lyrics == null) "esta canción no tiene letra en el servidor" else "${lyrics.lines().size} líneas, sincronizada: ${lyrics.startsWith("[")}")

            val artistId = page.album.artists?.firstOrNull { it.id != null }?.id
            println("\n== Artista")
            val artist = artistId?.let { m.artist(it) } ?: anyArtist?.let { m.artist(it.id) }
            if (artist == null) bad("Página del artista", "no se pudo abrir") else {
                check("Página del artista", artist.sections.isNotEmpty(), "«${artist.artist.title}»: " + artist.sections.joinToString { "${it.title} (${it.items.size})" })
                ok("Biografía", artist.description?.take(80)?.let { "$it…" } ?: "(sin biografía)")
                val top = artist.sections.firstOrNull { (it.items.firstOrNull() as? SongItem)?.album != null }
                check("Canciones populares", top != null, top?.items?.take(5)?.joinToString { it.title } ?: "ninguna")
                top?.moreEndpoint?.let { more ->
                    val all = m.artistItems(more)
                    check("Todas sus canciones", all != null && all.items.isNotEmpty(), "${all?.items?.size} canciones")
                }
                artist.artist.thumbnail?.let { t ->
                    val (code, type) = probe(t, range = false)
                    check("Foto del artista", code == 200, "HTTP $code, $type")
                }
            }

            println("\n== Búsqueda")
            val q = page.album.artists?.firstOrNull()?.name ?: page.album.title
            val summary = m.searchSummary(q)
            check("Resumen «$q»", summary.summaries.isNotEmpty(), summary.summaries.joinToString { "${it.title} (${it.items.size})" })
            val songs = m.search(q, SearchFilter.FILTER_SONG)
            check("Solo canciones", songs.items.isNotEmpty(), "${songs.items.size} canciones, más páginas: ${songs.continuation != null}")
            val artists = m.search(q, SearchFilter.FILTER_ARTIST).items.filterIsInstance<ArtistItem>()
            check("Solo artistas", artists.isNotEmpty(), artists.take(5).joinToString { it.title })
        }
    }

    println("\n== Géneros y playlists")
    val genres = m.moodAndGenres().flatMap { it.items }
    ok("Géneros", "${genres.size}: " + genres.take(8).joinToString { it.title })
    genres.firstOrNull()?.let { g ->
        val b = m.browse(g.endpoint.browseId, null)
        check("Página de «${g.title}»", b.items.isNotEmpty(), b.items.joinToString { "${it.title} (${it.items.size})" })
    }
    val lists = home.sections.flatMap { it.items }.filter { it.id.startsWith(Ids.PLAYLIST) || it.id == Ids.STARRED }
    ok("Playlists", lists.joinToString { it.title }.ifEmpty { "(ninguna)" })
    lists.firstOrNull()?.let { p ->
        val page = m.playlist(p.id)
        check("Abrir «${p.title}»", page != null, "${page?.songs?.size} canciones")
    }
    val radio = home.sections.flatMap { it.items }.filterIsInstance<SongItem>().firstOrNull()?.let { m.next(WatchEndpoint(videoId = it.id), null) }
    check("Radio", radio != null && radio.items.isNotEmpty(), "${radio?.items?.size} canciones, sigue al acabar: ${radio?.continuation != null}")

    println(if (failures == 0) "\nTodo bien: el módulo funciona con tu servidor." else "\n$failures comprobaciones fallaron (mira las líneas FALLO).")
    exitProcess(if (failures == 0) 0 else 1)
}
