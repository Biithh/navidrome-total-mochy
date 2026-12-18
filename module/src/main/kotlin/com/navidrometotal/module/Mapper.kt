// turns Subsonic JSON (songs, albums, artists, playlists) into the items Mochy's own pages draw

package com.navidrometotal.module

import com.mochyy.mochymusic.module.catalog.AlbumItem
import com.mochyy.mochymusic.module.catalog.ArtistItem
import com.mochyy.mochymusic.module.catalog.CatalogAlbumRef
import com.mochyy.mochymusic.module.catalog.CatalogArtistRef
import com.mochyy.mochymusic.module.catalog.PlaylistItem
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import kotlinx.serialization.json.JsonObject

internal class Mapper(private val client: SubsonicClient) {

    /** the artists a song or album credits, each one tappable when the server knows its id */
    fun artistRefs(o: JsonObject, multiKey: String = "artists"): List<CatalogArtistRef> {
        val multi = o.arr(multiKey).mapNotNull { a ->
            val name = a.str("name") ?: return@mapNotNull null
            CatalogArtistRef(name = name, id = a.str("id")?.let(Ids::artist))
        }
        if (multi.isNotEmpty()) return multi
        val name = o.str("artist") ?: o.str("displayArtist") ?: return emptyList()
        return listOf(CatalogArtistRef(name = name, id = o.str("artistId")?.let(Ids::artist)))
    }

    private fun albumArtistRefs(o: JsonObject): List<CatalogArtistRef> =
        artistRefs(o, "albumArtists").takeIf { o.arr("albumArtists").isNotEmpty() } ?: artistRefs(o)

    /** [context] is the list the song was found in, so playing it keeps going through that list */
    fun song(o: JsonObject, context: String? = null): SongItem? {
        val raw = o.str("id") ?: return null
        val id = Ids.song(raw)
        val albumRaw = o.str("albumId") ?: o.str("parent")
        return SongItem(
            id = id,
            title = o.str("title") ?: o.str("name") ?: return null,
            artists = artistRefs(o).ifEmpty { listOf(CatalogArtistRef("Unknown artist")) },
            album = albumRaw?.let { CatalogAlbumRef(name = o.str("album").orEmpty(), id = Ids.album(it)) },
            duration = o.int("duration")?.takeIf { it > 0 },
            thumbnail = client.coverUrl(o.str("coverArt") ?: albumRaw).orEmpty(),
            explicit = o.str("explicitStatus").equals("explicit", ignoreCase = true),
            endpoint = WatchEndpoint(videoId = id, playlistId = context),
            externalShareUrl = albumRaw?.let { client.shareUrl("album", it) },
        )
    }

    fun songs(list: List<JsonObject>, context: String? = null): List<SongItem> =
        list.mapNotNull { song(it, context) }.distinctBy { it.id }

    fun album(o: JsonObject): AlbumItem? {
        val raw = o.str("id") ?: return null
        val id = Ids.album(raw)
        return AlbumItem(
            browseId = id,
            playlistId = id,
            title = o.str("name") ?: o.str("title") ?: o.str("album") ?: return null,
            artists = albumArtistRefs(o).ifEmpty { null },
            year = o.int("year")?.takeIf { it > 0 },
            thumbnail = client.coverUrl(o.str("coverArt") ?: raw).orEmpty(),
            explicit = o.str("explicitStatus").equals("explicit", ignoreCase = true),
            externalShareUrl = client.shareUrl("album", raw),
        )
    }

    fun albums(list: List<JsonObject>): List<AlbumItem> = list.mapNotNull(::album).distinctBy { it.id }

    fun artist(o: JsonObject, imageFallback: String? = null): ArtistItem? {
        val raw = o.str("id") ?: return null
        val id = Ids.artist(raw)
        return ArtistItem(
            id = id,
            title = o.str("name") ?: return null,
            thumbnail = client.coverUrl(o.str("coverArt")) ?: o.str("artistImageUrl") ?: imageFallback,
            // the follow button stars the artist on the server
            channelId = id,
            playEndpoint = WatchEndpoint(playlistId = Ids.TOP + raw),
            shuffleEndpoint = WatchEndpoint(playlistId = Ids.ARTIST_SONGS + raw, params = ShuffleParams),
            radioEndpoint = WatchEndpoint(playlistId = Ids.ARTIST_RADIO + raw),
            externalShareUrl = client.shareUrl("artist", raw),
        )
    }

    fun artists(list: List<JsonObject>): List<ArtistItem> = list.mapNotNull { artist(it) }.distinctBy { it.id }

    fun playlist(o: JsonObject, texts: Texts): PlaylistItem? {
        val raw = o.str("id") ?: return null
        val id = Ids.playlist(raw)
        val owner = o.str("owner")
        return PlaylistItem(
            id = id,
            title = o.str("name") ?: "Playlist",
            author = owner?.let { CatalogArtistRef(it) },
            songCountText = o.int("songCount")?.let(texts::songCount),
            thumbnail = client.coverUrl(o.str("coverArt")),
            playEndpoint = WatchEndpoint(playlistId = id),
            shuffleEndpoint = WatchEndpoint(playlistId = id, params = ShuffleParams),
            isEditable = owner == null || owner.equals(client.username, ignoreCase = true),
            externalShareUrl = client.shareUrl("playlist", raw),
        )
    }

    /** the made-up playlist that holds every starred song; always the heart cover, never the last starred song's */
    fun starredPlaylist(texts: Texts, count: Int?, @Suppress("UNUSED_PARAMETER") cover: String? = null): PlaylistItem = PlaylistItem(
        id = Ids.STARRED,
        title = texts.starredSongs,
        author = client.username?.let { CatalogArtistRef(it) },
        songCountText = count?.let(texts::songCount),
        thumbnail = FavoritesCover.Url,
        playEndpoint = WatchEndpoint(playlistId = Ids.STARRED),
        shuffleEndpoint = WatchEndpoint(playlistId = Ids.STARRED, params = ShuffleParams),
        isEditable = false,
    )

    companion object {
        const val ShuffleParams = "nd_shuffle"
    }
}
