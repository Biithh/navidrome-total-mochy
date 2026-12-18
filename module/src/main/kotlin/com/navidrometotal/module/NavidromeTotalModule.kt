// Navidrome Total: a whole Mochy catalog backed by your own Navidrome / OpenSubsonic server.
// Because it is a catalog (not only a "service integration"), Mochy opens its real album and artist pages
// with Navidrome's data: every track of an album to pick from, an artist's albums, singles, top songs and
// similar artists, plus search, home shelves, genres, playlists, starred songs, radio, lyrics and streaming.
//
// Built on Mochy Music's module API (github.com/realidkroo/Mochy-Music, GPL-3.0).

package com.navidrometotal.module

import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.CatalogModule
import com.mochyy.mochymusic.module.CatalogSessionConfig
import com.mochyy.mochymusic.module.CatalogTrack
import com.mochyy.mochymusic.module.DiagnosticStep
import com.mochyy.mochymusic.module.FieldKind
import com.mochyy.mochymusic.module.LyricsModule
import com.mochyy.mochymusic.module.MatchedTrack
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.ModuleField
import com.mochyy.mochymusic.module.ModuleFields
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleIdentity
import com.mochyy.mochymusic.module.ModuleInfo
import com.mochyy.mochymusic.module.ResolveResult
import com.mochyy.mochymusic.module.SourceModule
import com.mochyy.mochymusic.module.SourceStream
import com.mochyy.mochymusic.module.StreamFormat
import com.mochyy.mochymusic.module.StreamOption
import com.mochyy.mochymusic.module.TrackMatcher
import com.mochyy.mochymusic.module.TrackQuery
import com.mochyy.mochymusic.module.catalog.AlbumItem
import com.mochyy.mochymusic.module.catalog.AlbumPage
import com.mochyy.mochymusic.module.catalog.ArtistItem
import com.mochyy.mochymusic.module.catalog.ArtistItemsContinuationPage
import com.mochyy.mochymusic.module.catalog.ArtistItemsPage
import com.mochyy.mochymusic.module.catalog.ArtistPage
import com.mochyy.mochymusic.module.catalog.ArtistSection
import com.mochyy.mochymusic.module.catalog.BackendAudioStream
import com.mochyy.mochymusic.module.catalog.BrowseEndpoint
import com.mochyy.mochymusic.module.catalog.BrowseResult
import com.mochyy.mochymusic.module.catalog.CatalogItem
import com.mochyy.mochymusic.module.catalog.ChartsPage
import com.mochyy.mochymusic.module.catalog.ExplorePage
import com.mochyy.mochymusic.module.catalog.HomePage
import com.mochyy.mochymusic.module.catalog.LibraryContinuationPage
import com.mochyy.mochymusic.module.catalog.LibraryPage
import com.mochyy.mochymusic.module.catalog.MediaInfo
import com.mochyy.mochymusic.module.catalog.MoodAndGenres
import com.mochyy.mochymusic.module.catalog.NextResult
import com.mochyy.mochymusic.module.catalog.PlaylistContinuationPage
import com.mochyy.mochymusic.module.catalog.PlaylistItem
import com.mochyy.mochymusic.module.catalog.PlaylistPage
import com.mochyy.mochymusic.module.catalog.RelatedPage
import com.mochyy.mochymusic.module.catalog.SearchFilter
import com.mochyy.mochymusic.module.catalog.SearchResult
import com.mochyy.mochymusic.module.catalog.SearchSuggestions
import com.mochyy.mochymusic.module.catalog.SearchSummary
import com.mochyy.mochymusic.module.catalog.SearchSummaryPage
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

class NavidromeTotalModule : CatalogModule, SourceModule, LyricsModule, ModuleFields, ModuleIdentity {

    override val info = ModuleInfo(
        id = Id,
        name = "Navidrome Total",
        version = Version,
        description = "Tu servidor Navidrome como catálogo de Mochy: entra en álbumes y artistas, busca, explora géneros, playlists, favoritos, radio y letras.",
        author = "Biithh",
    )

    override val adds: Set<ModuleFeature> =
        setOf(ModuleFeature.Catalog, ModuleFeature.AudioSource, ModuleFeature.Lyrics)

    override val category: String get() = "sources"
    override val flairs: List<String> get() = listOf("Navidrome", "Lossless", "Self-hosted")

    override val fields: List<ModuleField> = listOf(
        ModuleField(
            id = FieldServer,
            label = "Server URL",
            kind = FieldKind.Text,
            hint = "https://music.example.com",
            description = "La dirección de tu Navidrome. Para servidores en tu red local o Tailscale (http://192.168.x.x:4533, 100.x.x.x) activa «Local network & Tailscale» y «Allow HTTP» en Security & privacy.",
        ),
        ModuleField(id = FieldUser, label = "Username", kind = FieldKind.Text, hint = "usuario"),
        ModuleField(
            id = FieldPass,
            label = "Password",
            kind = FieldKind.Text,
            hint = "contraseña",
            description = "Se guarda solo en el móvil. Al servidor solo viaja un token (md5 + salt), como pide la API de Subsonic.",
        ),
        ModuleField(
            id = FieldAuth,
            label = "Auth mode",
            kind = FieldKind.Select,
            default = SubsonicClient.AuthToken,
            options = listOf(
                StreamOption(SubsonicClient.AuthToken, "Token (MD5 + salt)", "Recomendado para Navidrome"),
                StreamOption(SubsonicClient.AuthLegacy, "Legacy (hex password)", "Para servidores Subsonic antiguos o LDAP"),
            ),
        ),
        ModuleField(
            id = FieldQuality,
            label = "Stream quality (Wi-Fi)",
            kind = FieldKind.Select,
            default = QRaw,
            options = QualityOptions,
        ),
        ModuleField(
            id = FieldMobileQuality,
            label = "Stream quality (mobile data)",
            kind = FieldKind.Select,
            default = QSame,
            options = listOf(StreamOption(QSame, "Same as Wi-Fi", "Usa la misma calidad que en Wi-Fi")) + QualityOptions,
        ),
        ModuleField(
            id = FieldScrobble,
            label = "Share what you play with Navidrome",
            kind = FieldKind.Toggle,
            default = "true",
            description = "Muestra en Navidrome lo que suena ahora, cuenta la escucha a partir de la mitad de la canción (también en Last.fm/ListenBrainz si los tienes conectados en Navidrome) y guarda la cola para «Seguir escuchando» en otros dispositivos. Las descargas no cuentan.",
        ),
    )

    private lateinit var host: ModuleHost
    private val client = SubsonicClient { host }
    private val map = Mapper(client)

    @Volatile private var texts = Texts("es")
    @Volatile private var offline = false

    private val songCache = ConcurrentHashMap<String, JsonObject>()
    private val matchCache = ConcurrentHashMap<String, String>()
    private val missCache = ConcurrentHashMap<String, Long>()
    private val tracker = PlayTracker(client, { host.storage }, { host.storage.get(FieldScrobble) != "false" })

    override fun attach(host: ModuleHost) {
        this.host = host
    }

    override fun onFields(values: Map<String, String>) {
        values[FieldServer]?.trim()?.takeIf { it.isNotEmpty() }?.let { client.serverUrl = it }
        values[FieldUser]?.trim()?.takeIf { it.isNotEmpty() }?.let { client.username = it }
        values[FieldPass]?.takeIf { it.isNotEmpty() }?.let { client.password = it }
        values[FieldAuth]?.trim()?.let { client.legacyAuth = it == SubsonicClient.AuthLegacy }
        values[FieldQuality]?.trim()?.takeIf { it in QualityIds }?.let { host.storage.set(FieldQuality, it) }
        values[FieldMobileQuality]?.trim()?.takeIf { it == QSame || it in QualityIds }?.let { host.storage.set(FieldMobileQuality, it) }
        values[FieldScrobble]?.trim()?.let { host.storage.set(FieldScrobble, it) }
        // new details: forget whatever the old server said
        host.storage.set(KeyExpired, null)
        trimMemory()
    }

    override fun configureSession(config: CatalogSessionConfig) {
        texts = Texts(config.locale.hl)
        offline = config.offline
    }

    // ---- account -------------------------------------------------------------------------------

    override fun accountState(): AccountState = when {
        !client.hasCredentials -> AccountState.SignedOut
        host.storage.get(KeyExpired) != null -> AccountState.Expired(host.storage.get(KeyExpired) ?: "Error")
        else -> AccountState.SignedIn("${client.username} @ ${client.hostLabel}")
    }

    override suspend fun verifyAccount(): AccountState {
        if (!client.hasCredentials) return AccountState.SignedOut
        val ping = client.call("ping")
        if (!ping.ok) {
            val reason = ping.error ?: "No se pudo conectar"
            host.storage.set(KeyExpired, reason)
            return AccountState.Expired(reason)
        }
        host.storage.set(KeyExpired, null)
        return AccountState.SignedIn("${client.username} @ ${client.hostLabel}")
    }

    override fun signOut() {
        listOf(
            SubsonicClient.KeyServer, SubsonicClient.KeyUser, SubsonicClient.KeyPass,
            SubsonicClient.KeyAuth, SubsonicClient.KeySalt, KeyExpired,
        ).forEach { host.storage.set(it, null) }
        trimMemory()
    }

    override fun hasSessionToken(): Boolean = client.hasCredentials

    override fun trimMemory() {
        songCache.clear()
        matchCache.clear()
        missCache.clear()
    }

    private val ready: Boolean get() = client.hasCredentials && !offline

    // ---- small fetch helpers -------------------------------------------------------------------

    private fun albumList(type: String, size: Int, vararg extra: Pair<String, String>): List<JsonObject> {
        val r = client.call("getAlbumList2", listOf("type" to type, "size" to size.toString()) + extra)
        return r.body?.obj("albumList2")?.arr("album").orEmpty()
    }

    private fun starred(): JsonObject? = client.call("getStarred2").body?.obj("starred2")

    /** the play queue saved on the server (by this module or any other player): its current song and its songs */
    private fun savedQueue(): Pair<String?, List<JsonObject>>? {
        val q = client.call("getPlayQueue").body?.obj("playQueue") ?: return null
        val entries = q.arr("entry")
        return if (entries.isEmpty()) null else q.str("current") to entries
    }

    private fun randomSongs(size: Int): List<JsonObject> =
        client.call("getRandomSongs", "size" to size.toString()).body?.obj("randomSongs")?.arr("song").orEmpty()

    private fun playlistsRaw(): List<JsonObject> =
        client.call("getPlaylists").body?.obj("playlists")?.arr("playlist").orEmpty()

    private fun albumRaw(raw: String): JsonObject? = client.call("getAlbum", "id" to raw).body?.obj("album")

    private fun artistRaw(raw: String): JsonObject? = client.call("getArtist", "id" to raw).body?.obj("artist")

    private fun artistInfo(raw: String): JsonObject? =
        client.call("getArtistInfo2", "id" to raw, "count" to "15").body?.obj("artistInfo2")

    private fun similarSongs(raw: String, count: Int): List<JsonObject> =
        client.call("getSimilarSongs2", "id" to raw, "count" to count.toString()).body?.obj("similarSongs2")?.arr("song").orEmpty()

    private fun songRaw(raw: String): JsonObject? {
        songCache[raw]?.let { return it }
        return client.call("getSong", "id" to raw).body?.obj("song")?.also { remember(it) }
    }

    private fun remember(song: JsonObject) {
        val id = song.str("id") ?: return
        if (songCache.size > 3000) songCache.clear()
        songCache[id] = song
    }

    private fun rememberAll(songs: List<JsonObject>): List<JsonObject> = songs.onEach(::remember)

    private fun allArtistsRaw(): List<JsonObject> =
        client.call("getArtists").body?.obj("artists")?.arr("index").orEmpty().flatMap { it.arr("artist") }

    private fun genresRaw(): List<JsonObject> =
        client.call("getGenres").body?.obj("genres")?.arr("genre").orEmpty()
            .filter { !it.str("value").isNullOrBlank() }
            .sortedByDescending { it.int("songCount") ?: 0 }

    private fun topSongsRaw(artistRaw: String, name: String?, count: Int): List<JsonObject> {
        val top = name?.let {
            client.call("getTopSongs", "artist" to it, "count" to count.toString()).body?.obj("topSongs")?.arr("song").orEmpty()
        }.orEmpty().filter { belongsTo(it, artistRaw, name) }
        if (top.isNotEmpty()) return rememberAll(top)
        // no Last.fm on the server: the artist's own songs the library has played most
        val found = name?.let {
            client.call("search3", "query" to it, "songCount" to "200", "albumCount" to "0", "artistCount" to "0")
                .body?.obj("searchResult3")?.arr("song").orEmpty()
        }.orEmpty().filter { belongsTo(it, artistRaw, name) }
        return rememberAll(found.sortedByDescending { it.int("playCount") ?: 0 }.take(count))
    }

    private fun belongsTo(song: JsonObject, artistRaw: String, name: String?): Boolean =
        song.str("artistId") == artistRaw ||
            song.arr("artists").any { it.str("id") == artistRaw } ||
            song.arr("albumArtists").any { it.str("id") == artistRaw } ||
            (name != null && song.str("artist").equals(name, ignoreCase = true))

    private fun artistAllSongsRaw(artistRaw: String): List<JsonObject> {
        val albums = artistRaw(artistRaw)?.arr("album").orEmpty().take(MaxAlbumsForAllSongs)
        return rememberAll(albums.flatMap { a -> a.str("id")?.let(::albumRaw)?.arr("song").orEmpty() })
    }

    private suspend fun <T> parallel(vararg blocks: () -> T): List<T> = coroutineScope {
        blocks.map { b -> async(Dispatchers.IO) { runCatching(b).getOrNull() } }.awaitAll()
    }.map {
        @Suppress("UNCHECKED_CAST")
        it as T
    }

    // ---- search --------------------------------------------------------------------------------

    private fun search3(query: String, songs: Int, albums: Int, artists: Int, offset: Int = 0, kind: String? = null): JsonObject? {
        val params = mutableListOf(
            "query" to query,
            "songCount" to songs.toString(),
            "albumCount" to albums.toString(),
            "artistCount" to artists.toString(),
        )
        when (kind) {
            KindSongs -> params += "songOffset" to offset.toString()
            KindAlbums -> params += "albumOffset" to offset.toString()
            KindArtists -> params += "artistOffset" to offset.toString()
        }
        return client.call("search3", params).body?.obj("searchResult3")
    }

    private fun playlistsMatching(query: String): List<PlaylistItem> =
        playlistsRaw().filter { it.str("name")?.contains(query, ignoreCase = true) == true }
            .mapNotNull { map.playlist(it, texts) }

    override suspend fun searchSuggestions(query: String): SearchSuggestions {
        val q = query.trim()
        if (!ready || q.isEmpty()) return SearchSuggestions()
        val r = search3(q, songs = 5, albums = 3, artists = 3) ?: return SearchSuggestions()
        val artists = map.artists(r.arr("artist"))
        val albums = map.albums(r.arr("album"))
        val songs = map.songs(rememberAll(r.arr("song")))
        val queries = (artists.map { it.title } + albums.map { it.title } + songs.map { it.title })
            .distinctBy { it.lowercase() }.take(8)
        return SearchSuggestions(queries = queries, recommendedItems = artists.take(2) + albums.take(2) + songs.take(3))
    }

    override suspend fun searchSummary(query: String): SearchSummaryPage {
        val q = query.trim()
        if (!ready || q.isEmpty()) return SearchSummaryPage()
        val (result, playlists) = parallel(
            { search3(q, songs = 20, albums = 12, artists = 10) },
            { playlistsMatching(q) },
        )
        val r = result as? JsonObject
        val summaries = listOf(
            SearchSummary(texts.songs, map.songs(rememberAll(r?.arr("song").orEmpty()))),
            SearchSummary(texts.artists, map.artists(r?.arr("artist").orEmpty())),
            SearchSummary(texts.albums, map.albums(r?.arr("album").orEmpty())),
            @Suppress("UNCHECKED_CAST")
            SearchSummary(texts.playlists, (playlists as? List<PlaylistItem>).orEmpty().take(10)),
        ).filter { it.items.isNotEmpty() }
        return SearchSummaryPage(summaries)
    }

    override suspend fun search(query: String, filter: SearchFilter): SearchResult {
        val q = query.trim()
        if (!ready || q.isEmpty()) return SearchResult()
        val kind = when (filter.value) {
            SearchFilter.FILTER_SONG.value -> KindSongs
            SearchFilter.FILTER_ALBUM.value -> KindAlbums
            SearchFilter.FILTER_ARTIST.value -> KindArtists
            SearchFilter.FILTER_FEATURED_PLAYLIST.value, SearchFilter.FILTER_COMMUNITY_PLAYLIST.value -> KindPlaylists
            SearchFilter.FILTER_VIDEO.value -> return SearchResult()
            else -> null
        }
        return searchPage(q, kind, 0)
    }

    override suspend fun searchContinuation(continuation: String): SearchResult {
        val parts = continuation.split('|', limit = 4)
        if (parts.size < 4 || parts[0] != "ndq" || !ready) return SearchResult()
        return searchPage(parts[3], parts[1], parts[2].toIntOrNull() ?: 0)
    }

    private fun searchPage(q: String, kind: String?, offset: Int): SearchResult {
        fun next(count: Int) = if (count >= PageSize) "ndq|$kind|${offset + PageSize}|$q" else null
        return when (kind) {
            KindSongs -> {
                val songs = search3(q, PageSize, 0, 0, offset, kind)?.arr("song").orEmpty()
                SearchResult(map.songs(rememberAll(songs)), next(songs.size))
            }
            KindAlbums -> {
                val albums = search3(q, 0, PageSize, 0, offset, kind)?.arr("album").orEmpty()
                SearchResult(map.albums(albums), next(albums.size))
            }
            KindArtists -> {
                val artists = search3(q, 0, 0, PageSize, offset, kind)?.arr("artist").orEmpty()
                SearchResult(map.artists(artists), next(artists.size))
            }
            KindPlaylists -> SearchResult(playlistsMatching(q))
            else -> {
                val r = search3(q, 20, 10, 8)
                val items: List<CatalogItem> = map.artists(r?.arr("artist").orEmpty()) +
                    map.albums(r?.arr("album").orEmpty()) +
                    map.songs(rememberAll(r?.arr("song").orEmpty()))
                SearchResult(items)
            }
        }
    }

    // ---- home, explore, genres, browse -------------------------------------------------------

    override suspend fun home(continuation: String?, params: String?): HomePage {
        if (!ready || continuation != null) return HomePage()
        Ids.raw(params, Ids.CHIP_PARAM)?.let(Ids::decode)?.let { genre ->
            return HomePage(sections = genreSections(genre), chips = homeChips())
        }
        val t = texts
        val results = parallel(
            { albumList("recent", 15) },
            { randomSongs(20) },
            { albumList("newest", 15) },
            { albumList("frequent", 15) },
            { playlistsRaw() },
            { starred() },
            { albumList("random", 15) },
            { albumList("highest", 15) },
            { genresRaw() },
            { savedQueue() },
        )
        @Suppress("UNCHECKED_CAST")
        fun list(i: Int) = (results[i] as? List<JsonObject>).orEmpty()
        val star = results[5] as? JsonObject
        val starredSongs = rememberAll(star?.arr("song").orEmpty())
        val starredArtists = star?.arr("artist").orEmpty()

        val playlistItems = buildList {
            if (starredSongs.isNotEmpty()) {
                add(map.starredPlaylist(t, starredSongs.size, client.coverUrl(starredSongs.first().str("coverArt"))))
            }
            addAll(list(4).mapNotNull { map.playlist(it, t) })
        }

        fun section(title: String, items: List<CatalogItem>, browse: String?) =
            if (items.isEmpty()) null else HomePage.Section(
                title = title,
                items = items,
                endpoint = browse?.let { BrowseEndpoint(it) },
            )

        // where the last listen stopped, from the current song on, on this or any other device
        @Suppress("UNCHECKED_CAST")
        val resume = (results[9] as? Pair<String?, List<JsonObject>>)?.let { (cur, entries) ->
            val from = entries.indexOfFirst { it.str("id") == cur }.coerceAtLeast(0)
            rememberAll(entries.drop(from))
        }.orEmpty()

        val sections = listOfNotNull(
            section(t.continueListening, map.songs(resume.take(20), Ids.QUEUE), Ids.QUEUE),
            section(t.recentlyPlayed, map.albums(list(0)), Ids.LIST + "recent"),
            section(t.randomMix, map.songs(rememberAll(list(1))), Ids.RANDOM),
            section(t.recentlyAdded, map.albums(list(2)), Ids.LIST + "newest"),
            section(t.yourPlaylists, playlistItems, Ids.PLAYLISTS),
            section(t.mostPlayed, map.albums(list(3)), Ids.LIST + "frequent"),
            section(t.starredSongs, map.songs(starredSongs.take(20), Ids.STARRED), Ids.STARRED),
            section(t.starredAlbums, map.albums(star?.arr("album").orEmpty().take(20)), Ids.LIST + "starred"),
            section(
                if (starredArtists.isNotEmpty()) t.starredArtists else t.artists,
                map.artists(starredArtists.ifEmpty { allArtistsRaw().shuffled().take(15) }),
                Ids.ARTISTS,
            ),
            section(t.discover, map.albums(list(6)), Ids.LIST + "random"),
            section(t.topRated, map.albums(list(7)), Ids.LIST + "highest"),
        )
        @Suppress("UNCHECKED_CAST")
        return HomePage(chips = chipsFrom(results[8] as? List<JsonObject>), sections = sections)
    }

    private fun homeChips(): List<HomePage.Chip> = chipsFrom(genresRaw())

    private fun chipsFrom(genres: List<JsonObject>?): List<HomePage.Chip> =
        genres.orEmpty().take(10).mapNotNull { g ->
            val name = g.str("value") ?: return@mapNotNull null
            HomePage.Chip(title = name, endpoint = BrowseEndpoint(browseId = Ids.GENRE + Ids.encode(name), params = Ids.CHIP_PARAM + Ids.encode(name)))
        }

    private suspend fun genreSections(genre: String): List<HomePage.Section> {
        val (albums, songs) = parallel(
            { albumList("byGenre", 40, "genre" to genre) },
            { client.call("getSongsByGenre", "genre" to genre, "count" to "50").body?.obj("songsByGenre")?.arr("song").orEmpty() },
        )
        val endpoint = BrowseEndpoint(Ids.GENRE + Ids.encode(genre))
        @Suppress("UNCHECKED_CAST")
        return listOfNotNull(
            map.albums(albums as? List<JsonObject> ?: emptyList()).takeIf { it.isNotEmpty() }
                ?.let { HomePage.Section(title = "${texts.albums} · $genre", items = it, endpoint = endpoint) },
            map.songs(rememberAll(songs as? List<JsonObject> ?: emptyList()), Ids.GENRE + Ids.encode(genre)).takeIf { it.isNotEmpty() }
                ?.let { HomePage.Section(title = "${texts.songs} · $genre", items = it, endpoint = endpoint) },
        )
    }

    private fun genreItems(): List<MoodAndGenres.Item> = genresRaw().mapIndexedNotNull { i, g ->
        val name = g.str("value") ?: return@mapIndexedNotNull null
        MoodAndGenres.Item(title = name, stripeColor = GenrePalette[i % GenrePalette.size], endpoint = BrowseEndpoint(Ids.GENRE + Ids.encode(name)))
    }

    override suspend fun explore(): ExplorePage {
        if (!ready) return ExplorePage()
        val (albums, genres) = parallel({ map.albums(albumList("newest", 20)) }, { genreItems() })
        @Suppress("UNCHECKED_CAST")
        return ExplorePage(newReleaseAlbums = albums as? List<AlbumItem> ?: emptyList(), moodAndGenres = genres as? List<MoodAndGenres.Item> ?: emptyList())
    }

    override suspend fun moodAndGenres(): List<MoodAndGenres> {
        if (!ready) return emptyList()
        val items = genreItems()
        return if (items.isEmpty()) emptyList() else listOf(MoodAndGenres(texts.genres, items))
    }

    override suspend fun newReleaseAlbums(): List<AlbumItem> = if (!ready) emptyList() else map.albums(albumList("newest", 30))

    override suspend fun charts(continuation: String?): ChartsPage {
        if (!ready || continuation != null) return ChartsPage()
        val (frequent, newest) = parallel({ map.albums(albumList("frequent", 30)) }, { map.albums(albumList("newest", 30)) })
        @Suppress("UNCHECKED_CAST")
        return ChartsPage(
            sections = listOfNotNull(
                (frequent as? List<AlbumItem>)?.takeIf { it.isNotEmpty() }?.let { ChartsPage.ChartSection(texts.mostPlayed, it, ChartsPage.ChartType.TOP) },
                (newest as? List<AlbumItem>)?.takeIf { it.isNotEmpty() }?.let { ChartsPage.ChartSection(texts.recentlyAdded, it, ChartsPage.ChartType.NEW_RELEASES) },
            ),
        )
    }

    override suspend fun browse(browseId: String, params: String?): BrowseResult {
        if (!ready) return BrowseResult()
        val t = texts
        Ids.raw(browseId, Ids.GENRE)?.let(Ids::decode)?.let { genre ->
            return BrowseResult(title = genre, items = genreSections(genre).map { BrowseResult.Item(it.title, it.items) })
        }
        Ids.raw(browseId, Ids.LIST)?.let { type ->
            val albums = if (type == "starred") starred()?.arr("album").orEmpty() else albumList(type, 120)
            val title = when (type) {
                "recent" -> t.recentlyPlayed
                "newest" -> t.recentlyAdded
                "frequent" -> t.mostPlayed
                "starred" -> t.starredAlbums
                "highest" -> t.topRated
                else -> t.discover
            }
            return BrowseResult(title, listOf(BrowseResult.Item(null, map.albums(albums))))
        }
        return when (browseId) {
            Ids.RANDOM -> BrowseResult(t.randomMix, listOf(BrowseResult.Item(null, map.songs(rememberAll(randomSongs(60))))))
            Ids.QUEUE -> BrowseResult(t.continueListening, listOf(BrowseResult.Item(null, map.songs(rememberAll(savedQueue()?.second.orEmpty()), Ids.QUEUE))))
            Ids.STARRED -> BrowseResult(t.starredSongs, listOf(BrowseResult.Item(null, map.songs(rememberAll(starred()?.arr("song").orEmpty()), Ids.STARRED))))
            Ids.PLAYLISTS -> {
                val star = starred()?.arr("song").orEmpty()
                val items = listOfNotNull(
                    star.takeIf { it.isNotEmpty() }?.let { map.starredPlaylist(t, it.size, client.coverUrl(it.first().str("coverArt"))) },
                ) + playlistsRaw().mapNotNull { map.playlist(it, t) }
                BrowseResult(t.yourPlaylists, listOf(BrowseResult.Item(null, items)))
            }
            Ids.ARTISTS -> {
                val star = starred()?.arr("artist").orEmpty()
                BrowseResult(
                    t.artists,
                    listOfNotNull(
                        star.takeIf { it.isNotEmpty() }?.let { BrowseResult.Item(t.starredArtists, map.artists(it)) },
                        BrowseResult.Item(t.artists, map.artists(allArtistsRaw())),
                    ),
                )
            }
            else -> BrowseResult()
        }
    }

    // ---- artist page ---------------------------------------------------------------------------

    /** splits an artist's releases the way the artist page lays them out: albums first, then singles & EPs */
    private fun groupReleases(albums: List<JsonObject>): Map<String, List<JsonObject>> {
        fun types(a: JsonObject) = a.strings("releaseTypes").map { it.lowercase() }
        val sorted = albums.sortedWith(compareByDescending<JsonObject> { it.int("year") ?: 0 }.thenBy { it.str("name")?.lowercase() })
        val singles = sorted.filter { a -> types(a).any { it == "single" || it == "ep" } }
        val compilations = sorted.filter { a -> a !in singles && (a.bool("isCompilation") == true || "compilation" in types(a)) }
        val main = sorted.filter { it !in singles && it !in compilations }
        return buildMap {
            put(GroupAlbums, main.ifEmpty { compilations })
            put(GroupSingles, singles)
            put(GroupCompilations, if (main.isEmpty()) emptyList() else compilations)
        }
    }

    override suspend fun artist(browseId: String): ArtistPage? {
        val raw = Ids.raw(browseId, Ids.ARTIST) ?: return null
        if (!ready) return null
        val t = texts
        val (artistObj, info) = parallel({ artistRaw(raw) }, { artistInfo(raw) })
        val a = artistObj as? JsonObject ?: return null
        val infoObj = info as? JsonObject
        val name = a.str("name")
        val item = map.artist(a, infoObj?.str("largeImageUrl")) ?: return null

        val releases = groupReleases(a.arr("album"))
        val top = map.songs(topSongsRaw(raw, name, 20), Ids.TOP + raw).take(10)
        val similar = map.artists(infoObj?.arr("similarArtist").orEmpty().filter { it.str("id") != null })
        val albumCount = a.int("albumCount") ?: a.arr("album").size

        val sections = buildList {
            if (top.isNotEmpty()) add(ArtistSection(t.topSongs, top, BrowseEndpoint(Ids.ARTIST_SONGS + raw)))
            releases[GroupAlbums]?.takeIf { it.isNotEmpty() }?.let {
                add(ArtistSection(t.albums, map.albums(it), BrowseEndpoint(Ids.ARTIST_ALBUMS + GroupAlbums + "_" + raw)))
            }
            releases[GroupSingles]?.takeIf { it.isNotEmpty() }?.let {
                add(ArtistSection(t.singles, map.albums(it), BrowseEndpoint(Ids.ARTIST_ALBUMS + GroupSingles + "_" + raw)))
            }
            releases[GroupCompilations]?.takeIf { it.isNotEmpty() }?.let {
                add(ArtistSection(t.compilations, map.albums(it), BrowseEndpoint(Ids.ARTIST_ALBUMS + GroupCompilations + "_" + raw)))
            }
            if (similar.isNotEmpty()) add(ArtistSection(t.similarArtists, similar, BrowseEndpoint(Ids.SIMILAR + raw)))
        }
        return ArtistPage(
            artist = item,
            sections = sections,
            description = plainText(infoObj?.str("biography")),
            subscriberCountText = t.albumCount(albumCount),
            subscribed = a.str("starred") != null,
        )
    }

    override suspend fun artistItems(endpoint: BrowseEndpoint): ArtistItemsPage? {
        if (!ready) return null
        val t = texts
        val id = endpoint.browseId
        Ids.raw(id, Ids.ARTIST_SONGS)?.let { raw ->
            return ArtistItemsPage(t.allSongsBy, map.songs(artistAllSongsRaw(raw), Ids.ARTIST_SONGS + raw))
        }
        Ids.raw(id, Ids.TOP)?.let { raw ->
            val name = artistRaw(raw)?.str("name")
            return ArtistItemsPage(t.topSongs, map.songs(topSongsRaw(raw, name, 50), Ids.TOP + raw))
        }
        Ids.raw(id, Ids.SIMILAR)?.let { raw ->
            return ArtistItemsPage(t.similarArtists, map.artists(artistInfo(raw)?.arr("similarArtist").orEmpty().filter { it.str("id") != null }))
        }
        Ids.raw(id, Ids.ARTIST_ALBUMS)?.let { rest ->
            val group = rest.substringBefore('_')
            val raw = rest.substringAfter('_')
            val list = groupReleases(artistRaw(raw)?.arr("album").orEmpty())[group].orEmpty()
            val title = when (group) {
                GroupSingles -> t.singles
                GroupCompilations -> t.compilations
                else -> t.albums
            }
            return ArtistItemsPage(title, map.albums(list))
        }
        return null
    }

    override suspend fun artistItemsContinuation(continuation: String): ArtistItemsContinuationPage? = null

    override suspend fun channelId(browseId: String): String? = browseId.takeIf { it.startsWith(Ids.ARTIST) }

    // ---- album page ----------------------------------------------------------------------------

    override suspend fun album(browseId: String, withSongs: Boolean): AlbumPage? {
        val raw = Ids.raw(browseId, Ids.ALBUM) ?: return null
        if (!ready) return null
        val (albumObj, info) = parallel(
            { albumRaw(raw) },
            { client.call("getAlbumInfo2", "id" to raw).body?.obj("albumInfo") },
        )
        val a = albumObj as? JsonObject ?: return null
        val item = map.album(a) ?: return null
        val songs = map.songs(rememberAll(a.arr("song")), item.playlistId)
        return AlbumPage(
            album = item,
            songs = if (withSongs) songs else emptyList(),
            description = plainText((info as? JsonObject)?.str("notes")),
        )
    }

    override suspend fun albumSongs(playlistId: String): List<SongItem> {
        val raw = Ids.raw(playlistId, Ids.ALBUM) ?: return emptyList()
        if (!ready) return emptyList()
        return map.songs(rememberAll(albumRaw(raw)?.arr("song").orEmpty()), playlistId)
    }

    // ---- playlists and lists that play -------------------------------------------------------

    /** a list's title and songs, for anything Mochy can play as a list (album, playlist, starred, top songs, radio…) */
    private fun listSongs(listId: String, seedSong: String? = null): Pair<String?, List<SongItem>>? {
        val t = texts
        Ids.raw(listId, Ids.ALBUM)?.let { raw ->
            val a = albumRaw(raw) ?: return null
            return a.str("name") to map.songs(rememberAll(a.arr("song")), listId)
        }
        Ids.raw(listId, Ids.PLAYLIST)?.let { raw ->
            val p = client.call("getPlaylist", "id" to raw).body?.obj("playlist") ?: return null
            return p.str("name") to map.songs(rememberAll(p.arr("entry")), listId)
        }
        Ids.raw(listId, Ids.TOP)?.let { raw ->
            val name = artistRaw(raw)?.str("name")
            return t.topSongs to map.songs(topSongsRaw(raw, name, 50), listId)
        }
        Ids.raw(listId, Ids.ARTIST_SONGS)?.let { raw ->
            return t.allSongsBy to map.songs(artistAllSongsRaw(raw), listId)
        }
        Ids.raw(listId, Ids.ARTIST_RADIO)?.let { raw ->
            val name = artistRaw(raw)?.str("name") ?: t.radio
            return t.radioOf(name) to map.songs(rememberAll(similarSongs(raw, 50)), null)
        }
        Ids.raw(listId, Ids.GENRE)?.let(Ids::decode)?.let { genre ->
            val songs = client.call("getSongsByGenre", "genre" to genre, "count" to "100").body?.obj("songsByGenre")?.arr("song").orEmpty()
            return genre to map.songs(rememberAll(songs), listId)
        }
        return when (listId) {
            Ids.STARRED, "LM", "VLLM" -> t.starredSongs to map.songs(rememberAll(starred()?.arr("song").orEmpty()), Ids.STARRED)
            Ids.RANDOM -> t.randomMix to map.songs(rememberAll(randomSongs(50)), null)
            Ids.QUEUE -> t.continueListening to map.songs(rememberAll(savedQueue()?.second.orEmpty()), Ids.QUEUE)
            else -> {
                // YouTube-style radio ids ("RDAMVM" + song) that Mochy builds itself
                val seed = seedSong ?: listId.removePrefix("RDAMVM").takeIf { listId.startsWith("RDAMVM") }
                seed?.let { radio(it) }
            }
        }
    }

    /** a song and the ones Navidrome thinks sound like it (or a shuffle of the library when it has no idea) */
    private fun radio(songId: String): Pair<String?, List<SongItem>>? {
        val raw = Ids.raw(songId, Ids.SONG) ?: return null
        val seed = songRaw(raw)
        val similar = similarSongs(raw, 50).ifEmpty { randomSongs(40) }
        val list = listOfNotNull(seed) + similar.filter { it.str("id") != raw }
        return (seed?.str("title")?.let(texts::radioOf) ?: texts.radio) to map.songs(rememberAll(list), null)
    }

    override suspend fun playlist(playlistId: String): PlaylistPage? {
        if (!ready) return null
        val t = texts
        Ids.raw(playlistId, Ids.PLAYLIST)?.let { raw ->
            val p = client.call("getPlaylist", "id" to raw).body?.obj("playlist") ?: return null
            val item = map.playlist(p, t) ?: return null
            return PlaylistPage(playlist = item, songs = map.songs(rememberAll(p.arr("entry")), playlistId))
        }
        val (title, songs) = listSongs(playlistId) ?: return null
        val id = if (playlistId == "LM" || playlistId == "VLLM") Ids.STARRED else playlistId
        val item = if (id == Ids.STARRED) {
            map.starredPlaylist(t, songs.size, songs.firstOrNull()?.thumbnail)
        } else {
            PlaylistItem(
                id = id,
                title = title ?: "Navidrome",
                songCountText = t.songCount(songs.size),
                thumbnail = songs.firstOrNull()?.thumbnail,
                playEndpoint = WatchEndpoint(playlistId = id),
                shuffleEndpoint = WatchEndpoint(playlistId = id, params = Mapper.ShuffleParams),
            )
        }
        return PlaylistPage(playlist = item, songs = songs)
    }

    override suspend fun playlistContinuation(continuation: String): PlaylistContinuationPage? = null

    // ---- queue, radio, related -----------------------------------------------------------------

    override suspend fun next(endpoint: WatchEndpoint, continuation: String?): NextResult? {
        if (!ready) return null
        if (continuation == ContinueRandom) {
            return NextResult(items = map.songs(rememberAll(randomSongs(25))), continuation = ContinueRandom, endpoint = endpoint)
        }
        val videoId = endpoint.videoId?.takeIf { it.startsWith(Ids.SONG) }
        val pid = endpoint.playlistId
        val fromList = pid?.let { listSongs(it, videoId) }
        val (title, listed) = fromList ?: videoId?.let { radio(it) } ?: return null
        val isRadio = fromList == null || pid == Ids.RANDOM || pid?.startsWith("RD") == true || pid?.startsWith(Ids.ARTIST_RADIO) == true
        // the tapped song always plays, even when the list changed since it was shown
        val missing = videoId?.takeIf { v -> listed.none { it.id == v } }
            ?.let { Ids.raw(it, Ids.SONG) }?.let(::songRaw)?.let { map.song(it, pid) }
        val base = if (missing != null) listOf(missing) + listed else listed
        var songs = base
        if (endpoint.params == Mapper.ShuffleParams) {
            songs = base.shuffled()
            // a shuffle started from one song still begins with that song
            videoId?.let { v -> songs.firstOrNull { it.id == v }?.let { first -> songs = listOf(first) + songs.filter { it.id != v } } }
        }
        val index = videoId?.let { v -> songs.indexOfFirst { it.id == v } }?.takeIf { it >= 0 }
            ?: endpoint.index?.takeIf { it in songs.indices } ?: 0
        val current = songs.getOrNull(index)
        tracker.queueChanged(songs.mapNotNull { Ids.raw(it.id, Ids.SONG) })
        return NextResult(
            title = title,
            items = songs,
            currentIndex = index,
            relatedEndpoint = current?.let { Ids.raw(it.id, Ids.SONG) }?.let { BrowseEndpoint(Ids.RELATED + it) },
            // radios never end: when they run out, more songs from the library follow
            continuation = if (isRadio) ContinueRandom else null,
            endpoint = endpoint,
        )
    }

    override suspend fun related(endpoint: BrowseEndpoint): RelatedPage? {
        val raw = Ids.raw(endpoint.browseId, Ids.RELATED) ?: return null
        if (!ready) return null
        val song = songRaw(raw) ?: return null
        val artistRawId = song.str("artistId")
        val (similar, artistObj, info) = parallel(
            { similarSongs(raw, 20) },
            { artistRawId?.let(::artistRaw) },
            { artistRawId?.let(::artistInfo) },
        )
        @Suppress("UNCHECKED_CAST")
        return RelatedPage(
            songs = map.songs(rememberAll(similar as? List<JsonObject> ?: emptyList())),
            albums = map.albums((artistObj as? JsonObject)?.arr("album").orEmpty()).filter { it.id != song.str("albumId")?.let(Ids::album) },
            artists = map.artists((info as? JsonObject)?.arr("similarArtist").orEmpty().filter { it.str("id") != null }),
        )
    }

    override suspend fun queue(videoIds: List<String>?, playlistId: String?): List<SongItem> {
        if (!ready) return emptyList()
        if (!videoIds.isNullOrEmpty()) {
            val raws = videoIds.mapNotNull { Ids.raw(it, Ids.SONG) }.take(300)
            return coroutineScope {
                raws.map { r -> async(Dispatchers.IO) { runCatching { songRaw(r) }.getOrNull() } }.awaitAll()
            }.filterNotNull().let { map.songs(it, playlistId) }
        }
        return playlistId?.let { listSongs(it)?.second }.orEmpty()
    }

    override suspend fun mediaInfo(videoId: String): MediaInfo? {
        val raw = Ids.raw(videoId, Ids.SONG) ?: return null
        if (!ready) return null
        val s = songRaw(raw) ?: return null
        return MediaInfo(
            videoId = videoId,
            title = s.str("title"),
            author = s.str("artist"),
            authorId = s.str("artistId")?.let(Ids::artist),
            description = s.str("comment"),
            uploadDate = s.int("year")?.takeIf { it > 0 }?.toString(),
            viewCount = s.int("playCount"),
        )
    }

    // ---- streaming (as the catalog) -----------------------------------------------------------

    private fun qualityFor(metered: Boolean, appQuality: String): String {
        val wifi = host.storage.get(FieldQuality)?.takeIf { it in QualityIds } ?: QRaw
        val mobile = host.storage.get(FieldMobileQuality)?.takeIf { it == QSame || it in QualityIds } ?: QSame
        var chosen = if (metered && mobile != QSame) mobile else wifi
        // Mochy's own "Low" quality / data saver wins over lossless
        if (appQuality == "LOW" && (chosen == QRaw || chosen == QFlac)) chosen = QMp3_128
        return chosen
    }

    private data class Plan(val params: List<Pair<String, String>>, val mime: String?, val codec: String, val label: String, val kbps: Int?)

    private fun plan(song: JsonObject, quality: String): Plan {
        val suffix = song.str("suffix")?.lowercase()
        val sampleRate = song.int("samplingRate")
        val bitDepth = song.int("bitDepth")
        return when (quality) {
            QFlac -> Plan(listOf("format" to "flac"), "audio/flac", "FLAC", losslessLabel("FLAC", bitDepth, sampleRate), song.int("bitRate"))
            QOpus -> Plan(listOf("format" to "opus", "maxBitRate" to "192"), "audio/ogg", "OPUS", "Opus 192", 192)
            QMp3_320 -> Plan(listOf("format" to "mp3", "maxBitRate" to "320"), "audio/mpeg", "MP3", "MP3 320", 320)
            QMp3_128 -> Plan(listOf("format" to "mp3", "maxBitRate" to "128"), "audio/mpeg", "MP3", "MP3 128", 128)
            else -> {
                val codec = suffix?.uppercase() ?: "AUDIO"
                Plan(listOf("format" to "raw"), song.str("contentType") ?: mimeFor(suffix), codec, losslessLabel(codec, bitDepth, sampleRate), song.int("bitRate"))
            }
        }
    }

    override suspend fun resolveAudioStream(
        videoId: String,
        playlistId: String?,
        quality: String,
        networkMetered: Boolean,
        preferVideo: Boolean,
        preferStudio: Boolean,
        preferMp4: Boolean,
    ): BackendAudioStream? {
        val raw = Ids.raw(videoId, Ids.SONG) ?: return null
        if (!client.hasCredentials) return null
        val song = songRaw(raw) ?: return null
        val q = qualityFor(networkMetered, quality)
        val p = plan(song, q)
        val url = client.url("stream", listOf("id" to raw) + p.params) ?: return null
        tracker.streamAsked(raw, song.int("duration"))
        return BackendAudioStream(
            streamUrl = url,
            mimeType = p.mime ?: "audio/mpeg",
            bitrate = (p.kbps ?: 0) * 1000,
            sampleRate = if (q == QRaw || q == QFlac) song.int("samplingRate") else null,
            contentLength = if (q == QRaw) song.long("size") else null,
            durationSec = song.int("duration"),
            expiresInSeconds = 12 * 60 * 60,
            clientName = "Navidrome · ${p.label}",
            headers = mapOf("User-Agent" to SubsonicClient.UserAgent),
            title = song.str("title"),
            author = song.str("artist"),
            thumbnailUrl = client.coverUrl(song.str("coverArt")),
        )
    }

    // ---- library and two-way writes -----------------------------------------------------------

    override suspend fun library(browseId: String, tabIndex: Int): LibraryPage? {
        if (!ready) return null
        val t = texts
        val items: List<CatalogItem> = when (browseId) {
            "FEmusic_liked_videos", "FEmusic_library_privately_owned_tracks", "LM", "VLLM" ->
                map.songs(rememberAll(starred()?.arr("song").orEmpty()), Ids.STARRED)
            "FEmusic_liked_albums", "FEmusic_library_privately_owned_releases" -> map.albums(starred()?.arr("album").orEmpty())
            "FEmusic_library_corpus_artists", "FEmusic_library_corpus_track_artists", "FEmusic_library_privately_owned_artists" ->
                map.artists(starred()?.arr("artist").orEmpty())
            "FEmusic_liked_playlists" -> playlistsRaw().mapNotNull { map.playlist(it, t) }
            else -> return null
        }
        return LibraryPage(items = items)
    }

    override suspend fun libraryContinuation(continuation: String): LibraryContinuationPage? = null

    private fun star(on: Boolean, vararg params: Pair<String, String>): Boolean =
        client.call(if (on) "star" else "unstar", *params).ok

    override suspend fun likeVideo(videoId: String, like: Boolean): Boolean =
        Ids.raw(videoId, Ids.SONG)?.let { star(like, "id" to it) } ?: false

    override suspend fun toggleSongLibrary(songId: String, addToLibrary: Boolean): Boolean = likeVideo(songId, addToLibrary)

    override suspend fun subscribeChannel(channelId: String, subscribe: Boolean): Boolean =
        Ids.raw(channelId, Ids.ARTIST)?.let { star(subscribe, "artistId" to it) } ?: false

    override suspend fun likePlaylist(playlistId: String, like: Boolean): Boolean =
        Ids.raw(playlistId, Ids.ALBUM)?.let { star(like, "albumId" to it) } ?: false

    override suspend fun createPlaylist(title: String): String? {
        if (!ready || title.isBlank()) return null
        val r = client.call("createPlaylist", "name" to title.trim())
        if (!r.ok) return null
        val id = r.body?.obj("playlist")?.str("id")
            ?: playlistsRaw().lastOrNull { it.str("name") == title.trim() }?.str("id")
        return id?.let(Ids::playlist)
    }

    override suspend fun renamePlaylist(playlistId: String, name: String): Boolean =
        Ids.raw(playlistId, Ids.PLAYLIST)?.let { client.call("updatePlaylist", "playlistId" to it, "name" to name.trim()).ok } ?: false

    override suspend fun deletePlaylist(playlistId: String): Boolean =
        Ids.raw(playlistId, Ids.PLAYLIST)?.let { client.call("deletePlaylist", "id" to it).ok } ?: false

    override suspend fun addToPlaylist(playlistId: String, videoId: String): Boolean = addVideosToPlaylist(playlistId, listOf(videoId))

    override suspend fun addVideosToPlaylist(playlistId: String, videoIds: List<String>): Boolean {
        val raw = Ids.raw(playlistId, Ids.PLAYLIST) ?: return false
        val songs = videoIds.mapNotNull { Ids.raw(it, Ids.SONG) }
        if (songs.isEmpty()) return false
        return client.call("updatePlaylist", listOf("playlistId" to raw) + songs.map { "songIdToAdd" to it }).ok
    }

    override suspend fun addVideosToPlaylistWithSetVideoIds(playlistId: String, videoIds: List<String>): List<Pair<String, String>> =
        if (addVideosToPlaylist(playlistId, videoIds)) videoIds.map { it to it } else emptyList()

    override suspend fun removeFromPlaylist(playlistId: String, videoId: String, setVideoId: String): Boolean {
        val raw = Ids.raw(playlistId, Ids.PLAYLIST) ?: return false
        val song = Ids.raw(videoId, Ids.SONG) ?: Ids.raw(setVideoId, Ids.SONG) ?: return false
        val entries = client.call("getPlaylist", "id" to raw).body?.obj("playlist")?.arr("entry").orEmpty()
        val index = entries.indexOfFirst { it.str("id") == song }.takeIf { it >= 0 } ?: return false
        return client.call("updatePlaylist", "playlistId" to raw, "songIndexToRemove" to index.toString()).ok
    }

    // ---- as an audio source for songs from other catalogs --------------------------------------

    private fun findSong(track: TrackQuery): JsonObject? {
        Ids.raw(track.videoId, Ids.SONG)?.let { raw -> return songRaw(raw) }
        val key = "${track.title.lowercase()}|${track.artists.joinToString(",").lowercase()}|${track.durationMs?.div(5000)}"
        matchCache[key]?.let { return songRaw(it) }
        missCache[key]?.let { if (System.currentTimeMillis() - it < 15 * 60_000L) return null }
        val cleanTitle = track.title.replace(Regex("""\s*[\[(].*?[\])]"""), "").trim().ifBlank { track.title }
        val lead = track.artists.firstOrNull().orEmpty()
        var best: JsonObject? = null
        var bestScore = 0f
        for (q in listOf("$cleanTitle $lead".trim(), cleanTitle).distinct()) {
            val songs = search3(q, 15, 0, 0)?.arr("song").orEmpty()
            for (s in songs) {
                remember(s)
                val score = TrackMatcher.score(track, catalogTrack(s))
                if (score > bestScore) { best = s; bestScore = score }
            }
            if (bestScore >= 0.82f) break
        }
        val found = best?.takeIf { bestScore >= 0.68f }
        if (found != null) {
            if (matchCache.size > 500) matchCache.clear()
            found.str("id")?.let { matchCache[key] = it }
        } else {
            if (missCache.size > 500) missCache.clear()
            missCache[key] = System.currentTimeMillis()
        }
        return found
    }

    private fun catalogTrack(s: JsonObject) = CatalogTrack(
        id = s.str("id").orEmpty(),
        title = s.str("title").orEmpty(),
        artist = s.str("artist").orEmpty(),
        album = s.str("album"),
        durationMs = s.long("duration")?.takeIf { it > 0 }?.times(1000),
    )

    override suspend fun resolve(track: TrackQuery, picks: Map<String, String>): ResolveResult = resolveSource(track) {}

    override suspend fun diagnose(track: TrackQuery, picks: Map<String, String>, report: (DiagnosticStep) -> Unit): ResolveResult {
        report(DiagnosticStep("Server", null, "Conectando con ${client.hostLabel}…"))
        val state = verifyAccount()
        if (state !is AccountState.SignedIn) {
            val why = (state as? AccountState.Expired)?.reason ?: "Rellena Server URL, Username y Password"
            report(DiagnosticStep("Server", false, why))
            return ResolveResult.Unavailable(why)
        }
        report(DiagnosticStep("Server", true, state.label))
        return resolveSource(track, report)
    }

    private fun resolveSource(track: TrackQuery, report: (DiagnosticStep) -> Unit): ResolveResult {
        if (!client.hasCredentials) return ResolveResult.Unavailable("Configura tu servidor Navidrome primero")
        report(DiagnosticStep("Search", null, "Buscando \"${track.title}\"…"))
        val s = findSong(track) ?: run {
            report(DiagnosticStep("Search", false, "No está en tu Navidrome"))
            return ResolveResult.NotFound("No está en tu Navidrome")
        }
        val raw = s.str("id") ?: return ResolveResult.NotFound("No está en tu Navidrome")
        val confidence = if (track.videoId == Ids.song(raw)) 1f else TrackMatcher.score(track, catalogTrack(s)).coerceAtLeast(0.7f)
        report(DiagnosticStep("Search", true, "${s.str("title")} - ${s.str("artist")} (${(confidence * 100).toInt()}%)"))
        val q = qualityFor(metered = false, appQuality = "AUTO")
        val p = plan(s, q)
        val url = client.url("stream", listOf("id" to raw) + p.params) ?: return ResolveResult.Unavailable("Falta la URL del servidor")
        report(DiagnosticStep("Stream", true, p.label))
        return ResolveResult.Found(
            SourceStream(
                url = url,
                format = StreamFormat.Progressive,
                headers = mapOf("User-Agent" to SubsonicClient.UserAgent),
                sourceLabel = "Navidrome",
                qualityLabel = p.label,
                matched = MatchedTrack(
                    id = Ids.song(raw),
                    title = s.str("title").orEmpty(),
                    artist = s.str("artist").orEmpty(),
                    album = s.str("album"),
                    durationMs = s.long("duration")?.times(1000),
                    confidence = confidence,
                ),
                codec = p.codec,
                sampleRateHz = if (q == QRaw || q == QFlac) s.int("samplingRate") else null,
            ),
        )
    }

    // ---- lyrics --------------------------------------------------------------------------------

    override suspend fun lyrics(track: TrackQuery): String? {
        if (!ready) return null
        val song = runCatching { findSong(track) }.getOrNull()
        val raw = song?.str("id")
        if (raw != null) {
            val list = client.call("getLyricsBySongId", "id" to raw).body?.obj("lyricsList")?.arr("structuredLyrics").orEmpty()
            val pick = list.firstOrNull { it.bool("synced") == true } ?: list.firstOrNull()
            pick?.let(::toLrc)?.let { return it }
        }
        val artist = song?.str("artist") ?: track.artists.firstOrNull() ?: return null
        val title = song?.str("title") ?: track.title
        return client.call("getLyrics", "artist" to artist, "title" to title).body?.obj("lyrics")?.str("value")
    }

    private fun toLrc(structured: JsonObject): String? {
        val lines = structured.arr("line")
        if (lines.isEmpty()) return null
        val synced = structured.bool("synced") == true
        val offset = structured.long("offset") ?: 0L
        return lines.joinToString("\n") { line ->
            val text = line.str("value").orEmpty()
            val start = line.long("start")
            if (synced && start != null) {
                val ms = (start - offset).coerceAtLeast(0)
                "[%02d:%02d.%02d]%s".format(ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10, text)
            } else {
                text
            }
        }.takeIf { it.isNotBlank() }
    }

    companion object {
        const val Id = "navidrometotal"
        const val Version = "1.1.0"

        const val FieldServer = "server_url"
        const val FieldUser = "username"
        const val FieldPass = "password"
        const val FieldAuth = "auth_mode"
        const val FieldQuality = "stream_quality"
        const val FieldMobileQuality = "mobile_quality"
        const val FieldScrobble = "scrobble"
        private const val KeyExpired = "expired"

        const val QRaw = "raw"
        const val QFlac = "flac"
        const val QOpus = "opus192"
        const val QMp3_320 = "mp3_320"
        const val QMp3_128 = "mp3_128"
        const val QSame = "same"

        private val QualityOptions = listOf(
            StreamOption(QRaw, "Original / Lossless", "El archivo tal cual está en el servidor (FLAC, ALAC, hi-res…)"),
            StreamOption(QFlac, "FLAC", "El servidor lo convierte a FLAC"),
            StreamOption(QOpus, "Opus 192", "Gasta poco y suena muy bien"),
            StreamOption(QMp3_320, "MP3 320", "MP3 de alta calidad"),
            StreamOption(QMp3_128, "MP3 128", "Ahorro de datos"),
        )
        private val QualityIds = QualityOptions.map { it.id }.toSet()

        private const val KindSongs = "songs"
        private const val KindAlbums = "albums"
        private const val KindArtists = "artists"
        private const val KindPlaylists = "playlists"
        private const val PageSize = 40

        private const val GroupAlbums = "albums"
        private const val GroupSingles = "singles"
        private const val GroupCompilations = "comp"
        private const val MaxAlbumsForAllSongs = 25

        private const val ContinueRandom = "ndc_random"

        private val GenrePalette = longArrayOf(
            0xFF3478F6L, 0xFF00C7BEL, 0xFF5856D6L, 0xFFFF9500L,
            0xFF30D158L, 0xFFAF52DEL, 0xFFFF2D55L, 0xFF64D2FFL,
            0xFFE67E22L, 0xFFD9383AL, 0xFF27856AL, 0xFF8D67ABL,
        )

        private fun mimeFor(suffix: String?): String = when (suffix) {
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "m4a", "aac", "alac", "mp4" -> "audio/mp4"
            "ogg", "oga", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            "wv" -> "audio/x-wavpack"
            "dsf", "dff" -> "audio/x-dsf"
            else -> "audio/mpeg"
        }

        internal fun losslessLabel(codec: String, bitDepth: Int?, sampleRate: Int?): String {
            val parts = mutableListOf(codec)
            if (bitDepth != null && bitDepth > 0) parts += "$bitDepth-bit"
            if (sampleRate != null && sampleRate > 0) {
                parts += if (sampleRate % 1000 == 0) "${sampleRate / 1000} kHz" else "%.1f kHz".format(sampleRate / 1000.0)
            }
            return parts.joinToString(" ")
        }
    }
}
