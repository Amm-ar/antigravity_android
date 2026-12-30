package com.antigravity.android.core.runtime

import android.system.Os
import com.antigravity.android.core.DistroId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Progress updates emitted while downloading or extracting a rootfs archive.
 */
data class RootfsInstallProgress(
    val message: String,
    val fraction: Float? = null,
)

/**
 * Downloads and extracts Alpine Linux or Ubuntu rootfs `.tar.gz` archives into the app's rootfs directory.
 * Uses a pure-Kotlin tar.gz extractor with [Os.symlink] and [Os.chmod] to avoid Android toybox `tar`
 * rejecting rootfs symlinks like `/bin/busybox`.
 */
class RootfsInstaller(private val rootfsDir: File) {

    /**
     * Returns true when a basic Linux filesystem appears to be extracted inside [rootfsDir].
     */
    fun isRootfsInstalled(): Boolean {
        return File(rootfsDir, "bin/sh").exists() ||
            File(rootfsDir, "bin/ash").exists() ||
            File(rootfsDir, "bin/bash").exists() ||
            File(rootfsDir, "bin/busybox").exists()
    }

    /**
     * Default official minirootfs / base tarball URL for the given [DistroId].
     * Returns `null` for [DistroId.CUSTOM].
     */
    fun defaultDownloadUrl(distro: DistroId, arch: String = "aarch64"): String? = when (distro) {
        DistroId.ALPINE -> {
            val alpineArch = when (arch) {
                "arm64-v8a", "aarch64" -> "aarch64"
                "armeabi-v7a", "armv7l" -> "armv7"
                else -> "x86_64"
            }
            "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/$alpineArch/alpine-minirootfs-3.20.3-$alpineArch.tar.gz"
        }
        DistroId.UBUNTU -> {
            val ubuntuArch = when (arch) {
                "arm64-v8a", "aarch64" -> "arm64"
                "armeabi-v7a", "armv7l" -> "armhf"
                else -> "amd64"
            }
            "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.1-base-$ubuntuArch.tar.gz"
        }
        DistroId.CUSTOM -> null
    }

    /**
     * Downloads a `.tar.gz` archive from [urlString] into [targetArchive].
     */
    suspend fun downloadArchive(
        urlString: String,
        targetArchive: File,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress(RootfsInstallProgress("Connecting to $urlString…", 0f))
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("Download failed with HTTP ${conn.responseCode}")
                }
                val totalBytes = conn.contentLengthLong
                targetArchive.parentFile?.mkdirs()
                conn.inputStream.use { input ->
                    FileOutputStream(targetArchive).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val fraction = if (totalBytes > 0) {
                                (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            val mb = downloaded / (1024.0 * 1024.0)
                            onProgress(RootfsInstallProgress(String.format("Downloaded %.1f MB…", mb), fraction))
                        }
                    }
                }
                onProgress(RootfsInstallProgress("Download complete.", 1f))
                targetArchive
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * Extracts a `.tar.gz` rootfs archive into [rootfsDir] in pure Kotlin, preserving symlinks
     * and POSIX executable permissions without relying on Android toybox `tar`.
     */
    suspend fun extractArchive(
        archiveFile: File,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(archiveFile.isFile) { "Archive not found: ${archiveFile.absolutePath}" }
            rootfsDir.mkdirs()
            onProgress(RootfsInstallProgress("Extracting ${archiveFile.name}…"))

            val header = ByteArray(512)
            val copyBuf = ByteArray(32 * 1024)
            var extractedCount = 0

            GZIPInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { gz ->
                while (true) {
                    val read = readFully(gz, header)
                    if (read < 512) break
                    if (header.all { it == 0.toByte() }) break

                    val rawName = readCString(header, 0, 100)
                    val prefix = readCString(header, 345, 155)
                    val fullName = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
                    val cleanName = fullName.removePrefix("./").removePrefix("/")
                    val mode = parseOctal(header, 100, 8)
                    val size = parseOctal(header, 124, 12)
                    val typeFlag = header[156].toInt().toChar()
                    val linkName = readCString(header, 157, 100)

                    if (cleanName.isNotEmpty() && !cleanName.contains("..")) {
                        val target = File(rootfsDir, cleanName)
                        when (typeFlag) {
                            '5' -> { // Directory
                                target.mkdirs()
                                if (mode > 0) runCatching { Os.chmod(target.absolutePath, mode.toInt() and 0xFFF) }
                            }
                            '2' -> { // Symlink (do NOT resolve against Android host root)
                                target.parentFile?.mkdirs()
                                if (target.exists()) target.delete()
                                runCatching { Os.symlink(linkName, target.absolutePath) }
                            }
                            '1' -> { // Hardlink
                                target.parentFile?.mkdirs()
                                val orig = File(rootfsDir, linkName.removePrefix("./").removePrefix("/"))
                                if (target.exists()) target.delete()
                                if (orig.exists()) {
                                    runCatching { Os.link(orig.absolutePath, target.absolutePath) }
                                }
                            }
                            '0', '\u0000' -> { // Regular file
                                target.parentFile?.mkdirs()
                                FileOutputStream(target).use { out ->
                                    var remaining = size
                                    while (remaining > 0) {
                                        val toRead = minOf(remaining, copyBuf.size.toLong()).toInt()
                                        val n = gz.read(copyBuf, 0, toRead)
                                        if (n <= 0) break
                                        out.write(copyBuf, 0, n)
                                        remaining -= n
                                    }
                                }
                                if (mode > 0) runCatching { Os.chmod(target.absolutePath, mode.toInt() and 0xFFF) }
                            }
                            else -> {
                                skipFully(gz, size)
                            }
                        }
                    } else {
                        skipFully(gz, size)
                    }

                    // Advance to 512-byte boundary for file data if not already consumed
                    val padding = (512 - (size % 512)) % 512
                    if (typeFlag != '0' && typeFlag != '\u0000' && size > 0) {
                        // Already skipped above
                    }
                    if (padding > 0 && (typeFlag == '0' || typeFlag == '\u0000')) {
                        skipFully(gz, padding)
                    }

                    extractedCount++
                    if (extractedCount % 250 == 0) {
                        onProgress(RootfsInstallProgress("Extracted $extractedCount entries…"))
                    }
                }
            }

            onProgress(RootfsInstallProgress("Extracted $extractedCount entries.", 1f))
        }
    }

    private fun readFully(input: GZIPInputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun skipFully(input: GZIPInputStream, count: Long) {
        var remaining = count
        val tmp = ByteArray(4096)
        while (remaining > 0) {
            val toRead = minOf(remaining, tmp.size.toLong()).toInt()
            val n = input.read(tmp, 0, toRead)
            if (n <= 0) break
            remaining -= n
        }
    }

    private fun readCString(buf: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val limit = (offset + length).coerceAtMost(buf.size)
        while (end < limit && buf[end] != 0.toByte()) {
            end++
        }
        return String(buf, offset, end - offset, Charsets.UTF_8).trim()
    }

    private fun parseOctal(buf: ByteArray, offset: Int, length: Int): Long {
        val str = readCString(buf, offset, length).trim()
        if (str.isEmpty()) return 0L
        return str.toLongOrNull(8) ?: 0L
    }
}
