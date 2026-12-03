package com.kiku.player

import org.junit.Test
import java.io.File
import java.util.Collections
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

// online e2e on the fake network, NEVER the real one
class OnlineTest {
    private val log = Collections.synchronizedList(mutableListOf<String>())

    private fun waitFor(what: String, seconds: Int = 30, done: () -> Boolean) {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (!done()) {
            if (System.currentTimeMillis() > until) fail("timed out waiting for $what\n" + log.joinToString("\n"))
            Thread.sleep(200)
        }
    }

    private fun result(user: String, name: String) = Soulseek.results.first { it.user == user && name in it.path }

    private fun finished(download: Download?) = download != null && (download.stage == Stage.Done || download.stage == Stage.Failed)

    @Test
    fun signInSearchDownloadAndShare() {
        if (System.getenv("KIKU_STANDIN") != "1") return
        val tmp = File(System.getProperty("java.io.tmpdir")).canonicalPath
        val sandbox = File(tmp, "kiku-online-test").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.music", File(sandbox, "music").apply { mkdirs() }.path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        // sandbox
        check(Folders.music.canonicalPath.startsWith(tmp) && Store.file.canonicalPath.startsWith(tmp)) { "not sandboxed" }
        val saved = File(Folders.music, "Kiku").apply { deleteRecursively() }
        Soulseek.useServer("127.0.0.1:12242") // before connect

        val standin = ProcessBuilder("python", "-I", File("../ios/ci/fake_network.py").canonicalPath, "127.0.0.1")
            .redirectErrorStream(true).start()
        thread(isDaemon = true) { standin.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { log += it } }
        try {
            waitFor("the stand-in") { log.any { "fake network ready" in it } }

            Soulseek.signIn("kiku_tester", null)
            waitFor("signing in") { Soulseek.account == "kiku_tester" }
            assertEquals("kiku_tester", Store.netUser)
            assertTrue(Store.netPass.isNotEmpty() && Secrets.decrypt(Store.netPass) != null, "the password is kept, encrypted")

            Soulseek.search("The Weeknd")
            waitFor("search results") {
                Soulseek.results.count { it.user == "moonlit_records" } == 3 && Soulseek.results.count { it.user == "sneaky" } == 2 &&
                    Soulseek.results.any { it.user == "kenji88" && "Die For You" in it.path }
            }
            assertFalse(Soulseek.results.any { "Should Not Appear" in it.path }, "the network's banned phrases are left out")
            assertFalse(Soulseek.results.any { it.path.endsWith(".jpg") }, "only audio is offered")
            System.getenv("KIKU_SHOTS")?.let { out ->
                AppUi.page = Page.Online
                shot(File(out), "09-online-results", settle = 5_000) { MainScreen("Tester") {} }
                AppUi.showSettings = true
                shot(File(out), "10-settings-online") { MainScreen("Tester") {} }
                AppUi.showSettings = false
            }

            // real flac
            val flac = result("moonlit_records", "Blinding Lights")
            Soulseek.download(listOf(flac))
            waitFor("the FLAC") { finished(Soulseek.downloadOf(flac)) }
            assertEquals(Stage.Done, Soulseek.downloadOf(flac)?.stage, Soulseek.downloadOf(flac)?.note)
            val song = File(saved, "09 - Blinding Lights.flac")
            assertTrue(Decoder.open(song).use { it.read(FloatArray(4096)) > 0 }, "the download plays")

            // listen first
            Eq.changeVolume(0f, remember = false) // silence only, nobody gets blasted
            Eq.process(FloatArray(2048), 1024) // silent from block 1
            Soulseek.listen(flac)
            waitFor("listening") { Player.current?.arriving != null && Player.positionMs > 300 }
            assertEquals(setOf("09 - Blinding Lights.flac"), saved.list().orEmpty().toSet(), "listening keeps nothing")
            Player.current?.let(Player::remove)
            Soulseek.stopListening()

            // exe pretending to be a song → refused
            val program = result("sneaky", "Not Really Music")
            Soulseek.download(listOf(program))
            waitFor("the fake song") { finished(Soulseek.downloadOf(program)) }
            assertEquals(Stage.Failed, Soulseek.downloadOf(program)?.stage)
            assertFalse(saved.list().orEmpty().any { "Not Really Music" in it })

            // fake mp3 → next source
            val fake = result("sneaky", "Die For You")
            Soulseek.download(listOf(fake))
            waitFor("another source") { finished(Soulseek.downloadOf(fake)) }
            assertEquals(Stage.Done, Soulseek.downloadOf(fake)?.stage, Soulseek.downloadOf(fake)?.note)
            assertEquals("kenji88", Soulseek.downloadOf(fake)?.result?.user)

            // path climb attempt, nice try
            val climber = result("kenji88", "Blinding Lights")
            Soulseek.download(listOf(climber))
            waitFor("the climbing name") { finished(Soulseek.downloadOf(climber)) }
            assertTrue(File(saved, "The Weeknd - Blinding Lights.mp3").isFile, "saved as ${saved.list().orEmpty().toList()}")
            assertEquals(setOf("09 - Blinding Lights.flac", "The Weeknd - Die For You.mp3", "The Weeknd - Blinding Lights.mp3"), saved.list().orEmpty().toSet())

            // sharing gets attacked on purpose
            Soulseek.switchSharing(true)
            waitFor("the uploads", 120) { log.any { "ALL UPLOAD ROUNDS DONE" in it } }
            waitFor("the search answer", 60) { log.any { it.startsWith("SEARCH ANSWER") } }
            Soulseek.switchSharing(false)
            waitFor("sharing off", 60) { log.any { it.startsWith("PASS") && ("late_larry" in it || "with sharing off" in it) } }
            Thread.sleep(3000) // nothing left arriving or its broken

            log.filter { it.startsWith("PASS") || it.startsWith("FAIL") || "ERROR" in it }.forEach(::println)
            assertFalse(log.any { it.startsWith("FAIL") || "STAND-IN ERROR" in it }, log.joinToString("\n"))
            assertTrue(log.count { it.startsWith("PASS") } >= 18, "every check ran")
        } finally {
            Soulseek.signOut()
            standin.destroy()
        }
    }
}
