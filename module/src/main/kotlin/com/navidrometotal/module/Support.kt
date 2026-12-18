// small helpers shared by the module: reading Subsonic JSON, the ids Mochy sees, and the shelf titles in Spanish or English

package com.navidrometotal.module

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Base64

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): List<JsonObject> = when (val e = this[key]) {
    is JsonArray -> e.mapNotNull { it as? JsonObject }
    // some servers send a lone object instead of a one-item list
    is JsonObject -> listOf(e)
    else -> emptyList()
}
internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
internal fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toInt() }
internal fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.strings(key: String): List<String> = when (val e: JsonElement? = this[key]) {
    is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
    is JsonPrimitive -> listOfNotNull(e.contentOrNull?.trim()?.takeIf(String::isNotEmpty))
    else -> emptyList()
}

/**
 * Every id this module hands Mochy starts with a short tag, so the module can tell an album from a
 * playlist from a song when Mochy asks for it back, and never mistakes another source's id for its own.
 * Navidrome's own ids are letters, digits and dashes, so nothing here needs escaping.
 */
internal object Ids {
    const val SONG = "nds_"
    const val ALBUM = "nda_"
    const val ARTIST = "ndr_"
    const val PLAYLIST = "ndp_"

    // lists the module builds itself
    const val STARRED = "ndx_starred"
    const val RANDOM = "ndx_random"
    const val QUEUE = "ndx_queue"           // the play queue saved on the server
    const val PLAYLISTS = "ndx_playlists"
    const val ARTISTS = "ndx_artists"
    const val LIST = "ndx_list_"            // + album list type (recent, newest, frequent, random, starred, highest)
    const val TOP = "ndx_top_"              // + artist id: the artist's top songs
    const val ARTIST_SONGS = "ndx_artistsongs_" // + artist id: every song on the artist's albums
    const val ARTIST_ALBUMS = "ndx_artistalbums_" // + group + "_" + artist id
    const val ARTIST_RADIO = "ndx_artistradio_" // + artist id
    const val SIMILAR = "ndx_similar_"      // + artist id: similar artists
    const val GENRE = "ndx_genre_"          // + base64 genre name
    const val RELATED = "ndx_related_"      // + song id
    const val CHIP_PARAM = "ndg_"           // home chip params: + base64 genre name

    fun song(raw: String) = SONG + raw
    fun album(raw: String) = ALBUM + raw
    fun artist(raw: String) = ARTIST + raw
    fun playlist(raw: String) = PLAYLIST + raw

    fun raw(id: String?, prefix: String): String? =
        id?.takeIf { it.startsWith(prefix) && it.length > prefix.length }?.substring(prefix.length)

    fun encode(text: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))

    fun decode(text: String): String? =
        runCatching { String(Base64.getUrlDecoder().decode(text), Charsets.UTF_8) }.getOrNull()
}

/** shelf and page titles, in Spanish when Mochy runs in Spanish, otherwise English */
internal class Texts(language: String) {
    private val es = language.lowercase().startsWith("es")
    private fun t(spanish: String, english: String) = if (es) spanish else english

    val recentlyPlayed = t("Escuchado recientemente", "Recently played")
    val recentlyAdded = t("Añadido recientemente", "Recently added")
    val mostPlayed = t("Lo que más escuchas", "Most played")
    val randomMix = t("Mezcla aleatoria", "Shuffle mix")
    val continueListening = t("Seguir escuchando", "Continue listening")
    val yourPlaylists = t("Tus playlists", "Your playlists")
    val starredSongs = t("Canciones favoritas", "Starred songs")
    val starredAlbums = t("Álbumes favoritos", "Starred albums")
    val starredArtists = t("Artistas favoritos", "Starred artists")
    val artists = t("Artistas", "Artists")
    val discover = t("Descubre álbumes", "Discover albums")
    val topRated = t("Mejor valorados", "Top rated")
    val songs = t("Canciones", "Songs")
    val albums = t("Álbumes", "Albums")
    val singles = t("Sencillos y EP", "Singles & EPs")
    val compilations = t("Recopilatorios", "Compilations")
    val playlists = t("Playlists", "Playlists")
    val topSongs = t("Canciones populares", "Top songs")
    val similarArtists = t("Artistas similares", "Fans also like")
    val genres = t("Géneros", "Genres")
    val radio = t("Radio", "Radio")
    val allSongsBy = t("Todas las canciones", "All songs")

    fun songCount(n: Int) = if (es) "$n ${if (n == 1) "canción" else "canciones"}" else "$n ${if (n == 1) "song" else "songs"}"
    fun albumCount(n: Int) = if (es) "$n ${if (n == 1) "álbum" else "álbumes"}" else "$n ${if (n == 1) "album" else "albums"}"
    fun radioOf(name: String) = if (es) "Radio de $name" else "$name Radio"
}

/** Last.fm biographies come with html and a "read more" link; this keeps the words */
internal fun plainText(html: String?): String? {
    val raw = html?.takeIf { it.isNotBlank() } ?: return null
    val text = raw
        .replace(Regex("(?is)<a\\b[^>]*>.*?</a>"), " ")
        .replace(Regex("(?i)<br\\s*/?>"), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
    return text.takeIf { it.isNotEmpty() }
}
