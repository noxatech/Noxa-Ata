package com.noxa.ata.core.packs

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.noxa.ata.core.audit.LiveDataFlowMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

@Serializable
data class BoundingBox(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double
) {
    fun contains(lat: Double, lon: Double): Boolean =
        lat in minLat..maxLat && lon in minLon..maxLon
}

@Serializable
data class PackManifest(
    val id: String,
    val name: String,
    val version: String = "1.0",
    val bbox: BoundingBox,
    val mbtilesFile: String? = null,
    val demFolder: String = "dem",
    val cellsDbFile: String? = null,
    val gribFile: String? = null,
    val sha256: Map<String, String> = emptyMap()
)

enum class PackVerifyStatus(val label: String) {
    VERIFIED("DOĞRULANDI"),
    HASH_MISMATCH("HASH UYUŞMAZLIĞI"),
    MISSING_FILES("EKSİK DOSYA"),
    NO_HASH_MANIFEST("HASH TANIMI YOK")
}

data class PackFileCheck(
    val relativePath: String,
    val exists: Boolean,
    val sizeBytes: Long,
    val expectedSha256: String?,
    val actualSha256: String?,
    val matches: Boolean
)

data class LoadedSafPack(
    val manifest: PackManifest,
    val folderName: String,
    val folderUri: String,
    val totalBytes: Long,
    val hgtTiles: List<String>,
    val mbtilesPresent: Boolean,
    val cellsDbPresent: Boolean,
    val gribPresent: Boolean
)

data class PackVerificationReport(
    val packId: String,
    val packName: String,
    val status: PackVerifyStatus,
    val checks: List<PackFileCheck>
)

data class SafScanSummary(
    val rootConfigured: Boolean = false,
    val rootUri: String? = null,
    val rootDisplayName: String? = null,
    val rootAccessible: Boolean = false,
    val packs: List<LoadedSafPack> = emptyList(),
    val totalPackBytes: Long = 0L,
    val exportFileCount: Int = 0,
    val exportTotalBytes: Long = 0L,
    val refFileCount: Int = 0,
    val modelFileCount: Int = 0,
    val errors: List<String> = emptyList()
)

class SafPackManager(context: Context) {

    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun persistTreePermission(uri: Uri): Boolean {
        return runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(uri, flags)
            LiveDataFlowMonitor.logEvent("SAF", "Klasör erişimi kalıcı olarak bağlandı")
            true
        }.getOrDefault(false)
    }

    fun hasPersistedAccess(treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        val target = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return false
        val persisted = appContext.contentResolver.persistedUriPermissions.any {
            it.uri == target && it.isReadPermission
        }
        if (!persisted) return false
        val doc = DocumentFile.fromTreeUri(appContext, target)
        return doc != null && doc.exists() && doc.canRead()
    }

    suspend fun ensureStandardSubfolders(treeUriString: String?): Boolean = withContext(Dispatchers.IO) {
        val root = resolveRoot(treeUriString) ?: return@withContext false
        if (!root.canWrite()) return@withContext false
        if (LiveDataFlowMonitor.snapshot.value.diskWritesBlockedByTrainingMode) return@withContext false

        STANDARD_FOLDERS.forEach { folder ->
            if (root.findFile(folder) == null) {
                root.createDirectory(folder)
            }
        }
        LiveDataFlowMonitor.logEvent("SAF", "Standart alt klasörler doğrulandı")
        true
    }

    suspend fun scanRoot(treeUriString: String?): SafScanSummary = withContext(Dispatchers.IO) {
        if (treeUriString.isNullOrBlank()) {
            return@withContext SafScanSummary(rootConfigured = false)
        }

        val root = resolveRoot(treeUriString)
        if (root == null || !root.exists() || !root.canRead()) {
            return@withContext SafScanSummary(
                rootConfigured = true,
                rootUri = treeUriString,
                rootAccessible = false,
                errors = listOf("SAF klasör izni kaybedildi veya depolama erişilemiyor")
            )
        }

        val errors = mutableListOf<String>()
        val packs = mutableListOf<LoadedSafPack>()

        val packsDir = root.findFile(DIR_PACKS)
        if (packsDir != null && packsDir.isDirectory) {
            packsDir.listFiles()
                .filter { it.isDirectory }
                .forEach { packDir ->
                    val folderName = packDir.name ?: "unnamed"
                    val manifestDoc = packDir.findFile(MANIFEST_FILE)
                    if (manifestDoc == null || !manifestDoc.isFile) {
                        errors += "$folderName: manifest.json bulunamadı"
                        return@forEach
                    }

                    val rawManifest = readText(manifestDoc.uri)
                    if (rawManifest == null) {
                        errors += "$folderName: manifest.json okunamadı"
                        return@forEach
                    }

                    val manifest = runCatching {
                        json.decodeFromString(PackManifest.serializer(), rawManifest)
                    }.getOrElse { ex ->
                        errors += "$folderName: geçersiz manifest (${ex.message ?: "format hatası"})"
                        return@forEach
                    }

                    val demDir = findNestedDocument(packDir, manifest.demFolder)
                    val hgtTiles = demDir?.takeIf { it.isDirectory }
                        ?.listFiles()
                        ?.mapNotNull { it.name }
                        ?.filter { it.lowercase(Locale.US).endsWith(".hgt") }
                        ?.sorted()
                        .orEmpty()

                    val mbtilesPresent = !manifest.mbtilesFile.isNullOrBlank() &&
                        findNestedDocument(packDir, manifest.mbtilesFile)?.isFile == true
                    val cellsPresent = !manifest.cellsDbFile.isNullOrBlank() &&
                        findNestedDocument(packDir, manifest.cellsDbFile)?.isFile == true
                    val gribPresent = !manifest.gribFile.isNullOrBlank() &&
                        findNestedDocument(packDir, manifest.gribFile)?.isFile == true

                    packs += LoadedSafPack(
                        manifest = manifest,
                        folderName = folderName,
                        folderUri = packDir.uri.toString(),
                        totalBytes = computeDirectoryBytes(packDir),
                        hgtTiles = hgtTiles,
                        mbtilesPresent = mbtilesPresent,
                        cellsDbPresent = cellsPresent,
                        gribPresent = gribPresent
                    )
                }
        }

        val exportsDir = root.findFile(DIR_EXPORTS)
        val exportFiles = exportsDir?.takeIf { it.isDirectory }?.listFiles()?.filter { it.isFile }.orEmpty()
        val refCount = root.findFile(DIR_REF)?.takeIf { it.isDirectory }?.listFiles()?.count { it.isFile } ?: 0
        val modelCount = root.findFile(DIR_MODELS)?.takeIf { it.isDirectory }?.listFiles()?.count { it.isFile } ?: 0

        SafScanSummary(
            rootConfigured = true,
            rootUri = treeUriString,
            rootDisplayName = root.name ?: "SAF Kök Klasör",
            rootAccessible = true,
            packs = packs.sortedBy { it.manifest.name.lowercase(Locale.US) },
            totalPackBytes = packs.sumOf { it.totalBytes },
            exportFileCount = exportFiles.size,
            exportTotalBytes = exportFiles.sumOf { it.length().coerceAtLeast(0L) },
            refFileCount = refCount,
            modelFileCount = modelCount,
            errors = errors
        )
    }

    suspend fun verifyPackHashes(
        treeUriString: String?,
        pack: LoadedSafPack
    ): PackVerificationReport = withContext(Dispatchers.IO) {
        val root = resolveRoot(treeUriString)
        val packDir = root?.findFile(DIR_PACKS)?.findFile(pack.folderName)

        if (packDir == null || !packDir.isDirectory) {
            return@withContext PackVerificationReport(
                packId = pack.manifest.id,
                packName = pack.manifest.name,
                status = PackVerifyStatus.MISSING_FILES,
                checks = emptyList()
            )
        }

        if (pack.manifest.sha256.isEmpty()) {
            return@withContext PackVerificationReport(
                packId = pack.manifest.id,
                packName = pack.manifest.name,
                status = PackVerifyStatus.NO_HASH_MANIFEST,
                checks = emptyList()
            )
        }

        val checks = pack.manifest.sha256.entries.map { (relPath, expectedHex) ->
            val targetDoc = findNestedDocument(packDir, relPath)
            if (targetDoc == null || !targetDoc.isFile) {
                PackFileCheck(
                    relativePath = relPath,
                    exists = false,
                    sizeBytes = 0L,
                    expectedSha256 = expectedHex.lowercase(Locale.US),
                    actualSha256 = null,
                    matches = false
                )
            } else {
                val actual = computeSha256(targetDoc.uri)
                val normalizedExpected = expectedHex.trim().lowercase(Locale.US)
                PackFileCheck(
                    relativePath = relPath,
                    exists = true,
                    sizeBytes = targetDoc.length().coerceAtLeast(0L),
                    expectedSha256 = normalizedExpected,
                    actualSha256 = actual,
                    matches = actual != null && actual == normalizedExpected
                )
            }
        }

        val status = when {
            checks.any { !it.exists } -> PackVerifyStatus.MISSING_FILES
            checks.any { !it.matches } -> PackVerifyStatus.HASH_MISMATCH
            else -> PackVerifyStatus.VERIFIED
        }

        PackVerificationReport(
            packId = pack.manifest.id,
            packName = pack.manifest.name,
            status = status,
            checks = checks
        )
    }

    suspend fun writeExportTextFile(
        treeUriString: String?,
        fileName: String,
        mimeType: String,
        content: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val payload = content.toByteArray(Charsets.UTF_8)
        if (!LiveDataFlowMonitor.approveAndRecordDiskWrite("$DIR_EXPORTS/$fileName", payload.size.toLong())) {
            return@withContext Result.failure(
                IllegalStateException("EĞİTİM modu aktif: disk yazımı engellendi")
            )
        }

        val root = resolveRoot(treeUriString)
            ?: return@withContext Result.failure(IllegalStateException("SAF klasörü bağlı değil"))

        runCatching {
            val exportsDir = root.findFile(DIR_EXPORTS)
                ?: root.createDirectory(DIR_EXPORTS)
                ?: error("exports klasörü oluşturulamadı")

            exportsDir.findFile(fileName)?.delete()
            val outDoc = exportsDir.createFile(mimeType, fileName)
                ?: error("$fileName oluşturulamadı")

            appContext.contentResolver.openOutputStream(outDoc.uri, "wt")?.use { os ->
                os.write(payload)
                os.flush()
            } ?: error("Çıkış akışı açılamadı")

            outDoc.name ?: fileName
        }
    }

    suspend fun appendExportLine(
        treeUriString: String?,
        fileName: String,
        mimeType: String,
        line: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val normalized = if (line.endsWith("\n")) line else "$line\n"
        val payload = normalized.toByteArray(Charsets.UTF_8)

        if (!LiveDataFlowMonitor.approveAndRecordDiskWrite("$DIR_EXPORTS/$fileName", payload.size.toLong())) {
            return@withContext Result.failure(
                IllegalStateException("EĞİTİM modu aktif: disk yazımı engellendi")
            )
        }

        val root = resolveRoot(treeUriString)
            ?: return@withContext Result.failure(IllegalStateException("SAF klasörü bağlı değil"))

        runCatching {
            val exportsDir = root.findFile(DIR_EXPORTS)
                ?: root.createDirectory(DIR_EXPORTS)
                ?: error("exports klasörü oluşturulamadı")

            val target = exportsDir.findFile(fileName)
                ?: exportsDir.createFile(mimeType, fileName)
                ?: error("$fileName oluşturulamadı")

            val appended = runCatching {
                appContext.contentResolver.openOutputStream(target.uri, "wa")?.use { os ->
                    os.write(payload)
                    os.flush()
                    true
                } ?: false
            }.getOrDefault(false)

            if (!appended) {
                val existing = readText(target.uri).orEmpty()
                val combined = (existing + normalized).toByteArray(Charsets.UTF_8)
                appContext.contentResolver.openOutputStream(target.uri, "wt")?.use { os ->
                    os.write(combined)
                    os.flush()
                } ?: error("Dosyaya yazılamadı")
            }
        }
    }

    suspend fun clearExportDirectory(treeUriString: String?): Result<Int> = withContext(Dispatchers.IO) {
        val root = resolveRoot(treeUriString)
            ?: return@withContext Result.failure(IllegalStateException("SAF klasörü bağlı değil"))
        runCatching {
            val exportsDir = root.findFile(DIR_EXPORTS) ?: return@runCatching 0
            var deleted = 0
            exportsDir.listFiles().forEach { doc ->
                if (doc.isFile && doc.delete()) {
                    deleted++
                }
            }
            LiveDataFlowMonitor.logEvent("VAULT", "exports klasöründen $deleted dosya silindi")
            deleted
        }
    }

    fun findPacksForLocation(
        lat: Double,
        lon: Double,
        installed: List<LoadedSafPack>
    ): List<LoadedSafPack> = installed.filter { it.manifest.bbox.contains(lat, lon) }

    fun srtmTileName(lat: Double, lon: Double): String {
        val latFloor = floor(lat).toInt()
        val lonFloor = floor(lon).toInt()
        val ns = if (latFloor >= 0) "N" else "S"
        val ew = if (lonFloor >= 0) "E" else "W"
        return String.format(Locale.US, "%s%02d%s%03d.hgt", ns, abs(latFloor), ew, abs(lonFloor))
    }

    fun requiredSrtmTiles(lat: Double, lon: Double, includeNeighbors: Boolean = false): List<String> {
        if (!includeNeighbors) return listOf(srtmTileName(lat, lon))
        val tiles = linkedSetOf<String>()
        for (dLat in -1..1) {
            for (dLon in -1..1) {
                val sampleLat = (lat + dLat).coerceIn(-89.9, 89.9)
                val sampleLon = ((lon + dLon + 540.0) % 360.0) - 180.0
                tiles += srtmTileName(sampleLat, sampleLon)
            }
        }
        return tiles.toList()
    }

    fun computeSha256(uri: Uri): String? {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(8192)
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            } ?: return null
            digest.digest().joinToString("") { byte ->
                String.format(Locale.US, "%02x", byte)
            }
        }.getOrNull()
    }

    private fun resolveRoot(treeUriString: String?): DocumentFile? {
        if (treeUriString.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return null
        return DocumentFile.fromTreeUri(appContext, uri)
    }

    private fun findNestedDocument(baseDir: DocumentFile, relativePath: String): DocumentFile? {
        val segments = relativePath
            .replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
        var current: DocumentFile? = baseDir
        for (segment in segments) {
            current = current?.findFile(segment) ?: return null
        }
        return current
    }

    private fun computeDirectoryBytes(dir: DocumentFile): Long {
        var total = 0L
        dir.listFiles().forEach { child ->
            total += if (child.isDirectory) {
                computeDirectoryBytes(child)
            } else {
                child.length().coerceAtLeast(0L)
            }
        }
        return total
    }

    private fun readText(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            }
        }.getOrNull()
    }

    companion object {
        const val DIR_PACKS = "packs"
        const val DIR_EXPORTS = "exports"
        const val DIR_CONFIG = "config"
        const val DIR_MODELS = "models"
        const val DIR_REF = "ref"
        const val MANIFEST_FILE = "manifest.json"

        private val STANDARD_FOLDERS = listOf(
            DIR_PACKS,
            DIR_EXPORTS,
            DIR_CONFIG,
            DIR_MODELS,
            DIR_REF
        )
    }
}
