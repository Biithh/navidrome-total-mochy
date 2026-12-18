// works out what is really playing from the streams Mochy asks for, and tells Navidrome:
// "now playing", the listen itself (scrobble) and the play queue, so another device can carry on.
//
// Mochy never tells a module a song started, paused or ended. It only asks for a song's stream, and it
// asks for the same thing when it downloads songs or buffers the next one. So:
//  - a stream asked for in a burst (three or more within a few seconds) is a download or fast skipping,
//    and counts as nothing;
//  - "now playing" waits a few seconds, so a song skipped straight away never shows;
//  - a listen counts once half the song (at most four minutes) has gone by with no other song asked for,
//    or, if this process was stopped meanwhile, when the next song is asked for in time.

package com.navidrometotal.module

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.put

internal class PlayTracker(
    private val client: SubsonicClient,
    private val storage: () -> com.mochyy.mochymusic.module.ModuleStorage,
    private val enabled: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowPlayingDelayMs: Long = 4_000L,
) {
    private data class Listen(val raw: String, val startMs: Long, val durationSec: Int, val burst: Boolean, val counted: Boolean)

    private val lock = Any()
    private val recent = ArrayDeque<Long>()
    private var current: Listen? = null
    private var queue: List<String> = emptyList()
    private var timers: Job? = null

    /** the songs of the list Mochy is about to play, raw ids in order */
    fun queueChanged(raws: List<String>) = synchronized(lock) { queue = raws }

    /** Mochy asked for a song's stream */
    fun streamAsked(raw: String, durationSec: Int?) {
        if (!enabled()) return
        val t = now()
        val dur = (durationSec ?: 0).coerceAtLeast(0)
        val toCount: Listen?
        val started: Listen
        synchronized(lock) {
            val previous = current ?: load()
            // the same song asked for again while it plays (a seek, a retry): still the same listen
            if (previous != null && previous.raw == raw && t - previous.startMs < (previous.durationSec.coerceAtLeast(60)) * 1000L) return
            while (recent.isNotEmpty() && t - recent.first() > BurstWindowMs) recent.removeFirst()
            recent.addLast(t)
            val burst = recent.size >= BurstSize
            toCount = previous?.takeIf { countable(it, t) }
            started = Listen(raw, t, dur, burst, counted = false)
            current = started
            save(started)
            timers?.cancel()
        }
        toCount?.let(::submit)
        if (started.burst) return
        timers = scope.launch {
            delay(nowPlayingDelayMs)
            if (!isCurrent(started)) return@launch
            runCatching { client.call("scrobble", "id" to raw, "submission" to "false") }
            saveQueue(raw)
            val wait = thresholdMs(started) - nowPlayingDelayMs
            if (wait > 0) delay(wait)
            val listen = synchronized(lock) { current?.takeIf { it == started } } ?: return@launch
            submit(listen)
        }
    }

    private fun isCurrent(listen: Listen) = synchronized(lock) { current == listen }

    private fun countable(listen: Listen, t: Long): Boolean {
        if (listen.counted || listen.burst) return false
        val elapsed = t - listen.startMs
        val longest = listen.durationSec.coerceAtLeast(60) * 1000L + LateMarginMs
        return elapsed >= thresholdMs(listen) && elapsed <= longest
    }

    private fun thresholdMs(listen: Listen): Long =
        if (listen.durationSec <= 0) 30_000L
        else (listen.durationSec * 1000L / 2).coerceIn(15_000L, 240_000L)

    private fun submit(listen: Listen) {
        synchronized(lock) {
            if (current?.raw == listen.raw && current?.startMs == listen.startMs) {
                if (current!!.counted) return
                current = current!!.copy(counted = true).also(::save)
            }
        }
        runCatching { client.call("scrobble", "id" to listen.raw, "submission" to "true", "time" to listen.startMs.toString()) }
    }

    /** the queue around the song playing, so another device (or Mochy after a restart) can carry on from it */
    private fun saveQueue(raw: String) {
        val list = synchronized(lock) { queue }
        val at = list.indexOf(raw)
        val ids = if (at < 0) listOf(raw) else list.subList((at - 20).coerceAtLeast(0), (at + MaxQueue - 20).coerceAtMost(list.size))
        runCatching { client.call("savePlayQueue", ids.map { "id" to it } + listOf("current" to raw, "position" to "0")) }
    }

    private fun save(listen: Listen) {
        storage().set(KeyListen, buildJsonObject {
            put("id", listen.raw); put("start", listen.startMs); put("dur", listen.durationSec)
            put("burst", listen.burst); put("counted", listen.counted)
        }.toString())
    }

    private fun load(): Listen? = runCatching {
        val o = Json.parseToJsonElement(storage().get(KeyListen) ?: return null).jsonObject
        Listen(
            raw = (o["id"] as JsonPrimitive).content,
            startMs = (o["start"] as JsonPrimitive).content.toLong(),
            durationSec = (o["dur"] as JsonPrimitive).content.toInt(),
            burst = (o["burst"] as JsonPrimitive).content.toBoolean(),
            counted = (o["counted"] as JsonPrimitive).content.toBoolean(),
        )
    }.getOrNull()

    companion object {
        private const val KeyListen = "last_listen"
        private const val BurstWindowMs = 8_000L
        private const val BurstSize = 3
        private const val LateMarginMs = 120_000L
        private const val MaxQueue = 150
    }
}
