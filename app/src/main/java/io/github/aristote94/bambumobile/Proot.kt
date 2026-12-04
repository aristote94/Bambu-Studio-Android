package io.github.aristote94.bambumobile

import java.io.File
import java.io.IOException

/** Chemins (côté hôte) d'une installation Flatpak de Bambu Studio. */
data class BambuInstall(val app: File, val runtime: File, val gl: File?)

/**
 * Construit les commandes PRoot.
 *
 * PRoot est fourni par l'APK (jniLibs → nativeLibraryDir), seul emplacement exécutable pour une
 * application ciblant Android 10+. Les programmes Linux du rootfs sont chargés par le loader PRoot,
 * lui aussi situé dans nativeLibraryDir.
 */
class Proot(private val paths: RuntimePaths, private val settings: Settings) {

    fun isBundled(): Boolean = paths.proot.isFile && paths.loader.isFile && paths.talloc.isFile

    /** Prépare les dossiers hôtes, le lien libtalloc.so.2 et les faux fichiers /proc. Idempotent. */
    fun prepareHost() {
        listOf(paths.home, paths.tmp, paths.shm, paths.prootTmp, paths.libLinks, paths.fakeProc,
            paths.imports, paths.exports, paths.androidDir, paths.state).forEach { it.mkdirs() }
        FileOps.chmod(paths.tmp, FileOps.octal("777"))
        FileOps.chmod(paths.shm, FileOps.octal("777"))
        // Le binaire PRoot de Termux dépend de « libtalloc.so.2 » : Android n'extrait que des « lib*.so ».
        val talloc = File(paths.libLinks, "libtalloc.so.2")
        if (!FileOps.isSymlink(talloc) || talloc.canonicalPath != paths.talloc.canonicalPath) {
            FileOps.symlink(paths.talloc.path, talloc)
        }
        writeFakeProc()
    }

    /** Commande exécutée dans Ubuntu (bash -c). */
    fun ubuntu(command: String, extraEnv: Map<String, String> = emptyMap()): ProcessBuilder {
        val args = baseArgs(paths.rootfs)
        args += listOf("-w", "/root", "/usr/bin/env", "-i")
        args += guestEnv(
            mapOf(
                "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "SHELL" to "/bin/bash",
            ) + extraEnv
        )
        args += listOf("/bin/bash", "-c", command)
        return processBuilder(args)
    }

    /**
     * Lance Bambu Studio (Flatpak ARM64) dans une arborescence PRoot avec le runtime GNOME,
     * l'application et le pilote Mesa (GL.default).
     */
    fun bambu(install: BambuInstall, extraEnv: Map<String, String> = emptyMap()): ProcessBuilder {
        val skeleton = prepareBambuSkeleton(install)
        val runtimeFiles = File(install.runtime, "files")
        val args = baseArgs(skeleton)
        args += listOf("-b", "${runtimeFiles.path}:/usr")
        args += listOf("-b", "${File(install.app, "files").path}:/app")
        val glDir = "/usr/lib/aarch64-linux-gnu/GL/default"
        install.gl?.let { args += listOf("-b", "${File(it, "files").path}:$glDir") }
        val runtimeEtc = File(runtimeFiles, "etc")
        if (runtimeEtc.isDirectory) args += listOf("-b", "${runtimeEtc.path}:/etc")
        val ubuntuEtc = File(paths.rootfs, "etc")
        for (name in listOf("resolv.conf", "hosts", "passwd", "group", "machine-id", "localtime")) {
            val f = File(ubuntuEtc, name)
            if (f.exists()) args += listOf("-b", "${f.path}:/etc/$name")
        }
        val certs = File(ubuntuEtc, "ssl/certs/ca-certificates.crt")
        if (certs.exists()) args += listOf("-b", "${certs.path}:/etc/ssl/certs/ca-certificates.crt")
        val ubuntuFonts = File(paths.rootfs, "usr/share/fonts")
        if (ubuntuFonts.isDirectory) args += listOf("-b", "${ubuntuFonts.path}:/run/bsa-fonts")
        for (name in listOf("start-bambu.sh", "bambu-fonts.conf")) {
            args += listOf("-b", "${File(paths.scriptsDir, name).path}:/opt/bambu-android/$name")
        }

        args += listOf("-w", "/root", "/usr/bin/env", "-i")
        val gl = "$glDir/lib"
        args += guestEnv(
            mapOf(
                "PATH" to "/app/bin:/usr/bin:/bin",
                "DISPLAY" to ":1",
                "XDG_RUNTIME_DIR" to "/tmp/runtime-root",
                "XDG_DATA_DIRS" to "/app/share:/usr/share",
                "XDG_CONFIG_DIRS" to "/app/etc/xdg:/etc/xdg",
                "LD_LIBRARY_PATH" to "/app/lib:$gl:/usr/lib/aarch64-linux-gnu:/usr/lib",
                "LIBGL_DRIVERS_PATH" to "$gl/dri",
                "__EGL_VENDOR_LIBRARY_DIRS" to "$glDir/share/glvnd/egl_vendor.d",
                "LIBGL_ALWAYS_SOFTWARE" to "1",
                "GALLIUM_DRIVER" to "llvmpipe",
                "GDK_BACKEND" to "x11",
                "NO_AT_BRIDGE" to "1",
                "GSETTINGS_BACKEND" to "memory",
                "GIO_USE_VFS" to "local",
                // Glycin 2.2+ reconnaît cette valeur exacte en mode Auto, y compris via GdkPixbuf.
                "GLYCIN_DISABLE_SANDBOX" to "i-know-the-risks",
                "FONTCONFIG_FILE" to "/opt/bambu-android/bambu-fonts.conf",
                "WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS" to "1",
                "WEBKIT_DISABLE_COMPOSITING_MODE" to "1",
                "SSL_CERT_FILE" to "/etc/ssl/certs/ca-certificates.crt",
                "FLATPAK_ID" to BAMBU_APP_ID,
                "LC_ALL" to "C.UTF-8",
            ) + extraEnv
        )
        args += listOf("/bin/sh", "/opt/bambu-android/start-bambu.sh")
        return processBuilder(args)
    }

    private fun baseArgs(rootfs: File): MutableList<String> {
        val args = mutableListOf(
            paths.proot.path,
            "--kill-on-exit",
            "--link2symlink",
            "-0",
            "-r", rootfs.path,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "/dev/urandom:/dev/random",
            "-b", "${paths.shm.path}:/dev/shm",
            "-b", "${paths.tmp.path}:/tmp",
            "-b", "${paths.home.path}:/root",
        )
        // --link2symlink remplace les liens physiques (très utilisés par Flatpak/ostree) par des liens
        // symboliques vers des chemins ABSOLUS de l'hôte (/data/data/<app>/files/home/...). On expose
        // donc le dossier home aussi sous son chemin hôte réel, dans Ubuntu comme dans le bac à sable Bambu.
        for (hostHome in identityHomePaths()) args += listOf("-b", "$hostHome:$hostHome")
        for (name in FAKE_PROC.keys) {
            if (!canRead(File("/proc/$name"))) args += listOf("-b", "${File(paths.fakeProc, name).path}:/proc/$name")
        }
        return args
    }

    /** Chemins hôtes du dossier home (/data/data/... et /data/user/0/... selon l'appareil). */
    private fun identityHomePaths(): List<String> {
        val result = LinkedHashSet<String>()
        result.add(paths.home.absolutePath)
        try { result.add(paths.home.canonicalPath) } catch (_: IOException) {}
        val pkg = paths.files.parentFile?.name
        if (pkg != null) {
            for (base in listOf("/data/data/$pkg", "/data/user/0/$pkg")) {
                val candidate = File("$base/files/home")
                if (candidate.isDirectory) result.add(candidate.absolutePath)
            }
        }
        return result.toList()
    }

    /** Décrit /usr/bin/env du runtime (diagnostic : fichier, lien et cible). */
    fun describeRuntimeEnv(install: BambuInstall): String {
        val env = File(install.runtime, "files/bin/env")
        return try {
            val p = env.toPath()
            when {
                java.nio.file.Files.isSymbolicLink(p) -> {
                    val target = java.nio.file.Files.readSymbolicLink(p).toString()
                    "lien -> $target (cible ${if (File(env.parentFile, target).exists() || File(target).exists()) "présente" else "ABSENTE"})"
                }
                env.isFile -> "fichier (${env.length()} o)"
                else -> "ABSENT"
            }
        } catch (e: IOException) {
            "illisible (${e.message})"
        }
    }

    private fun guestEnv(vars: Map<String, String>): List<String> {
        val base = linkedMapOf(
            "HOME" to "/root",
            "USER" to "root",
            "LOGNAME" to "root",
            "LANG" to "C.UTF-8",
            "TERM" to "xterm-256color",
            "TMPDIR" to "/tmp",
        )
        base.putAll(vars)
        return base.map { (k, v) -> "$k=$v" }
    }

    private fun processBuilder(args: List<String>): ProcessBuilder {
        val pb = ProcessBuilder(args)
        pb.redirectErrorStream(true)
        pb.directory(paths.files)
        val env = pb.environment()
        env.remove("LD_PRELOAD")
        env["PROOT_LOADER"] = paths.loader.path
        env["PROOT_TMP_DIR"] = paths.prootTmp.path
        env["LD_LIBRARY_PATH"] = "${paths.libLinks.path}:${paths.nativeDir.path}"
        if (settings.noSeccomp) env["PROOT_NO_SECCOMP"] = "1" else env.remove("PROOT_NO_SECCOMP")
        return pb
    }

    /** Racine minimale pour le bac à sable Bambu : liens bin/lib/sbin vers /usr comme le fait Flatpak. */
    private fun prepareBambuSkeleton(install: BambuInstall): File {
        val root = paths.bambuRoot
        for (dir in listOf("usr", "app", "etc", "tmp", "root", "dev", "proc", "sys",
            "run/bsa-fonts", "opt/bambu-android", "var/tmp", "home", "mnt")) {
            File(root, dir).mkdirs()
        }
        val runtimeFiles = File(install.runtime, "files")
        for (name in listOf("bin", "sbin", "lib", "lib32", "lib64")) {
            val link = File(root, name)
            if (FileOps.exists(File(runtimeFiles, name))) {
                FileOps.symlink("usr/$name", link)
            } else if (FileOps.isSymlink(link)) {
                link.delete()
            }
        }
        return root
    }

    private fun writeFakeProc() {
        for ((name, content) in FAKE_PROC) {
            val f = File(paths.fakeProc, name)
            if (!f.isFile) f.writeText(content)
        }
    }

    private fun canRead(file: File): Boolean = try {
        file.inputStream().use { it.read() }
        true
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    }

    companion object {
        const val BAMBU_APP_ID = "com.bambulab.BambuStudio"

        /** Remplaçants de fichiers /proc que SELinux empêche souvent de lire (comme proot-distro). */
        private val FAKE_PROC = linkedMapOf(
            "loadavg" to "0.12 0.07 0.02 2/165 765\n",
            "uptime" to "7713.24 50000.00\n",
            "version" to "Linux version 6.2.1-PRoot (proot@android) #1 SMP PREEMPT\n",
            "stat" to "cpu  1957 0 2877 93280 262 342 254 87 0 0\n" +
                "cpu0 31 0 226 12027 82 10 4 9 0 0\n" +
                "intr 63361 0 9 0 0 0 0 3 0 1 0 0 0 0 0 0 0 0\n" +
                "ctxt 38014093\nbtime 1694292441\nprocesses 26442\nprocs_running 1\nprocs_blocked 0\n",
            "vmstat" to "nr_free_pages 1743136\nnr_zone_inactive_anon 179281\nnr_zone_active_anon 7183\n" +
                "pgpgin 0\npgpgout 0\npswpin 0\npswpout 0\n",
        )
    }
}
