package io.github.aristote94.bambumobile

import java.io.IOException
import java.util.concurrent.TimeUnit

/** Un processus vivant et un serveur X11 disponible ne suffisent pas à confirmer le lancement. */
internal object BambuStartup {
    fun awaitWindow(
        bambu: Process,
        desktop: Process,
        timeoutMillis: Long,
        checkCancelled: () -> Unit,
        observeWindow: () -> String?,
        pollMillis: Long = 1_000,
    ): String {
        val started = System.nanoTime()
        var previousWindow: String? = null
        while (true) {
            checkCancelled()
            checkProcesses(bambu, desktop)
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= timeoutMillis) {
                throw IOException("Aucune fenêtre X11 Bambu Studio visible après ${timeoutMillis / 1000} s")
            }

            val window = observeWindow()
            checkCancelled()
            checkProcesses(bambu, desktop)
            // Une deuxième observation écarte les fenêtres qui disparaissent aussitôt.
            if (window != null && window == previousWindow) return window
            previousWindow = window
            Thread.sleep(pollMillis)
        }
    }

    private fun checkProcesses(bambu: Process, desktop: Process) {
        if (!bambu.isAlive) throw IOException("Bambu Studio s'est arrêté avant l'affichage (code ${bambu.exitValue()})")
        if (!desktop.isAlive) throw IOException("Le serveur X11 s'est arrêté (code ${desktop.exitValue()})")
    }
}
