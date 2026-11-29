package io.github.aristote94.bambumobile

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission

/** Opérations sur fichiers qui ne suivent jamais les liens symboliques (un rootfs en contient d'absolus). */
object FileOps {

    fun exists(file: File): Boolean = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    fun isSymlink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    /** Supprime une arborescence sans jamais suivre un lien symbolique. */
    fun deleteTree(root: File) {
        val start = root.toPath()
        if (!Files.exists(start, LinkOption.NOFOLLOW_LINKS)) return
        if (Files.isSymbolicLink(start) || !Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) {
            Files.deleteIfExists(start)
            return
        }
        Files.walkFileTree(start, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                dir.toFile().setWritable(true, true)
                dir.toFile().setExecutable(true, true)
                dir.toFile().setReadable(true, true)
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                try { Files.deleteIfExists(file) } catch (_: IOException) {}
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    /** Crée (ou remplace) un lien symbolique. */
    fun symlink(target: String, link: File) {
        val p = link.toPath()
        if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) deleteTree(link) else Files.delete(p)
        }
        Files.createSymbolicLink(p, Paths.get(target))
    }

    /** Applique les 9 bits de permission POSIX (sans setuid/setgid/sticky). */
    fun chmod(file: File, mode: Int) {
        val perms = HashSet<PosixFilePermission>()
        if (mode and 256 != 0) perms.add(PosixFilePermission.OWNER_READ)
        if (mode and 128 != 0) perms.add(PosixFilePermission.OWNER_WRITE)
        if (mode and 64 != 0) perms.add(PosixFilePermission.OWNER_EXECUTE)
        if (mode and 32 != 0) perms.add(PosixFilePermission.GROUP_READ)
        if (mode and 16 != 0) perms.add(PosixFilePermission.GROUP_WRITE)
        if (mode and 8 != 0) perms.add(PosixFilePermission.GROUP_EXECUTE)
        if (mode and 4 != 0) perms.add(PosixFilePermission.OTHERS_READ)
        if (mode and 2 != 0) perms.add(PosixFilePermission.OTHERS_WRITE)
        if (mode and 1 != 0) perms.add(PosixFilePermission.OTHERS_EXECUTE)
        Files.setPosixFilePermissions(file.toPath(), perms)
    }

    /** Vrai si [child] (résolu) reste à l'intérieur de [root] (résolu). */
    fun isInside(root: File, child: File): Boolean {
        val r = root.canonicalPath
        val c = child.canonicalPath
        return c == r || c.startsWith(r + File.separator)
    }

    fun octal(text: String): Int = text.toInt(8)
}
