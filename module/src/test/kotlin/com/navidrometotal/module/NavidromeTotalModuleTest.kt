package com.navidrometotal.module

import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.CatalogSessionConfig
import com.mochyy.mochymusic.module.ResolveResult
import com.mochyy.mochymusic.module.TrackQuery
import com.mochyy.mochymusic.module.bridge.BridgedModule
import com.mochyy.mochymusic.module.bridge.ModuleSide
import com.mochyy.mochymusic.module.catalog.AlbumItem
import com.mochyy.mochymusic.module.catalog.ArtistItem
import com.mochyy.mochymusic.module.catalog.BrowseEndpoint
import com.mochyy.mochymusic.module.catalog.CatalogLocale
import com.mochyy.mochymusic.module.catalog.PlaylistItem
import com.mochyy.mochymusic.module.catalog.SearchFilter
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavidromeTotalModuleTest {

    private fun connected(): Pair<NavidromeTotalModule, FakeNavidrome> {
        val host = FakeNavidrome()
        val m = NavidromeTotalModule()
        m.attach(host)
        m.onFields(mapOf("server_url" to "music.example.com/app/", "username" to "axel", "password" to "secreto"))
        m.configureSession(CatalogSessionConfig(locale = CatalogLocale("ES", "es")))
        return m to host
    }

    @Test fun `no account until the fields are filled`() {
        val m = NavidromeTotalModule().apply { attach(FakeNavidrome()) }
        assertEquals(AccountState.SignedOut, m.accountState())
        runBlocking { assertTrue(m.home(null, null).sections.isEmpty()) }
    }

    @Test fun `server url is cleaned and the account verifies`() = runBlocking {
        val (m, host) = connected()
        assertEquals("https://music.example.com", host.saved["server_url"])
        val state = m.verifyAccount()
        assertTrue(state is AccountState.SignedIn)
        assertEquals("axel @ music.example.com", (state as AccountState.SignedIn).label)
        // the password never travels, only a token and its salt
        val ping = host.calls.first { it.first == "ping" }.second
        assertNull(ping["p"])
        assertEquals(SubsonicClient.md5("secreto" + ping["s"]!!.first()), ping["t"]!!.first())
    }

    @Test fun `links stay the same so covers and songs cache`() = runBlocking {
        val (m, _) = connected()
        val a = m.album("nda_al1", true)!!.album.thumbnail
        val b = m.album("nda_al1", true)!!.album.thumbnail
        assertEquals(a, b)
        assertTrue(a.contains("/rest/getCoverArt.view"))
    }

    @Test fun `album page lists every song so one can be picked`() = runBlocking {
        val (m, _) = connected()
        val page = m.album("nda_al1", true)!!
        assertEquals("Primer Disco", page.album.title)
        assertEquals(listOf("nds_s1", "nds_s2"), page.songs.map { it.id })
        assertEquals("ndr_ar1", page.album.artists!!.single().id)
        assertEquals("nda_al1", page.songs.first().album!!.id)
        // playing a song from the album keeps going through the album
        assertEquals("nda_al1", page.songs.first().endpoint!!.playlistId)
        assertEquals("Un gran disco.", page.description)
        assertNull(m.album("dQw4w9WgXcQ", true))
    }

    @Test fun `artist page has top songs, albums, singles and similar artists`() = runBlocking {
        val (m, _) = connected()
        val page = m.artist("ndr_ar1")!!
        assertEquals("Banda", page.artist.title)
        assertEquals(true, page.subscribed)
        assertEquals("Banda de prueba.", page.description)
        val titles = page.sections.map { it.title }
        assertEquals(listOf("Canciones populares", "Álbumes", "Sencillos y EP", "Artistas similares"), titles)
        // Mochy recognises the top songs shelf by songs that know their album
        val top = page.sections[0].items.filterIsInstance<SongItem>()
        assertTrue(top.isNotEmpty() && top.all { it.album != null })
        assertEquals("nds_s1", top.first().id) // most played first when Last.fm has nothing
        assertEquals(listOf("nda_al1"), page.sections[1].items.map { it.id })
        assertEquals(listOf("nda_al2"), page.sections[2].items.map { it.id })
        assertEquals(listOf("ndr_ar2"), page.sections[3].items.map { it.id })
        val more = m.artistItems(page.sections[1].moreEndpoint!!)!!
        assertEquals(listOf("nda_al1"), more.items.map { it.id })
        val allSongs = m.artistItems(page.sections[0].moreEndpoint!!)!!
        assertEquals(setOf("nds_s1", "nds_s2", "nds_s3"), allSongs.items.map { it.id }.toSet())
    }

    @Test fun `search finds songs, albums and artists that open their pages`() = runBlocking {
        val (m, _) = connected()
        val summary = m.searchSummary("banda")
        assertEquals(listOf("Canciones", "Artistas", "Álbumes"), summary.summaries.map { it.title })
        assertEquals("Playlists", m.searchSummary("lista").summaries.last().title)
        val artists = m.search("banda", SearchFilter.FILTER_ARTIST).items
        assertTrue(artists.single() is ArtistItem)
        val albums = m.search("banda", SearchFilter.FILTER_ALBUM).items
        assertEquals("nda_al1", (albums.single() as AlbumItem).browseId)
        val songs = m.search("banda", SearchFilter.FILTER_SONG)
        assertEquals(3, songs.items.size)
        assertNull(songs.continuation)
        val feat = songs.items.filterIsInstance<SongItem>().first { it.id == "nds_s3" }
        assertEquals(listOf("ndr_ar1", "ndr_ar2"), feat.artists.map { it.id })
    }

    @Test fun `home has shelves, playlists and genre chips`() = runBlocking {
        val (m, _) = connected()
        val home = m.home(null, null)
        val titles = home.sections.map { it.title }
        assertTrue("Escuchado recientemente" in titles)
        assertTrue("Tus playlists" in titles)
        val playlists = home.sections.first { it.title == "Tus playlists" }.items
        assertEquals(listOf("ndx_starred", "ndp_pl1"), playlists.map { it.id })
        assertEquals(listOf("Rock", "Pop"), home.chips!!.map { it.title })
        val rock = m.home(null, home.chips!!.first().endpoint!!.params)
        assertTrue(rock.sections.isNotEmpty())
        val browse = m.browse(home.sections.first().endpoint!!.browseId, null)
        assertTrue(browse.items.single().items.isNotEmpty())
    }

    @Test fun `playlists and starred songs open`() = runBlocking {
        val (m, _) = connected()
        val pl = m.playlist("ndp_pl1")!!
        assertEquals("Mi lista", pl.playlist.title)
        assertTrue(pl.playlist.isEditable)
        assertEquals(listOf("nds_s2", "nds_s1"), pl.songs.map { it.id })
        val starred = m.playlist("ndx_starred")!!
        assertEquals(listOf("nds_s1"), starred.songs.map { it.id })
    }

    @Test fun `queue follows the album and radio never runs dry`() = runBlocking {
        val (m, _) = connected()
        val inAlbum = m.next(WatchEndpoint(videoId = "nds_s2", playlistId = "nda_al1"), null)!!
        assertEquals(listOf("nds_s1", "nds_s2"), inAlbum.items.map { it.id })
        assertEquals(1, inAlbum.currentIndex)
        assertNull(inAlbum.continuation)
        val radio = m.next(WatchEndpoint(videoId = "nds_s1"), null)!!
        assertEquals("nds_s1", radio.items.first().id)
        assertNotNull(radio.continuation)
        assertTrue(m.next(WatchEndpoint(), radio.continuation)!!.items.isNotEmpty())
        // Mochy's own "RDAMVM" radio id
        assertEquals("nds_s1", m.next(WatchEndpoint(videoId = "nds_s1", playlistId = "RDAMVMnds_s1"), null)!!.items.first().id)
        // a song that is no longer in the list still plays first
        val gone = m.next(WatchEndpoint(videoId = "nds_s3", playlistId = "nda_al1"), null)!!
        assertEquals("nds_s3", gone.items[gone.currentIndex!!].id)
    }

    @Test fun `streams pick the chosen quality`() = runBlocking {
        val (m, host) = connected()
        val raw = m.resolveAudioStream("nds_s1", null, "AUTO", false, false, false, false)!!
        assertTrue(raw.streamUrl.contains("/rest/stream.view") && raw.streamUrl.contains("format=raw"))
        assertEquals("audio/flac", raw.mimeType)
        assertEquals(12345678L, raw.contentLength)
        assertEquals(44100, raw.sampleRate)
        // asking for a stream is not a listen yet (it may be a download): nothing is counted straight away
        assertEquals(0, host.calls.count { it.first == "scrobble" && it.second["submission"] == listOf("true") })

        m.onFields(mapOf("mobile_quality" to "opus192"))
        val mobile = m.resolveAudioStream("nds_s1", null, "AUTO", true, false, false, false)!!
        assertTrue(mobile.streamUrl.contains("format=opus") && mobile.streamUrl.contains("maxBitRate=192"))
        val low = m.resolveAudioStream("nds_s1", null, "LOW", false, false, false, false)!!
        assertTrue(low.streamUrl.contains("format=mp3") && low.streamUrl.contains("maxBitRate=128"))
        assertNull(m.resolveAudioStream("dQw4w9WgXcQ", null, "AUTO", false, false, false, false))
    }

    @Test fun `songs from other catalogs can play from navidrome`() = runBlocking {
        val (m, _) = connected()
        val r = m.resolve(TrackQuery(title = "Dos", artists = listOf("Banda"), durationMs = 180_000), emptyMap())
        assertTrue(r is ResolveResult.Found)
        assertEquals("nds_s2", (r as ResolveResult.Found).stream.matched.id)
    }

    @Test fun `synced lyrics come as lrc`() = runBlocking {
        val (m, _) = connected()
        val lrc = m.lyrics(TrackQuery(title = "Uno", artists = listOf("Banda"), videoId = "nds_s1"))
        assertEquals("[00:01.50]Hola\n[01:02.25]Adiós", lrc)
    }

    @Test fun `likes and playlist edits go to the server`() = runBlocking {
        val (m, host) = connected()
        assertTrue(m.likeVideo("nds_s1", true))
        assertTrue(m.subscribeChannel("ndr_ar1", false))
        assertFalse(m.likeVideo("dQw4w9WgXcQ", true))
        assertEquals("ndp_pl9", m.createPlaylist("Nueva"))
        assertTrue(m.addToPlaylist("ndp_pl1", "nds_s3"))
        assertTrue(m.removeFromPlaylist("ndp_pl1", "nds_s1", ""))
        val remove = host.calls.last { it.first == "updatePlaylist" }.second
        assertEquals(listOf("1"), remove["songIndexToRemove"])
    }

    @Test fun `wrong password shows as expired`() = runBlocking {
        val host = FakeNavidrome()
        val m = NavidromeTotalModule().apply { attach(host) }
        m.onFields(mapOf("server_url" to "https://music.example.com", "username" to "nadie", "password" to "x"))
        val state = m.verifyAccount()
        assertTrue(state is AccountState.Expired)
        assertTrue(m.accountState() is AccountState.Expired)
    }

    /** the same calls through Mochy's real JSON bridge, the way the app talks to a .mochypck */
    @Test fun `everything crosses mochy's bridge`() = runBlocking {
        val host = FakeNavidrome()
        val m = BridgedModule.open(ModuleSide(), NavidromeTotalModule::class.java.name)
        assertTrue(m.supportsCatalog)
        m.attach(host)
        m.onFields(mapOf("server_url" to "https://music.example.com", "username" to "axel", "password" to "secreto"))
        assertEquals(7, m.fields.size)
        val album = m.album("nda_al1", true)!!
        assertEquals(2, album.songs.size)
        val artist = m.artist("ndr_ar1")!!
        assertTrue(artist.sections.isNotEmpty())
        val home = m.home(null, null)
        assertTrue(home.sections.any { s -> s.items.any { it is PlaylistItem } })
        assertTrue(m.search("banda", SearchFilter.FILTER_SONG).items.isNotEmpty())
        assertNotNull(m.resolveAudioStream("nds_s1", null, "AUTO", false, false, false, false))
        assertNotNull(m.next(WatchEndpoint(videoId = "nds_s1", playlistId = "nda_al1"), null))
        assertNotNull(m.artistItems(BrowseEndpoint("ndx_artistsongs_ar1")))
        assertNotNull(m.lyrics(TrackQuery(title = "Uno", artists = listOf("Banda"), videoId = "nds_s1")))
    }
}
