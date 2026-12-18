package com.navidrometotal.module

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayTrackerTest {
    private var clock = 1_000_000L

    private fun setup(scope: CoroutineScope = CoroutineScope(Job().apply { cancel() }), delayMs: Long = 4_000L): Pair<PlayTracker, FakeNavidrome> {
        val host = FakeNavidrome()
        val m = NavidromeTotalModule()
        m.attach(host)
        m.onFields(mapOf("server_url" to "music.example.com", "username" to "axel", "password" to "secreto"))
        val client = SubsonicClient { host }
        return PlayTracker(client, { host.storage }, { true }, { clock }, scope, delayMs) to host
    }

    private fun FakeNavidrome.listens() = calls.filter { it.first == "scrobble" && it.second["submission"] == listOf("true") }.map { it.second["id"]!!.first() }

    @Test fun `a song counts when the next one comes after half of it`() {
        val (t, host) = setup()
        t.streamAsked("s1", 200)
        clock += 120_000          // past half of 200 s
        t.streamAsked("s2", 180)  // the next song (or its preload)
        assertEquals(listOf("s1"), host.listens())
    }

    @Test fun `a skipped song does not count`() {
        val (t, host) = setup()
        t.streamAsked("s1", 200)
        clock += 20_000
        t.streamAsked("s2", 180)
        assertTrue(host.listens().isEmpty())
    }

    @Test fun `downloads in a burst never count`() {
        val (t, host) = setup()
        listOf("s1", "s2", "s3").forEach { clock += 1_000; t.streamAsked(it, 200) }
        clock += 600_000
        t.streamAsked("s1", 200)
        assertTrue(host.listens().isEmpty())
    }

    @Test fun `a song left long ago is not counted late`() {
        val (t, host) = setup()
        t.streamAsked("s1", 200)
        clock += 60 * 60_000L     // an hour later something else plays
        t.streamAsked("s2", 180)
        assertTrue(host.listens().isEmpty())
    }

    @Test fun `asked twice while playing is one listen`() {
        val (t, host) = setup()
        t.streamAsked("s1", 200)
        clock += 30_000
        t.streamAsked("s1", 200)  // a seek
        clock += 90_000
        t.streamAsked("s2", 180)
        assertEquals(listOf("s1"), host.listens())
    }

    @Test fun `now playing and the queue go to the server after a moment`() = runBlocking {
        val (t, host) = setup(CoroutineScope(SupervisorJob() + Dispatchers.IO), delayMs = 50)
        t.queueChanged(listOf("s1", "s2", "s3"))
        t.streamAsked("s2", 180)
        delay(400)
        assertTrue(host.calls.any { it.first == "scrobble" && it.second["submission"] == listOf("false") && it.second["id"] == listOf("s2") })
        assertEquals(listOf("s1", "s2", "s3") to "s2", host.savedQueue)
    }

    @Test fun `home offers to continue the saved queue`() = runBlocking {
        val host = FakeNavidrome()
        host.savedQueue = listOf("s1", "s2", "s3") to "s2"
        val m = NavidromeTotalModule()
        m.attach(host)
        m.onFields(mapOf("server_url" to "music.example.com", "username" to "axel", "password" to "secreto"))
        val first = m.home(null, null).sections.first()
        assertEquals(listOf("nds_s2", "nds_s3"), first.items.map { it.id })
        val next = m.next(com.mochyy.mochymusic.module.catalog.WatchEndpoint(videoId = "nds_s2", playlistId = Ids.QUEUE), null)!!
        assertEquals("nds_s2", next.items[next.currentIndex!!].id)
        assertEquals(3, next.items.size)
    }
}
