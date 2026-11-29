package io.github.aristote94.bambumobile

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream

/**
 * Extracteur .tar.gz minimal et sans dépendance (ustar, GNU longname/longlink, en-têtes pax).
 *
 * Sécurité : refuse les chemins absolus ou contenant "..", et n'écrit jamais à travers un lien
 * symbolique qui sortirait de [destination]. Les fichiers spéciaux (périphériques, FIFO) sont ignorés.
 */
class TarGzExtractor(
    private val destination: File,
    private val onProgress: (readBytes: Long) -> Unit = {},
    private val isCancelled: () -> Boolean = { false },
) {
    var filesWritten = 0; private set
    var linksCreated = 0; private set
    var skipped = 0; private set

    private val rootCanonical: File = destination.canonicalFile
    private val pendingHardLinks = ArrayList<Pair<File, File>>()
    private val directoryModes = ArrayList<Pair<File, Int>>()

    fun extract(compressed: InputStream) {
        destination.mkdirs()
        val counting = CountingStream(compressed)
        val input = BufferedInputStream(GZIPInputStream(counting, 65536), 65536)
        val header = ByteArray(BLOCK)
        var longName: String? = null
        var longLink: String? = null
        var paxPath: String? = null
        var paxLink: String? = null
        var lastReport = 0L

        while (true) {
            if (isCancelled()) throw InterruptedException("Extraction annulée")
            if (!readBlock(input, header)) break
            if (header.all { it.toInt() == 0 }) break

            var name = cString(header, 0, 100)
            val mode = parseNumber(header, 100, 8).toInt()
            val size = parseNumber(header, 124, 12)
            val type = header[156].toInt().toChar()
            var link = cString(header, 157, 100)
            val magic = cString(header, 257, 6)
            if (magic == "ustar") {
                val prefix = cString(header, 345, 155)
                if (prefix.isNotEmpty()) name = "$prefix/$name"
            }

            when (type) {
                'L' -> { longName = readString(input, size); continue }
                'K' -> { longLink = readString(input, size); continue }
                'x' -> {
                    val pax = parsePax(readBytes(input, size))
                    pax["path"]?.let { paxPath = it }
                    pax["linkpath"]?.let { paxLink = it }
                    continue
                }
                'g' -> { skipData(input, size); continue }
            }

            name = paxPath ?: longName ?: name
            link = paxLink ?: longLink ?: link
            paxPath = null; paxLink = null; longName = null; longLink = null

            val relative = sanitize(name)
            if (relative == null) {
                skipData(input, size)
                if (name.trim('/', '.').isNotEmpty()) skipped++
                continue
            }
            val target = File(destination, relative)
            val parent = target.parentFile ?: destination
            if (!FileOps.isInside(rootCanonical, parent)) {
                skipData(input, size)
                skipped++
                continue
            }
            parent.mkdirs()

            when (type) {
                '0', '\u0000', '7' -> {
                    removeExisting(target)
                    FileOutputStream(target).use { out -> copyData(input, out, size) }
                    FileOps.chmod(target, (mode and 511) or 384) // au minimum u+rw
                    filesWritten++
                }
                '5' -> {
                    if (FileOps.isSymlink(target)) Files.delete(target.toPath())
                    target.mkdirs()
                    directoryModes.add(target to ((mode and 511) or 448)) // au minimum u+rwx
                    skipData(input, size)
                }
                '2' -> {
                    removeExisting(target)
                    FileOps.symlink(link, target)
                    linksCreated++
                    skipData(input, size)
                }
                '1' -> {
                    val linkRel = sanitize(link)
                    if (linkRel != null) pendingHardLinks.add(target to File(destination, linkRel)) else skipped++
                    skipData(input, size)
                }
                else -> { // périphériques, FIFO, types inconnus
                    skipped++
                    skipData(input, size)
                }
            }

            val read = counting.count
            if (read - lastReport > 1_000_000) {
                lastReport = read
                onProgress(read)
            }
        }

        for ((linkFile, source) in pendingHardLinks) {
            if (!Files.isRegularFile(source.toPath(), LinkOption.NOFOLLOW_LINKS) || !FileOps.isInside(rootCanonical, source)) {
                skipped++
                continue
            }
            removeExisting(linkFile)
            // Android interdit souvent link() dans le stockage privé : on copie.
            Files.copy(source.toPath(), linkFile.toPath(), StandardCopyOption.COPY_ATTRIBUTES)
            filesWritten++
        }
        // Permissions des dossiers appliquées en dernier (en profondeur d'abord).
        for ((dir, m) in directoryModes.sortedByDescending { it.first.path.length }) {
            try { FileOps.chmod(dir, m) } catch (_: IOException) {}
        }
        onProgress(counting.count)
    }

    private fun removeExisting(target: File) {
        val p = target.toPath()
        if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) FileOps.deleteTree(target) else Files.delete(p)
        }
    }

    private fun readBlock(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) {
                if (off == 0) return false
                throw EOFException("Archive tar tronquée")
            }
            off += n
        }
        return true
    }

    private fun copyData(input: InputStream, out: FileOutputStream, size: Long) {
        val buf = ByteArray(65536)
        var remaining = size
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) throw EOFException("Archive tar tronquée")
            out.write(buf, 0, n)
            remaining -= n
        }
        skipPadding(input, size)
    }

    private fun readBytes(input: InputStream, size: Long): ByteArray {
        if (size > 16L * 1024 * 1024) throw IOException("En-tête tar trop grand")
        val data = ByteArray(size.toInt())
        var off = 0
        while (off < data.size) {
            val n = input.read(data, off, data.size - off)
            if (n < 0) throw EOFException("Archive tar tronquée")
            off += n
        }
        skipPadding(input, size)
        return data
    }

    private fun readString(input: InputStream, size: Long): String {
        val bytes = readBytes(input, size)
        var end = bytes.size
        while (end > 0 && bytes[end - 1].toInt() == 0) end--
        return String(bytes, 0, end, Charsets.UTF_8)
    }

    private fun skipData(input: InputStream, size: Long) {
        skipFully(input, size)
        skipPadding(input, size)
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val rem = (size % BLOCK)
        if (rem != 0L) skipFully(input, BLOCK - rem)
    }

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) throw EOFException("Archive tar tronquée")
            remaining -= n
        }
    }

    private class CountingStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L; private set
        override fun read(): Int {
            val b = super.read()
            if (b >= 0) count++
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) count += n
            return n
        }
        override fun skip(n: Long): Long {
            val s = super.skip(n)
            if (s > 0) count += s
            return s
        }
    }

    companion object {
        private const val BLOCK = 512

        /** Nettoie un chemin d'archive ; null si vide, absolu après nettoyage ou contenant "..". */
        fun sanitize(raw: String): String? {
            var p = raw.replace('\\', '/')
            while (p.startsWith("./")) p = p.substring(2)
            p = p.trimStart('/')
            p = p.trimEnd('/')
            if (p.isEmpty() || p == ".") return null
            val parts = p.split('/').filter { it.isNotEmpty() && it != "." }
            if (parts.isEmpty() || parts.any { it == ".." }) return null
            return parts.joinToString("/")
        }

        fun cString(buf: ByteArray, offset: Int, length: Int): String {
            var end = offset
            val limit = offset + length
            while (end < limit && buf[end].toInt() != 0) end++
            return String(buf, offset, end - offset, Charsets.UTF_8)
        }

        /** Nombre octal ASCII, ou binaire base-256 (bit de poids fort du premier octet). */
        fun parseNumber(buf: ByteArray, offset: Int, length: Int): Long {
            if (buf[offset].toInt() and 0x80 != 0) {
                var v = (buf[offset].toLong() and 0x7F)
                for (i in offset + 1 until offset + length) v = (v shl 8) or (buf[i].toLong() and 0xFF)
                return v
            }
            val s = cString(buf, offset, length).trim { it == ' ' || it == '\u0000' }
            return if (s.isEmpty()) 0L else s.toLong(8)
        }

        /** Enregistrements pax : "<longueur> <clé>=<valeur>\n". */
        fun parsePax(data: ByteArray): Map<String, String> {
            val result = HashMap<String, String>()
            var i = 0
            while (i < data.size) {
                var sp = i
                while (sp < data.size && data[sp] != ' '.code.toByte()) sp++
                if (sp >= data.size) break
                val len = String(data, i, sp - i, Charsets.US_ASCII).trim().toIntOrNull() ?: break
                if (len <= 0 || i + len > data.size) break
                val record = String(data, sp + 1, i + len - sp - 1, Charsets.UTF_8).removeSuffix("\n")
                val eq = record.indexOf('=')
                if (eq > 0) result[record.substring(0, eq)] = record.substring(eq + 1)
                i += len
            }
            return result
        }
    }
}
