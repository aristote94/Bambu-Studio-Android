package io.github.aristote94.bambumobile

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BambuStartupTest {
    private val bambu = StubProcess()
    private val desktop = StubProcess()

    @Test
    fun waitsForTheSameWindowTwice() {
        val observations = listOf(null, "0x1", null, "0x2", "0x2").iterator()
        assertEquals("0x2", awaitWindow { observations.next() })
        assertTrue(!observations.hasNext())
    }

    @Test
    fun rejectsEvenACleanExitBeforeTheWindow() {
        bambu.exitCode = 0
        val error = assertThrows(IOException::class.java) {
            awaitWindow { error("La sonde ne doit pas s'exécuter") }
        }
        assertTrue(error.message.orEmpty().contains("code 0"))
    }

    @Test
    fun detectsAnApplicationCrashDuringTheProbe() {
        val error = assertThrows(IOException::class.java) {
            awaitWindow {
                bambu.exitCode = 139
                "0x1"
            }
        }
        assertTrue(error.message.orEmpty().contains("code 139"))
    }

    @Test
    fun detectsAnX11ServerCrashDuringTheProbe() {
        val error = assertThrows(IOException::class.java) {
            awaitWindow {
                desktop.exitCode = 1
                "0x1"
            }
        }
        assertTrue(error.message.orEmpty().contains("serveur X11"))
    }

    @Test
    fun rejectsALiveProcessWithoutAWindow() {
        val error = assertThrows(IOException::class.java) {
            BambuStartup.awaitWindow(bambu, desktop, 30, {}, { null }, pollMillis = 1)
        }
        assertTrue(error.message.orEmpty().contains("Aucune fenêtre X11"))
    }

    @Test
    fun checksCancellationBeforeConfirmingAWindow() {
        var cancelled = false
        assertThrows(InterruptedException::class.java) {
            BambuStartup.awaitWindow(bambu, desktop, 1000, {
                if (cancelled) throw InterruptedException()
            }, {
                cancelled = true
                "0x1"
            })
        }
    }

    private fun awaitWindow(observeWindow: () -> String?): String =
        BambuStartup.awaitWindow(bambu, desktop, 1000, {}, observeWindow, pollMillis = 0)

    private class StubProcess : Process() {
        var exitCode: Int? = null

        override fun isAlive() = exitCode == null
        override fun exitValue() = exitCode ?: throw IllegalThreadStateException()
        override fun waitFor() = exitValue()
        override fun destroy() { exitCode = 143 }
        override fun getOutputStream() = error("Flux inutilisé")
        override fun getInputStream() = error("Flux inutilisé")
        override fun getErrorStream() = error("Flux inutilisé")
    }
}
