package io.github.aristote94.bambumobile

import android.content.Context
import java.io.File

/**
 * Emplacements utilisés par le runtime. Tout se trouve dans le stockage privé de l'application.
 *
 * Correspondances hôte -> invité (PRoot) :
 *  - [rootfs]  -> /            (Ubuntu ARM64)
 *  - [home]    -> /root        (partagé entre Ubuntu et Bambu Studio)
 *  - [tmp]     -> /tmp         (partagé : socket X11 /tmp/.X11-unix/X1)
 */
class RuntimePaths(context: Context) {
    val files: File = context.filesDir
    val nativeDir = File(context.applicationInfo.nativeLibraryDir)

    val proot = File(nativeDir, "libproot.so")
    val loader = File(nativeDir, "libproot-loader.so")
    val talloc = File(nativeDir, "libtalloc.so")

    val libLinks = File(files, "lib-links")
    val rootfs = File(files, "ubuntu")
    val rootfsPartial = File(files, "ubuntu.partial")
    val home = File(files, "home")
    val tmp = File(files, "tmp")
    val shm = File(tmp, ".shm")
    val prootTmp = File(files, "proot-tmp")
    val bambuRoot = File(files, "bambu-root")
    val fakeProc = File(files, "fake-proc")
    val state = File(files, "state")
    val downloads = File(files, "downloads")
    val logFile = File(files, "logs/runtime.log")

    val imports = File(home, "Imports")
    val exports = File(home, "Exports")
    val androidDir = File(home, ".bambu-android")
    val bambuPathsEnv = File(androidDir, "paths.env")
    val vncPasswordFile = File(androidDir, "vnc-password")

    /** Répertoire des scripts dans le rootfs (/opt/bambu-android). */
    val scriptsDir = File(rootfs, "opt/bambu-android")

    fun marker(step: String) = File(state, "$step.done")

    /** Convertit un chemin invité sous /root en chemin hôte. */
    fun hostPathForGuest(guest: String): File? {
        val clean = guest.trim()
        if (!clean.startsWith("/root/") || clean.contains("/../")) return null
        return File(home, clean.removePrefix("/root/"))
    }
}
