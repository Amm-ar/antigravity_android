package com.antigravity.android.core.runtime

import com.antigravity.android.core.DistroId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Progress updates emitted while downloading or extracting a rootfs archive.
 */
data class RootfsInstallProgress(
    val message: String,
    val fraction: Float? = null,
)

/**
 * Downloads and extracts Alpine Linux or Ubuntu rootfs `.tar.gz` archives into the app's rootfs directory.
 */
class RootfsInstaller(private val rootfsDir: File) {

    /**
     * Returns true when a basic Linux filesystem appears to be extracted inside [rootfsDir].
     */
    fun isRootfsInstalled(): Boolean {
        return File(rootfsDir, "bin/sh").exists() ||
            File(rootfsDir, "bin/ash").exists() ||
            File(rootfsDir, "bin/bash").exists()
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
     * Extracts a `.tar.gz` rootfs archive into [rootfsDir] using the system `tar` binary.
     */
    suspend fun extractArchive(
        archiveFile: File,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(archiveFile.isFile) { "Archive not found: ${archiveFile.absolutePath}" }
            rootfsDir.mkdirs()
            onProgress(RootfsInstallProgress("Extracting ${archiveFile.name}…"))
            val process = ProcessBuilder(
                "tar", "-xzf", archiveFile.absolutePath, "-C", rootfsDir.absolutePath
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            val exitCode = process.waitFor()
            if (exitCode != 0) {
                throw IllegalStateException("tar exited with code $exitCode: $output")
            }
            onProgress(RootfsInstallProgress("Rootfs extracted to ${rootfsDir.absolutePath}", 1f))
        }
    }
}
