package io.github.aristote94.bambumobile

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Orchestration du runtime : installation (Ubuntu → bureau VNC → Bambu Studio), lancement, arrêt.
 * Les tâches longues s'exécutent l'une après l'autre sur un thread dédié.
 */
object RuntimeController {

    interface Listener {
        fun onStateChanged() {}
        fun onDisplayReady(url: String) {}
    }

    data class Status(
        val prootBundled: Boolean,
        val rootfsInstalled: Boolean,
        val desktopInstalled: Boolean,
        val bambuInstalled: Boolean,
        val task: String?,
        val desktopRunning: Boolean,
        val bambuRunning: Boolean,
        val lastError: String?,
    )

    const val STEP_ROOTFS = "rootfs"
    const val STEP_DESKTOP = "desktop"
    const val STEP_BAMBU = "bambu"
    const val NOVNC_PORT = 6080
    private const val REQUIRED_FREE_BYTES = 4L * 1024 * 1024 * 1024
    private const val BAMBU_START_TIMEOUT_MS = 120_000L
    private val SCRIPTS = listOf(
        "setup-desktop.sh", "install-bambu.sh", "bambu-paths.sh", "start-desktop.sh", "stop-all.sh",
        "start-bambu.sh", "bambu-window.sh", "bambu-fonts.conf",
    )

    private lateinit var appContext: Context
    lateinit var paths: RuntimePaths; private set
    lateinit var settings: Settings; private set
    private lateinit var proot: Proot

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "bsa-runtime").apply { isDaemon = true } }
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile private var task: String? = null
    @Volatile private var lastError: String? = null
    @Volatile private var cancelRequested = false
    @Volatile private var blocking: Process? = null
    @Volatile private var desktop: Process? = null
    @Volatile private var bambu: Process? = null
    @Volatile private var readyBambu: Process? = null
    @Volatile private var vncPassword: String? = null

    @Synchronized
    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        paths = RuntimePaths(appContext)
        settings = Settings(appContext)
        proot = Proot(paths, settings)
        RuntimeLog.init(paths.logFile)
    }

    fun addListener(l: Listener) { listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }

    fun status(): Status = Status(
        prootBundled = proot.isBundled(),
        rootfsInstalled = isDone(STEP_ROOTFS),
        desktopInstalled = isDone(STEP_DESKTOP),
        bambuInstalled = isDone(STEP_BAMBU),
        task = task,
        desktopRunning = desktop?.isAlive == true,
        bambuRunning = readyBambu?.isAlive == true && desktop?.isAlive == true,
        lastError = lastError,
    )

    fun isBusy(): Boolean = task != null
    fun hasRunningProcesses(): Boolean = desktop?.isAlive == true || bambu?.isAlive == true

    fun displayUrl(): String? {
        val pw = vncPassword ?: return null
        return "http://127.0.0.1:$NOVNC_PORT/vnc.html?autoconnect=true&resize=scale&reconnect=true" +
            "&reconnect_delay=2000&show_dot=true&password=$pw"
    }

    /** Planifie une tâche ; [onFinished] est appelé sur le thread du runtime. */
    fun submit(name: String, onFinished: () -> Unit, block: () -> Unit) {
        executor.execute {
            task = name
            cancelRequested = false
            lastError = null
            notifyState()
            RuntimeLog.add("▶ $name")
            try {
                block()
                RuntimeLog.add("✔ $name : terminé")
            } catch (e: InterruptedException) {
                RuntimeLog.add("■ $name : annulé")
            } catch (e: Throwable) {
                lastError = "${e.javaClass.simpleName}: ${e.message}"
                RuntimeLog.add("✖ $name : échec — ${e.message}")
            } finally {
                task = null
                blocking = null
                notifyState()
                onFinished()
            }
        }
    }

    // ---------------------------------------------------------------- Installation

    fun installAll() {
        requireProot()
        val free = StatFs(paths.files.path).availableBytes
        val needed = if (isDone(STEP_ROOTFS)) REQUIRED_FREE_BYTES / 2 else REQUIRED_FREE_BYTES
        if (!isDone(STEP_BAMBU) && free < needed) {
            throw IOException("Espace insuffisant : ${free / 1_048_576} Mio libres, environ ${needed / 1_048_576} Mio nécessaires")
        }
        proot.prepareHost()

        if (!FileOps.exists(File(paths.rootfs, "etc/os-release"))) {
            RootfsInstaller(paths).install { cancelRequested }
        } else {
            RuntimeLog.add("Réutilisation du rootfs Ubuntu existant.")
            RootfsInstaller(paths).configure()
        }
        installScripts()
        checkCancelled()

        RuntimeLog.add("Test du runtime Linux (uname, os-release)…")
        val smoke = runUbuntu("uname -m && . /etc/os-release && echo \"\$PRETTY_NAME\" && echo PROOT_OK", "[test]")
        if (smoke != 0) throw IOException("Le test PRoot a échoué (code $smoke). Essayez « Désactiver seccomp » dans les réglages.")
        if (!isDone(STEP_ROOTFS)) markDone(STEP_ROOTFS)
        checkCancelled()

        if (!isDone(STEP_DESKTOP)) {
            RuntimeLog.add("Installation du bureau graphique (TigerVNC, noVNC, Openbox, Flatpak)…")
            val code = runUbuntu("/opt/bambu-android/setup-desktop.sh", "[apt]")
            if (code != 0) throw IOException("Installation des paquets Ubuntu échouée (code $code)")
            markDone(STEP_DESKTOP)
        }
        checkCancelled()

        if (!isDone(STEP_BAMBU)) {
            RuntimeLog.add("Installation de Bambu Studio ARM64 depuis Flathub (≈ 1 Gio, cela peut être long)…")
            val code = runUbuntu("/opt/bambu-android/install-bambu.sh", "[flatpak]")
            if (code != 0) throw IOException("Installation de Bambu Studio échouée (code $code)")
            if (readBambuInstall() == null) throw IOException("Bambu Studio installé mais introuvable (paths.env)")
            markDone(STEP_BAMBU)
        }
        RuntimeLog.add("Installation complète. Vous pouvez lancer Bambu Studio.")
    }

    /** Met à jour Bambu Studio et son runtime. */
    fun updateBambu() {
        requireInstalled(STEP_BAMBU)
        proot.prepareHost()
        installScripts()
        val code = runUbuntu("/opt/bambu-android/install-bambu.sh --update", "[flatpak]")
        if (code != 0) throw IOException("Mise à jour échouée (code $code)")
    }

    /** Commande libre dans Ubuntu (diagnostic). */
    fun runCommand(command: String) {
        requireInstalled(STEP_ROOTFS)
        proot.prepareHost()
        val code = runUbuntu(command, "[sh]")
        RuntimeLog.add("Code de sortie : $code")
    }

    /** Supprime Ubuntu, Bambu Studio et les fichiers de travail (les dossiers Imports/Exports aussi). */
    fun uninstallAll() {
        stopAll()
        RuntimeLog.add("Suppression du runtime…")
        for (f in listOf(paths.rootfs, paths.rootfsPartial, paths.home, paths.bambuRoot, paths.downloads, paths.state, paths.tmp, paths.prootTmp)) {
            FileOps.deleteTree(f)
        }
        RuntimeLog.add("Runtime supprimé.")
    }

    // ---------------------------------------------------------------- Lancement

    fun startBambu() {
        requireInstalled(STEP_BAMBU)
        proot.prepareHost()
        RootfsInstaller(paths).configure()
        installScripts()

        ensureDesktop()
        val x11 = desktop ?: throw IOException("Serveur X11 indisponible")
        checkCancelled()

        val existing = readyBambu
        if (existing?.isAlive == true) {
            if (probeBambuWindow() == null) {
                throw IOException("Fenêtre Bambu Studio masquée ou absente. Consultez le bureau graphique.")
            }
            checkCancelled()
            if (!existing.isAlive || !x11.isAlive) throw IOException("La session graphique s'est arrêtée")
            displayUrl()?.let { notifyDisplay(it) }
            return
        }

        val code = runUbuntu("/opt/bambu-android/bambu-paths.sh", "[paths]")
        if (code != 0) throw IOException("Impossible de localiser Bambu Studio (code $code)")
        val install = readBambuInstall() ?: throw IOException("paths.env invalide")
        if (install.gl == null) RuntimeLog.add("Attention : pilote Mesa Flatpak (GL.default) introuvable, l'affichage 3D risque d'échouer.")

        RuntimeLog.add("Runtime /usr/bin/env : ${proot.describeRuntimeEnv(install)}")
        RuntimeLog.add("Démarrage de Bambu Studio (rendu logiciel llvmpipe)…")
        val process = proot.bambu(install).start()
        bambu = process
        val sandboxFailure = AtomicReference<String>()
        val reader = pipe(process, "[bambu]") { line ->
            val lower = line.lowercase()
            if ("bwrap:" in lower || "bubblewrap" in lower && ("failed" in lower || "error" in lower)) {
                sandboxFailure.set("Échec Bubblewrap. Mettez à jour Bambu Studio et son runtime GNOME (Glycin 2.2+).")
            }
        }
        try {
            RuntimeLog.add("[x11] Attente d'une fenêtre Bambu Studio (120 s maximum)…")
            val window = BambuStartup.awaitWindow(process, x11, BAMBU_START_TIMEOUT_MS, ::checkCancelled, ::probeBambuWindow)
            readyBambu = process
            watch(process, "Bambu Studio", sandboxFailure)
            RuntimeLog.add("[x11] $window")
            notifyState()
            displayUrl()?.let { notifyDisplay(it) }
        } catch (e: Exception) {
            if (bambu === process) bambu = null
            if (readyBambu === process) readyBambu = null
            terminate(process)
            reader.join(1_000)
            checkCancelled()
            if (e is IOException) {
                val detail = sandboxFailure.get() ?: "Consultez les lignes [bambu] et [x11] du journal."
                throw IOException("${e.message}. $detail", e)
            }
            throw e
        }
    }

    private fun probeBambuWindow(): String? {
        var window: String? = null
        return when (val code = runUbuntu("/opt/bambu-android/bambu-window.sh", "[x11]", timeoutSeconds = 5) { line ->
            if (line.startsWith("Fenêtre Bambu Studio visible")) window = line
        }) {
            0 -> window ?: throw IOException("Réponse inattendue de la sonde X11")
            1 -> null
            else -> throw IOException("Interrogation X11 impossible (code $code)")
        }
    }

    private fun ensureDesktop() {
        if (desktop?.isAlive == true && isDisplayUp()) return
        readyBambu = null
        desktop?.destroy()
        runUbuntu("/opt/bambu-android/stop-all.sh", "[stop]")

        val pw = randomPassword()
        paths.vncPasswordFile.parentFile?.mkdirs()
        paths.vncPasswordFile.writeText(pw)
        FileOps.chmod(paths.vncPasswordFile, FileOps.octal("600"))
        vncPassword = pw

        RuntimeLog.add("Démarrage du serveur graphique (Xvnc ${settings.geometry}, noVNC)…")
        val process = proot.ubuntu("/opt/bambu-android/start-desktop.sh", mapOf("BSA_GEOMETRY" to settings.geometry)).start()
        desktop = process
        pipe(process, "[x11]")
        watch(process, "Serveur graphique")

        val deadline = System.currentTimeMillis() + 90_000
        while (System.currentTimeMillis() < deadline) {
            checkCancelled()
            if (!process.isAlive) throw IOException("Le serveur graphique s'est arrêté (code ${process.exitValue()})")
            if (isDisplayUp()) {
                RuntimeLog.add("Affichage prêt sur 127.0.0.1:$NOVNC_PORT")
                return
            }
            Thread.sleep(1000)
        }
        throw IOException("Le serveur graphique n'a pas répondu en 90 s")
    }

    /** Arrête Bambu Studio, le serveur graphique et la tâche en cours. Appelable depuis n'importe quel thread. */
    fun stopAll() {
        cancelRequested = true
        readyBambu = null
        RuntimeLog.add("Arrêt demandé…")
        listOfNotNull(bambu, desktop, blocking).forEach { it.destroy() }
        for (p in listOfNotNull(bambu, desktop, blocking)) {
            if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly()
        }
        bambu = null
        desktop = null
        vncPassword = null
        if (::paths.isInitialized && isDone(STEP_ROOTFS) && proot.isBundled()) {
            try {
                val p = proot.ubuntu("/opt/bambu-android/stop-all.sh").start()
                pipe(p, "[stop]")
                if (!p.waitFor(15, TimeUnit.SECONDS)) p.destroyForcibly()
            } catch (e: IOException) {
                RuntimeLog.add("Nettoyage impossible : ${e.message}")
            }
        }
        paths.vncPasswordFile.delete()
        notifyState()
    }

    // ---------------------------------------------------------------- Outils

    private fun runUbuntu(
        command: String,
        prefix: String,
        timeoutSeconds: Long? = null,
        onLine: (String) -> Unit = {},
    ): Int {
        val process = proot.ubuntu(command).start()
        blocking = process
        val reader = pipe(process, prefix, onLine)
        try {
            if (timeoutSeconds != null && !process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                terminate(process)
                checkCancelled()
                throw IOException("Délai dépassé lors de l'interrogation X11")
            }
            val code = process.waitFor()
            reader.join(2_000)
            checkCancelled()
            return code
        } finally {
            blocking = null
        }
    }

    private fun terminate(process: Process) {
        if (!process.isAlive) return
        process.destroy()
        if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
    }

    private fun pipe(process: Process, prefix: String, onLine: (String) -> Unit = {}): Thread {
        val t = Thread({
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach {
                        onLine(it)
                        RuntimeLog.add("$prefix $it")
                    }
                }
            } catch (_: IOException) {
            }
        }, "bsa-pipe")
        t.isDaemon = true
        t.start()
        return t
    }

    private fun watch(process: Process, label: String, sandboxFailure: AtomicReference<String>? = null) {
        val started = System.nanoTime()
        val t = Thread({
            val code = try { process.waitFor() } catch (e: InterruptedException) { -1 }
            RuntimeLog.add("$label arrêté (code $code)")
            if (sandboxFailure != null && process === readyBambu && !cancelRequested) {
                if (code != 0) {
                    val seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)
                    val detail = sandboxFailure.get() ?: "Consultez le journal [bambu]."
                    lastError = "$label s'est arrêté après $seconds s d'affichage (code $code). $detail"
                    RuntimeLog.add("✖ $lastError")
                }
            }
            notifyState()
        }, "bsa-watch")
        t.isDaemon = true
        t.start()
    }

    private fun isDisplayUp(): Boolean = try {
        val conn = URL("http://127.0.0.1:$NOVNC_PORT/vnc.html").openConnection() as HttpURLConnection
        conn.connectTimeout = 1000
        conn.readTimeout = 2000
        val ok = conn.responseCode == 200
        conn.disconnect()
        ok
    } catch (e: IOException) {
        false
    }

    fun readBambuInstall(): BambuInstall? {
        val f = paths.bambuPathsEnv
        if (!f.isFile) return null
        val values = f.readLines().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i > 0) line.substring(0, i).trim() to line.substring(i + 1).trim() else null
        }.toMap()
        val app = values["BSA_APP"]?.let { paths.hostPathForGuest(it) } ?: return null
        val runtime = values["BSA_RUNTIME"]?.let { paths.hostPathForGuest(it) } ?: return null
        val gl = values["BSA_GL"]?.takeIf { it.isNotBlank() }?.let { paths.hostPathForGuest(it) }
        if (!File(app, "files").isDirectory || !File(runtime, "files").isDirectory) return null
        return BambuInstall(app, runtime, gl?.takeIf { File(it, "files").isDirectory })
    }

    private fun installScripts() {
        paths.scriptsDir.mkdirs()
        for (name in SCRIPTS) {
            val dest = File(paths.scriptsDir, name)
            appContext.assets.open("linux/$name").use { input -> dest.outputStream().use { input.copyTo(it) } }
            FileOps.chmod(dest, FileOps.octal("755"))
        }
    }

    private fun requireProot() {
        if (!proot.isBundled()) {
            throw IOException("PRoot absent de l'APK. Utilisez l'APK produit par GitHub Actions (scripts/fetch-proot.sh).")
        }
    }

    private fun requireInstalled(step: String) {
        requireProot()
        if (!isDone(step)) throw IOException("Installation incomplète : lancez d'abord « Installer / reprendre ».")
    }

    private fun checkCancelled() { if (cancelRequested) throw InterruptedException() }

    private fun isDone(step: String) = ::paths.isInitialized && paths.marker(step).isFile
    private fun markDone(step: String) {
        paths.state.mkdirs()
        paths.marker(step).writeText(System.currentTimeMillis().toString())
        notifyState()
    }

    private fun randomPassword(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rnd = SecureRandom()
        return (1..8).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
    }

    private fun notifyState() { for (l in listeners) l.onStateChanged() }
    private fun notifyDisplay(url: String) { for (l in listeners) l.onDisplayReady(url) }
}
