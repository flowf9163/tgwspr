package com.f1ndle.tgwsproxy.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateArtifact(
    val abi: String,
    val versionCode: Long,
    val url: String,
    val sha256: String,
    val size: Long,
)

data class UpdateInfo(
    val version: String,
    val versionCode: Long,
    val notes: String,
    val artifact: UpdateArtifact,
    val mandatory: Boolean,
)

class UpdateChecker(private val context: Context) {

    suspend fun checkForUpdate(
        installedVersionCode: Long,
        channel: String = "stable",
    ): Result<UpdateInfo?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = if (channel == "beta") API_BETA_URL else API_URL
                val body = httpGet(url)
                parseManifest(body, installedVersionCode)
            }
        }

    suspend fun download(
        info: UpdateInfo,
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val directory = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(directory, "tgws-${info.version}-${info.artifact.abi}.apk")
            // Keep only the APK this check needs; older downloads are dead
            // weight and can be tens of megabytes each.
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.name != target.name) file.delete()
            }
            if (isValidCached(target, info.artifact)) {
                onProgress(100, target.length(), target.length())
                return@runCatching target
            }

            val partial = File(directory, "${target.name}.part")
            partial.delete()
            val url = validateUrl(info.artifact.url)
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                // Redirects are refused rather than followed: the host check
                // above only covers the URL from the manifest, and the default
                // follower would happily leave it for another host or for
                // plain HTTP.
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.android.package-archive")
                setRequestProperty("User-Agent", userAgent())
            }

            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IOException("Сервер вернул HTTP $code")
                }
                val expected = info.artifact.size
                if (expected <= 0 || expected > MAX_APK_BYTES) {
                    throw IOException("Некорректный размер обновления")
                }
                val declared = connection.contentLengthLong
                if (declared > MAX_APK_BYTES) {
                    throw IOException("Обновление слишком большое")
                }

                connection.inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        var lastPercent = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_APK_BYTES) {
                                throw IOException("Обновление слишком большое")
                            }
                            output.write(buffer, 0, read)
                            val percent = ((total * 100) / expected).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent, total, expected)
                            }
                        }
                    }
                }

                if (partial.length() != expected) {
                    throw IOException("Размер загруженного файла не совпадает")
                }
                if (sha256(partial) != info.artifact.sha256) {
                    throw IOException("Контрольная сумма обновления не совпадает")
                }
                validateArchive(partial, info.artifact.versionCode)
                target.delete()
                if (!partial.renameTo(target)) {
                    throw IOException("Не удалось сохранить обновление")
                }
                onProgress(100, target.length(), target.length())
                target
            } finally {
                connection.disconnect()
                if (partial.exists()) partial.delete()
            }
        }
    }

    fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun install(apk: File): Result<Unit> = runCatching {
        if (!apk.isFile) throw IOException("Файл обновления не найден")
        if (!canInstallPackages()) throw SecurityException("Нет разрешения на установку")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newRawUri("apk", uri)
        }
        context.startActivity(intent)
    }

    fun openInstallPermissionSettings() {
        val packageUri = Uri.parse("package:${context.packageName}")
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            context.startActivity(
                Intent(Settings.ACTION_SECURITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun parseManifest(body: String, installedVersionCode: Long): UpdateInfo? {
        val root = JSONObject(body)
        if (root.optInt("schema", 0) != 1) {
            throw IOException("Неизвестный формат обновления")
        }
        val artifacts = root.optJSONObject("artifacts")
            ?: throw IOException("В ответе нет списка файлов")
        val abi = selectAbi(artifacts)
            ?: throw IOException("Нет сборки для вашего устройства")
        val artifactJson = artifacts.getJSONObject(abi)
        val artifact = UpdateArtifact(
            abi = abi,
            versionCode = artifactJson.getLong("versionCode"),
            url = artifactJson.getString("url"),
            sha256 = artifactJson.getString("sha256"),
            size = artifactJson.getLong("size"),
        )
        // versionCode carries an ABI offset (0-3), so a universal build and an
        // arm64 build of the same release differ by 2. Compare the base code:
        // switching ABIs is not an update, and the store only ever moves the
        // base by 10 per patch.
        if (artifact.versionCode / 10 <= installedVersionCode / 10) return null
        if (artifact.sha256.length != 64) {
            throw IOException("Некорректная контрольная сумма обновления")
        }
        val minimum = root.optLong("minSupportedVersionCode", 0L)
        return UpdateInfo(
            version = root.optString("version", "?"),
            versionCode = artifact.versionCode,
            notes = root.optString("notes", "").trim(),
            artifact = artifact,
            mandatory = installedVersionCode < minimum,
        )
    }

    private fun selectAbi(artifacts: JSONObject): String? {
        for (abi in Build.SUPPORTED_ABIS) {
            if (artifacts.has(abi)) return abi
        }
        return if (artifacts.has("universal")) "universal" else null
    }

    private fun validateArchive(apk: File, expectedVersionCode: Long) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archive = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IOException("Скачанный файл не является APK")
        if (archive.packageName != context.packageName) {
            throw IOException("APK принадлежит другому приложению")
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode.toLong()
        }
        if (archiveCode != expectedVersionCode) {
            throw IOException("Версия скачанного APK не совпадает")
        }
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        val expectedSigners = signingDigests(installed)
        val actualSigners = signingDigests(archive)
        if (expectedSigners.isEmpty() || actualSigners.isEmpty()) {
            throw IOException("Не удалось проверить подпись APK")
        }
        if (expectedSigners != actualSigners) {
            throw IOException("Подпись скачанного APK не совпадает с установленной")
        }
    }

    @Suppress("DEPRECATION")
    private fun signingDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        } ?: return emptySet()
        return signatures.mapTo(mutableSetOf()) { signature -> sha256(signature.toByteArray()) }
    }

    private fun isValidCached(file: File, artifact: UpdateArtifact): Boolean =
        file.isFile &&
            file.length() == artifact.size &&
            sha256(file) == artifact.sha256

    private fun httpGet(rawUrl: String): String {
        val url = validateUrl(rawUrl)
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = false
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent())
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Сервер обновлений вернул HTTP $code")
            }
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_MANIFEST_BYTES) {
                        throw IOException("Ответ сервера слишком большой")
                    }
                    output.write(buffer, 0, read)
                }
            }
            return output.toString(Charsets.UTF_8.name())
        } finally {
            connection.disconnect()
        }
    }

    private fun validateUrl(raw: String): URL {
        val url = URL(raw)
        if (url.protocol != "https") {
            throw IOException("Обновления должны скачиваться по HTTPS")
        }
        if (url.host != UPDATE_HOST) {
            throw IOException("Неожиданный адрес сервера обновлений")
        }
        if (url.port != -1 && url.port != 443) {
            throw IOException("Неожиданный порт сервера обновлений")
        }
        return url
    }

    private fun userAgent(): String {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val name = packageInfo.versionName ?: "?"
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            packageInfo.versionCode.toLong()
        }
        return "TGWSProxy/$name ($code) Android"
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        private const val UPDATE_HOST = "ota.f1ndle.biz"
        private const val API_URL = "https://ota.f1ndle.biz/api/app.json"
        private const val API_BETA_URL = "https://ota.f1ndle.biz/api/app-beta.json"
        private const val MAX_MANIFEST_BYTES = 1024 * 1024
        private const val MAX_APK_BYTES = 200L * 1024 * 1024
    }
}

fun installedVersionCode(context: Context): Long {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
}
