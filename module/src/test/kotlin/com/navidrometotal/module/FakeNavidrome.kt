package com.navidrometotal.module

import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleStorage
import java.io.File
import java.net.URI
import java.net.URLDecoder

/** a pretend Mochy host whose http answers like a small Navidrome library */
class FakeNavidrome : ModuleHost {
    val saved = HashMap<String, String>()
    val calls = ArrayList<Pair<String, Map<String, List<String>>>>()
    var savedQueue: Pair<List<String>, String?>? = null

    override val storage = object : ModuleStorage {
        override fun get(key: String) = saved[key]
        override fun set(key: String, value: String?) {
            if (value == null) saved.remove(key) else saved[key] = value
        }
    }
    override val folder: File = File(System.getProperty("java.io.tmpdir"))
    override fun log(message: String) {}

    private fun ok(body: String) = """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","openSubsonic":true$body}}"""

    private val song1 = """{"id":"s1","title":"Uno","album":"Primer Disco","albumId":"al1","artist":"Banda","artistId":"ar1","coverArt":"al-al1","duration":200,"suffix":"flac","contentType":"audio/flac","bitRate":900,"samplingRate":44100,"bitDepth":16,"size":12345678,"track":1,"playCount":7}"""
    private val song2 = """{"id":"s2","title":"Dos","album":"Primer Disco","albumId":"al1","artist":"Banda","artistId":"ar1","coverArt":"al-al1","duration":180,"suffix":"mp3","bitRate":320,"track":2,"playCount":2}"""
    private val song3 = """{"id":"s3","title":"Tres (feat. Otra)","album":"Single","albumId":"al2","artist":"Banda feat. Otra","artistId":"ar1","artists":[{"id":"ar1","name":"Banda"},{"id":"ar2","name":"Otra"}],"coverArt":"al-al2","duration":150,"suffix":"flac"}"""
    private val album1 = """{"id":"al1","name":"Primer Disco","artist":"Banda","artistId":"ar1","coverArt":"al-al1","songCount":2,"year":2020,"releaseTypes":["Album"]}"""
    private val album2 = """{"id":"al2","name":"Single","artist":"Banda","artistId":"ar1","coverArt":"al-al2","songCount":1,"year":2023,"releaseTypes":["Single"]}"""
    private val artist1 = """{"id":"ar1","name":"Banda","coverArt":"ar-ar1","albumCount":2}"""

    override fun http(request: HttpRequest): HttpResponse {
        val uri = URI(request.url)
        val endpoint = uri.path.substringAfterLast('/').removeSuffix(".view")
        val q = uri.rawQuery.split('&').map { it.split('=', limit = 2) }
            .groupBy({ URLDecoder.decode(it[0], "UTF-8") }, { URLDecoder.decode(it.getOrElse(1) { "" }, "UTF-8") })
        calls += endpoint to q
        if (q["u"]?.firstOrNull() != "axel" || (q["t"] == null && q["p"] == null)) {
            return HttpResponse(200, """{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Wrong username or password"}}}""".toByteArray())
        }
        val body = when (endpoint) {
            "ping" -> ok("")
            "getAlbum" -> when (q["id"]?.first()) {
                "al1" -> ok(""","album":${album1.dropLast(1)},"song":[$song1,$song2]}""")
                "al2" -> ok(""","album":${album2.dropLast(1)},"song":[$song3]}""")
                else -> """{"subsonic-response":{"status":"failed","error":{"code":70,"message":"not found"}}}"""
            }
            "getAlbumInfo2" -> ok(""","albumInfo":{"notes":"Un <b>gran</b> disco. <a href=\"https://last.fm\">Read more on Last.fm</a>"}""")
            "getArtist" -> ok(""","artist":${artist1.dropLast(1)},"starred":"2024-01-01T00:00:00Z","album":[$album1,$album2]}""")
            "getArtistInfo2" -> ok(""","artistInfo2":{"biography":"Banda de <i>prueba</i>.","largeImageUrl":"https://img/ar1.jpg","similarArtist":[{"id":"ar2","name":"Otra"},{"name":"Sin id"}]}""")
            "getTopSongs" -> ok(""","topSongs":{}""")
            "search3" -> ok(""","searchResult3":{"song":[$song1,$song2,$song3],"album":[$album1],"artist":[$artist1]}""")
            "getSong" -> when (q["id"]?.first()) {
                "s1" -> ok(""","song":$song1""")
                "s2" -> ok(""","song":$song2""")
                "s3" -> ok(""","song":$song3""")
                else -> """{"subsonic-response":{"status":"failed","error":{"code":70,"message":"not found"}}}"""
            }
            "getAlbumList2" -> ok(""","albumList2":{"album":[$album1,$album2]}""")
            "getRandomSongs" -> ok(""","randomSongs":{"song":[$song2,$song3]}""")
            "getStarred2" -> ok(""","starred2":{"song":[$song1],"album":[$album1],"artist":[$artist1]}""")
            "getPlaylists" -> ok(""","playlists":{"playlist":[{"id":"pl1","name":"Mi lista","owner":"axel","songCount":2,"coverArt":"pl-pl1"}]}""")
            "getPlaylist" -> ok(""","playlist":{"id":"pl1","name":"Mi lista","owner":"axel","songCount":2,"entry":[$song2,$song1]}""")
            "getGenres" -> ok(""","genres":{"genre":[{"value":"Rock","songCount":10,"albumCount":2},{"value":"Pop","songCount":3,"albumCount":1}]}""")
            "getSongsByGenre" -> ok(""","songsByGenre":{"song":[$song1]}""")
            "getArtists" -> ok(""","artists":{"index":[{"name":"B","artist":[$artist1]}]}""")
            "getSimilarSongs2" -> ok(""","similarSongs2":{"song":[$song3]}""")
            "getLyricsBySongId" -> ok(""","lyricsList":{"structuredLyrics":[{"lang":"es","synced":true,"offset":0,"line":[{"start":1500,"value":"Hola"},{"start":62250,"value":"Adiós"}]}]}""")
            "savePlayQueue" -> { savedQueue = q["id"].orEmpty() to q["current"]?.firstOrNull(); ok("") }
            "getPlayQueue" -> savedQueue?.let { (ids, cur) ->
                val all = mapOf("s1" to song1, "s2" to song2, "s3" to song3)
                ok(""","playQueue":{"current":"$cur","position":0,"changedBy":"x","entry":[${ids.mapNotNull { all[it] }.joinToString(",")}]}""")
            } ?: ok("")
            "star", "unstar", "scrobble", "updatePlaylist", "deletePlaylist" -> ok("")
            "createPlaylist" -> ok(""","playlist":{"id":"pl9","name":"Nueva"}""")
            else -> """{"subsonic-response":{"status":"failed","error":{"code":0,"message":"unknown $endpoint"}}}"""
        }
        return HttpResponse(200, body.toByteArray(), mapOf("content-type" to "application/json"))
    }

    fun count(endpoint: String) = calls.count { it.first == endpoint }
}
