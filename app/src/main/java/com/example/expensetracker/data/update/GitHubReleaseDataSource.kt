package com.example.expensetracker.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection

interface UpdateReleaseDataSource {
    suspend fun fetchLatestRelease(): UpdateRelease?

    suspend fun downloadApk(url: String, destination: File)
}

internal fun parseLatestReleaseResponse(json: String): UpdateRelease? {
    try {
        val tokener = JSONTokener(json)
        val parsed = tokener.nextValue()
        if (tokener.nextClean() != '\u0000') throw JSONException("Unexpected trailing content")
        val response = parsed as? JSONObject ?: return null
        val version = response.optString("tag_name")
            .takeIf { it.isNotBlank() && it != JSONObject.NULL.toString() }
            ?: throw IOException("Release tag is missing")
        val assets = response.optJSONArray("assets")
            ?: throw IOException("Release assets are missing")
        val apk = (0 until assets.length())
            .asSequence()
            .mapNotNull { index -> assets.optJSONObject(index) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
            ?: throw IOException("Release APK is missing")
        val apkUrl = apk.optString("browser_download_url")
            .takeIf(String::isNotBlank)
            ?: throw IOException("Release APK URL is missing")
        requireHttps(apkUrl)

        return UpdateRelease(
            version = version,
            releaseNotes = response.optString("body", ""),
            apkUrl = apkUrl,
        )
    } catch (error: JSONException) {
        throw IOException("Invalid release response", error)
    }
}

private fun requireHttps(url: String) {
    if (!url.startsWith("https://", ignoreCase = true)) {
        throw IOException("Only HTTPS update URLs are permitted")
    }
}

class GitHubReleaseDataSource(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : UpdateReleaseDataSource {
    override suspend fun fetchLatestRelease(): UpdateRelease? = withContext(ioDispatcher) {
        val connection = openSuccessfulGet(
            URL(LATEST_RELEASE_URL),
            accept = GITHUB_JSON_ACCEPT,
        )
        try {
            val responseBody = connection.inputStream.use { input ->
                String(input.readBytes(), StandardCharsets.UTF_8)
            }
            parseLatestReleaseResponse(responseBody)
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun downloadApk(url: String, destination: File) = withContext(ioDispatcher) {
        requireHttps(url)
        val parent = destination.parentFile
            ?: throw IOException("APK destination is invalid")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Could not create update directory")
        }

        val partialFile = File(parent, "${destination.name}.part")
        partialFile.delete()
        val connection = openSuccessfulGet(URL(url))
        try {
            connection.inputStream.use { input ->
                FileOutputStream(partialFile).use { output -> input.copyTo(output) }
            }
            if (partialFile.length() == 0L) throw IOException("Downloaded APK is empty")
            if (destination.exists() && !destination.delete()) {
                throw IOException("Could not replace the previous APK")
            }
            if (!partialFile.renameTo(destination)) {
                throw IOException("Could not save the downloaded APK")
            }
        } catch (error: IOException) {
            partialFile.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun openSuccessfulGet(
        initialUrl: URL,
        accept: String? = null,
    ): HttpsURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            requireHttps(currentUrl.toString())
            val connection = currentUrl.openConnection() as? HttpsURLConnection
                ?: throw IOException("Only HTTPS connections are permitted")
            connection.instanceFollowRedirects = false
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MILLIS
            connection.readTimeout = READ_TIMEOUT_MILLIS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            if (accept != null) connection.setRequestProperty("Accept", accept)

            val responseCode = try {
                connection.responseCode
            } catch (error: CancellationException) {
                connection.disconnect()
                throw error
            } catch (error: IOException) {
                connection.disconnect()
                throw error
            } catch (error: Exception) {
                connection.disconnect()
                throw IOException("Update request failed", error)
            }
            if (responseCode in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) throw IOException("Redirect location is missing")
                currentUrl = URL(currentUrl, location)
                return@repeat
            }
            if (responseCode !in 200..299) {
                connection.disconnect()
                throw IOException("Update server returned HTTP $responseCode")
            }
            return connection
        }
        throw IOException("Too many HTTPS redirects")
    }

    private companion object {
        const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/AYUB-ALIKHAN-J/kasu/releases/latest"
        const val GITHUB_JSON_ACCEPT = "application/vnd.github+json"
        const val USER_AGENT = "Kasu-Android-Updater"
        const val CONNECT_TIMEOUT_MILLIS = 10_000
        const val READ_TIMEOUT_MILLIS = 20_000
        const val MAX_REDIRECTS = 5
        val REDIRECT_CODES = 300..399
    }
}