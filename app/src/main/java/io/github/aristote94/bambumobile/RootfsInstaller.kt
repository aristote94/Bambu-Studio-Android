package io.github.aristote94.bambumobile

import java.io.File
import java.io.IOException
import java.security.SecureRandom

/** Télécharge, vérifie et installe Ubuntu Base 24.04 ARM64 dans le stockage privé. */
class RootfsInstaller(private val paths: RuntimePaths) {

    fun install(isCancelled: () -> Boolean) {
        if (FileOps.exists(paths.rootfs)) throw IOException("Rootfs Ubuntu existant incomplet. Les fichiers ont été conservés.")
        RuntimeLog.add("Recherche de la dernière Ubuntu Base 24.04 ARM64…")
        val sums = Downloader.fetchText(BASE_URL + "SHA256SUMS")
        val (sha, name) = pickArchive(sums)
            ?: throw IOException("Aucune archive ubuntu-base 24.04 arm64 dans SHA256SUMS")
        RuntimeLog.add("Archive : $name")
        RuntimeLog.add("SHA-256 attendu : $sha")

        val archive = File(paths.downloads, name)
        Downloader.download(BASE_URL + name, archive, sha, { done, total ->
            val pct = if (total > 0) " (${done * 100 / total} %)" else ""
            RuntimeLog.add("Téléchargement : ${done / 1_048_576} Mio$pct")
        }, isCancelled)

        RuntimeLog.add("Extraction du système Ubuntu…")
        FileOps.deleteTree(paths.rootfsPartial)
        paths.rootfsPartial.mkdirs()
        val total = archive.length()
        val extractor = TarGzExtractor(paths.rootfsPartial, { read ->
            if (total > 0) RuntimeLog.add("Extraction : ${read * 100 / total} %")
        }, isCancelled)
        archive.inputStream().use { extractor.extract(it) }
        RuntimeLog.add("Extraction terminée : ${extractor.filesWritten} fichiers, ${extractor.linksCreated} liens, ${extractor.skipped} entrées ignorées")

        if (!File(paths.rootfsPartial, "etc/os-release").let { FileOps.exists(it) }) {
            throw IOException("Rootfs incomplet : etc/os-release absent")
        }
        if (!paths.rootfsPartial.renameTo(paths.rootfs)) throw IOException("Impossible d'activer le rootfs")
        configure()
        archive.delete()
        RuntimeLog.add("Ubuntu installé dans le stockage privé de l'application.")
    }

    /** Fichiers de configuration nécessaires sous PRoot (DNS, hôtes, apt, machine-id). Idempotent. */
    fun configure() {
        val etc = File(paths.rootfs, "etc")
        val resolv = File(etc, "resolv.conf")
        if (FileOps.exists(resolv)) FileOps.deleteTree(resolv) // souvent un lien vers systemd-resolved
        resolv.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\nnameserver 9.9.9.9\n")

        File(etc, "hosts").writeText("127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n")

        val machineId = File(etc, "machine-id")
        if (!machineId.isFile || machineId.readText().trim().length != 32) {
            val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            machineId.writeText(Downloader.hex(bytes) + "\n")
        }

        val aptConf = File(etc, "apt/apt.conf.d/99-bambu-android")
        aptConf.parentFile?.mkdirs()
        aptConf.writeText(
            """
            // PRoot : pas de changement d'utilisateur réel pour le bac à sable apt.
            APT::Sandbox::User "root";
            Acquire::Retries "3";
            Dpkg::Options { "--force-confdef"; "--force-confold"; };
            """.trimIndent() + "\n"
        )

        // Empêche les scripts de paquets de démarrer des services (pas de systemd sous PRoot).
        val policy = File(paths.rootfs, "usr/sbin/policy-rc.d")
        policy.parentFile?.mkdirs()
        policy.writeText("#!/bin/sh\nexit 101\n")
        FileOps.chmod(policy, FileOps.octal("755"))

        File(paths.rootfs, "opt/bambu-android").mkdirs()
        File(paths.rootfs, "var/tmp").mkdirs()
    }

    companion object {
        const val BASE_URL = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/"

        private val LINE = Regex("""^([0-9a-fA-F]{64})\s+\*?(ubuntu-base-24\.04(?:\.(\d+))?-base-arm64\.tar\.gz)\s*$""")

        /** Choisit l'archive arm64 de la version ponctuelle la plus récente. */
        fun pickArchive(sums: String): Pair<String, String>? =
            sums.lineSequence()
                .mapNotNull { LINE.matchEntire(it.trim()) }
                .maxByOrNull { it.groupValues[3].toIntOrNull() ?: 0 }
                ?.let { it.groupValues[1].lowercase() to it.groupValues[2] }
    }
}
