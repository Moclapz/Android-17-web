package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

@Serializable
data class VerifiedRecord(
    val size: Long,
    val lastModified: Long,
    val sha256: String
)

enum class AssetStatus {
    MISSING,
    PARTIAL,
    DOWNLOADING,
    VERIFYING,
    VERIFIED,
    ERROR
}

data class AssetProgress(
    val asset: ReleaseAsset,
    val status: AssetStatus,
    val downloadedBytes: Long = 0L,
    val errorMessage: String? = null
) {
    val fraction: Float
        get() = if (asset.size > 0L) (downloadedBytes.toFloat() / asset.size.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Native Android port of local/run.mjs resumable downloader, streaming SHA-256 verifier,
 * and zip-slip-safe site unpacker. Uses 64 KB buffers to keep memory footprint tiny on 4 GB RAM devices.
 */
class ReleaseDownloader(private val dataDir: File) {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val verifiedFile = File(dataDir, "verified.json")
    private val siteDir = File(dataDir, "site")

    init {
        dataDir.mkdirs()
    }

    private fun loadVerifiedMap(): MutableMap<String, VerifiedRecord> {
        if (!verifiedFile.isFile) return mutableMapOf()
        return try {
            json.decodeFromString<Map<String, VerifiedRecord>>(verifiedFile.readText()).toMutableMap()
        } catch (_: Throwable) {
            mutableMapOf()
        }
    }

    private fun saveVerifiedMap(map: Map<String, VerifiedRecord>) {
        try {
            dataDir.mkdirs()
            verifiedFile.writeText(json.encodeToString(map))
        } catch (_: IOException) {
        }
    }

    fun inspectAll(): Map<String, AssetProgress> {
        val verified = loadVerifiedMap()
        return ReleaseCatalog.allAssets.associate { asset ->
            val file = File(dataDir, asset.name)
            val part = File(dataDir, "${asset.name}.part")
            val progress = when {
                file.isFile && file.length() == asset.size -> {
                    val rec = verified[asset.name]
                    if (rec != null && rec.size == file.length() && rec.sha256 == asset.sha256) {
                        AssetProgress(asset, AssetStatus.VERIFIED, asset.size)
                    } else {
                        AssetProgress(asset, AssetStatus.PARTIAL, file.length())
                    }
                }
                part.isFile && part.length() > 0L -> {
                    AssetProgress(asset, AssetStatus.PARTIAL, part.length().coerceAtMost(asset.size))
                }
                else -> AssetProgress(asset, AssetStatus.MISSING, 0L)
            }
            asset.name to progress
        }
    }

    fun isLocalHostReady(): Boolean {
        val statuses = inspectAll()
        val pageOk = statuses[ReleaseCatalog.pageAsset.name]?.status == AssetStatus.VERIFIED
        val imageOk = statuses[ReleaseCatalog.imageAsset.name]?.status == AssetStatus.VERIFIED
        val anyPhoneOk = ReleaseCatalog.phoneProfiles.any { profile ->
            profile.files.all { statuses[it.name]?.status == AssetStatus.VERIFIED }
        }
        val siteUnpacked = File(siteDir, ".page-sha256").let {
            it.isFile && it.readText().trim() == ReleaseCatalog.pageAsset.sha256
        }
        return pageOk && imageOk && anyPhoneOk && siteUnpacked
    }

    fun totalUsedBytes(): Long {
        if (!dataDir.exists()) return 0L
        return dataDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    suspend fun downloadAndVerify(
        asset: ReleaseAsset,
        onUpdate: (AssetProgress) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            dataDir.mkdirs()
            val target = File(dataDir, asset.name)
            val part = File(dataDir, "${asset.name}.part")
            val verified = loadVerifiedMap()

            // Fast path if already verified
            if (target.isFile && target.length() == asset.size) {
                val rec = verified[asset.name]
                if (rec != null && rec.size == target.length() && rec.sha256 == asset.sha256) {
                    if (asset.name == ReleaseCatalog.pageAsset.name) unpackPageIfNeeded()
                    onUpdate(AssetProgress(asset, AssetStatus.VERIFIED, asset.size))
                    return@withContext Result.success(Unit)
                }
                onUpdate(AssetProgress(asset, AssetStatus.VERIFYING, asset.size))
                if (sha256OfFile(target) == asset.sha256) {
                    verified[asset.name] = VerifiedRecord(target.length(), target.lastModified(), asset.sha256)
                    saveVerifiedMap(verified)
                    if (asset.name == ReleaseCatalog.pageAsset.name) unpackPageIfNeeded()
                    onUpdate(AssetProgress(asset, AssetStatus.VERIFIED, asset.size))
                    return@withContext Result.success(Unit)
                } else {
                    target.delete()
                }
            }

            var existingBytes = if (part.isFile) part.length() else 0L
            if (existingBytes > asset.size) {
                part.delete()
                existingBytes = 0L
            }

            if (existingBytes < asset.size) {
                val encoded = URLEncoder.encode(asset.name, "UTF-8").replace("+", "%20")
                val url = URL(ReleaseCatalog.BASE_URL + encoded)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "wasmdroid-android/1.0")
                    if (existingBytes > 0L) {
                        setRequestProperty("Range", "bytes=$existingBytes-")
                    }
                }
                try {
                    val code = conn.responseCode
                    if (existingBytes > 0L && code != HttpURLConnection.HTTP_PARTIAL) {
                        // Server ignored Range header; restart cleanly
                        part.delete()
                        existingBytes = 0L
                    }
                    if (code !in 200..299) {
                        throw IOException("HTTP $code downloading ${asset.name}")
                    }

                    RandomAccessFile(part, "rw").use { raf ->
                        raf.seek(existingBytes)
                        val buf = ByteArray(65536) // 64 KB low-RAM streaming buffer
                        var downloaded = existingBytes
                        var lastEmitMs = 0L
                        onUpdate(AssetProgress(asset, AssetStatus.DOWNLOADING, downloaded))

                        conn.inputStream.use { input ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                if (downloaded + n > asset.size) {
                                    throw IOException("Received more than ${asset.size} bytes for ${asset.name}")
                                }
                                raf.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 150L || downloaded == asset.size) {
                                    lastEmitMs = now
                                    onUpdate(AssetProgress(asset, AssetStatus.DOWNLOADING, downloaded))
                                }
                            }
                        }
                        if (downloaded != asset.size) {
                            throw IOException("Incomplete download: $downloaded / ${asset.size} bytes")
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }

            // Streaming SHA-256 verification
            onUpdate(AssetProgress(asset, AssetStatus.VERIFYING, asset.size))
            val actualHash = sha256OfFile(part)
            if (!actualHash.equals(asset.sha256, ignoreCase = true)) {
                part.delete()
                throw IOException("SHA-256 mismatch for ${asset.name}; corrupt file removed")
            }

            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }

            val updatedVerified = loadVerifiedMap()
            updatedVerified[asset.name] = VerifiedRecord(target.length(), target.lastModified(), asset.sha256)
            saveVerifiedMap(updatedVerified)

            if (asset.name == ReleaseCatalog.pageAsset.name) {
                unpackPageIfNeeded()
            }

            onUpdate(AssetProgress(asset, AssetStatus.VERIFIED, asset.size))
            Result.success(Unit)
        } catch (t: Throwable) {
            val partLen = File(dataDir, "${asset.name}.part").takeIf { it.isFile }?.length() ?: 0L
            onUpdate(AssetProgress(asset, AssetStatus.ERROR, partLen, t.message ?: "Download failed"))
            Result.failure(t)
        }
    }

    suspend fun verifyExistingFiles(onUpdate: (AssetProgress) -> Unit) = withContext(Dispatchers.IO) {
        val verified = loadVerifiedMap()
        for (asset in ReleaseCatalog.allAssets) {
            coroutineContext.ensureActive()
            val file = File(dataDir, asset.name)
            if (!file.isFile) continue
            onUpdate(AssetProgress(asset, AssetStatus.VERIFYING, file.length()))
            val hash = sha256OfFile(file)
            if (file.length() == asset.size && hash.equals(asset.sha256, ignoreCase = true)) {
                verified[asset.name] = VerifiedRecord(file.length(), file.lastModified(), asset.sha256)
                if (asset.name == ReleaseCatalog.pageAsset.name) unpackPageIfNeeded()
                onUpdate(AssetProgress(asset, AssetStatus.VERIFIED, asset.size))
            } else {
                file.delete()
                verified.remove(asset.name)
                onUpdate(AssetProgress(asset, AssetStatus.ERROR, 0L, "SHA-256 mismatch; deleted"))
            }
        }
        saveVerifiedMap(verified)
    }

    suspend fun deleteAsset(asset: ReleaseAsset) = withContext(Dispatchers.IO) {
        File(dataDir, asset.name).delete()
        File(dataDir, "${asset.name}.part").delete()
        if (asset.name == ReleaseCatalog.pageAsset.name) {
            siteDir.deleteRecursively()
        }
        val verified = loadVerifiedMap()
        verified.remove(asset.name)
        saveVerifiedMap(verified)
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        dataDir.deleteRecursively()
        dataDir.mkdirs()
    }

    private fun unpackPageIfNeeded() {
        val mark = File(siteDir, ".page-sha256")
        if (mark.isFile && mark.readText().trim() == ReleaseCatalog.pageAsset.sha256) return
        val zipFile = File(dataDir, ReleaseCatalog.pageAsset.name)
        if (!zipFile.isFile) return

        val tempDir = File(dataDir, "site.new").apply {
            deleteRecursively()
            mkdirs()
        }
        val canonicalRoot = tempDir.canonicalPath + File.separator

        ZipInputStream(FileInputStream(zipFile).buffered(65536)).use { zis ->
            val buf = ByteArray(65536)
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name
                if (entry.isDirectory || name.endsWith("/")) {
                    zis.closeEntry()
                    continue
                }
                if (name.contains("..") || name.contains("\\") || name.contains(":")) {
                    throw IOException("Blocked unsafe zip entry path: $name")
                }
                val outFile = File(tempDir, name).canonicalFile
                if (!outFile.path.startsWith(canonicalRoot)) {
                    throw IOException("Blocked zip slip outside site dir: $name")
                }
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { fos ->
                    while (true) {
                        val n = zis.read(buf)
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                    }
                }
                zis.closeEntry()
            }
        }
        File(tempDir, ".page-sha256").writeText("${ReleaseCatalog.pageAsset.sha256}\n")
        siteDir.deleteRecursively()
        if (!tempDir.renameTo(siteDir)) {
            tempDir.copyRecursively(siteDir, overwrite = true)
            tempDir.deleteRecursively()
        }
    }

    private suspend fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
        FileInputStream(file).use { fis ->
            while (true) {
                coroutineContext.ensureActive()
                val n = fis.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
