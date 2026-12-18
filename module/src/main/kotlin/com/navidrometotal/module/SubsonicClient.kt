// talks to the Navidrome server through Mochy's own http client (so its proxy, LAN and HTTP settings apply)

package com.navidrometotal.module

import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.ModuleHost
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

internal class SubsonicClient(private val host: () -> ModuleHost) {

    data class Result(val ok: Boolean, val body: JsonObject? = null, val error: String? = null)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val storage get() = host().storage

    var serverUrl: String?
        get() = storage.get(KeyServer)
        set(v) = storage.set(KeyServer, v?.let(::normalizeServerUrl)?.takeIf { it.isNotBlank() })

    var username: String?
        get() = storage.get(KeyUser)
        set(v) = storage.set(KeyUser, v?.trim()?.takeIf { it.isNotBlank() })

    var password: String?
        get() = storage.get(KeyPass)
        set(v) {
            val clean = v?.takeIf { it.isNotEmpty() }
            if (clean != storage.get(KeyPass)) storage.set(KeySalt, null)
            storage.set(KeyPass, clean)
        }

    var legacyAuth: Boolean
        get() = storage.get(KeyAuth) == AuthLegacy
        set(v) = storage.set(KeyAuth, if (v) AuthLegacy else AuthToken)

    val hasCredentials: Boolean
        get() = !serverUrl.isNullOrBlank() && !username.isNullOrBlank() && !password.isNullOrEmpty()

    val hostLabel: String
        get() = serverUrl?.let { runCatching { URI(it).host }.getOrNull() ?: it } ?: "Navidrome"

    /**
     * One salt per password, kept in storage: every link to the same cover or song stays the same,
     * so Mochy's image and audio caches recognise it the next time. The password never leaves the
     * phone, only md5(password + salt) does, the way the Subsonic API asks for.
     */
    private fun salt(): String {
        storage.get(KeySalt)?.let { return it }
        val bytes = ByteArray(8).also { SecureRandom().nextBytes(it) }
        return hex(bytes).also { storage.set(KeySalt, it) }
    }

    fun url(endpoint: String, params: List<Pair<String, String>> = emptyList()): String? {
        val base = serverUrl?.takeIf { it.isNotBlank() } ?: return null
        val user = username?.takeIf { it.isNotBlank() } ?: return null
        val pass = password?.takeIf { it.isNotEmpty() } ?: return null
        val auth = if (legacyAuth) {
            listOf("u" to user, "p" to "enc:" + hex(pass.toByteArray(Charsets.UTF_8)))
        } else {
            val s = salt()
            listOf("u" to user, "t" to md5(pass + s), "s" to s)
        }
        val all = auth + listOf("v" to ApiVersion, "c" to ClientName, "f" to "json") + params
        return "$base/rest/$endpoint.view?" + all.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
    }

    fun url(endpoint: String, vararg params: Pair<String, String>): String? = url(endpoint, params.toList())

    fun coverUrl(coverArt: String?, size: Int = CoverSize): String? =
        coverArt?.takeIf { it.isNotBlank() }?.let { url("getCoverArt", "id" to it, "size" to size.toString()) }

    fun call(endpoint: String, vararg params: Pair<String, String>): Result = call(endpoint, params.toList())

    fun call(endpoint: String, params: List<Pair<String, String>>): Result {
        val link = url(endpoint, params) ?: return Result(false, error = "Falta la URL del servidor, el usuario o la contraseña")
        val response = try {
            host().http(HttpRequest(url = link, headers = mapOf("Accept" to "application/json", "User-Agent" to UserAgent)))
        } catch (e: Exception) {
            return Result(false, error = e.message ?: "No se pudo conectar con el servidor")
        }
        if (!response.ok) return Result(false, error = "El servidor respondió HTTP ${response.code}")
        val root = runCatching { json.parseToJsonElement(response.text) as? JsonObject }.getOrNull()
            ?: return Result(false, error = "La respuesta no es JSON: ¿es correcta la URL del servidor?")
        val sub = root.obj("subsonic-response") ?: root
        if (sub.str("status").equals("ok", ignoreCase = true)) return Result(true, sub)
        val err = sub.obj("error")
        val message = err?.str("message") ?: when (err?.int("code")) {
            40 -> "Usuario o contraseña incorrectos"
            50 -> "Este usuario no tiene permiso para esto"
            70 -> "No encontrado"
            else -> "Navidrome devolvió un error"
        }
        return Result(false, sub, message)
    }

    fun shareUrl(kind: String, raw: String): String? {
        val base = serverUrl ?: return null
        return "$base/app/#/$kind/$raw/show"
    }

    companion object {
        const val ApiVersion = "1.16.1"
        const val ClientName = "MochyNavidromeTotal"
        const val UserAgent = "Mochy NavidromeTotal/1.0 (OpenSubsonic)"
        const val CoverSize = 600

        const val AuthToken = "token"
        const val AuthLegacy = "legacy"

        const val KeyServer = "server_url"
        const val KeyUser = "username"
        const val KeyPass = "password"
        const val KeyAuth = "auth_mode"
        const val KeySalt = "salt"

        fun normalizeServerUrl(raw: String): String {
            var s = raw.trim()
            if (s.isEmpty()) return ""
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "https://$s"
            s = s.substringBefore('#').substringBefore('?').trimEnd('/')
            for (suffix in listOf("/app", "/rest")) {
                if (s.endsWith(suffix, ignoreCase = true)) s = s.dropLast(suffix.length).trimEnd('/')
            }
            return s
        }

        fun md5(text: String): String = hex(MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)))
        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
        private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
    }
}
