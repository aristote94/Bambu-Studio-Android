package io.github.aristote94.bambumobile

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Téléchargements HTTPS avec vérification SHA-256. */
object Downloader {
    private const val USER_AGENT = "BambuStudioAndroid/0.2.1"

    fun fetchText(url: String): String {
        val conn = open(url)
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} pour $url")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Télécharge [url] vers [dest] et vérifie l'empreinte. Un fichier déjà présent et valide est réutilisé.
     */
    fun download(
        url: String,
        dest: File,
        expectedSha256: String,
        onProgress: (done: Long, total: Long) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        if (dest.isFile && sha256(dest).equals(expectedSha256, ignoreCase = true)) {
            RuntimeLog.add("Archive déjà téléchargée et vérifiée : ${dest.name}")
            return
        }
        dest.parentFile?.mkdirs()
        val partial = File(dest.path + ".part")
        val conn = open(url)
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} pour $url")
            val total = conn.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var lastReport = 0L
            conn.inputStream.use { input ->
                FileOutputStream(partial).use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        if (isCancelled()) throw InterruptedException("Téléchargement annulé")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (done - lastReport > 2_000_000) {
                            lastReport = done
                            onProgress(done, total)
                        }
                    }
                }
            }
            onProgress(done, total)
            val actual = hex(digest.digest())
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                partial.delete()
                throw IOException("Empreinte SHA-256 invalide pour ${dest.name} (attendu $expectedSha256, obtenu $actual)")
            }
            if (dest.exists()) dest.delete()
            if (!partial.renameTo(dest)) throw IOException("Impossible de renommer ${partial.name}")
        } finally {
            conn.disconnect()
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(65536)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return hex(digest.digest())
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        return conn
    }
}
