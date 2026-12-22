package com.example.linux.runtime

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Loads the bundled `assets/distros.json` catalog, persists refreshed catalogs to app-private
 * storage (`filesDir/distro_catalog_cache.json`), and fetches updated HTTPS-only catalogs on demand.
 */
class DistroCatalogManager(private val context: Context) {

    companion object {
        private const val LEGACY_PLACEHOLDER_CATALOG_URL =
            "https://raw.githubusercontent.com/linuxdesk-app/catalog/main/distros.json"

        fun isPlaceholderCatalogUrl(url: String): Boolean =
            url.trim().equals(LEGACY_PLACEHOLDER_CATALOG_URL, ignoreCase = true)
    }

    private val cacheFile: File = File(context.filesDir, "distro_catalog_cache.json")

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun loadActiveCatalog(): DistroCatalog {
        val bundled = DistroCatalogParser.loadBundledCatalog(context).getOrElse {
            DistroCatalog(
                schemaVersion = 1,
                updatedAt = "bundled",
                catalogUrl = "",
                distros = emptyList()
            )
        }
        if (cacheFile.exists() && cacheFile.length() > 16L) {
            val cached = runCatching {
                DistroCatalogParser.parseJson(cacheFile.readText()).getOrThrow()
            }.getOrNull()
            if (cached != null && cached.distros.isNotEmpty() &&
                (bundled.updatedAt == "bundled" || cached.updatedAt >= bundled.updatedAt)
            ) {
                return cached
            }
        }
        return bundled
    }

    suspend fun refreshFromHttpsUrl(url: String): Result<DistroCatalog> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = url.trim()
            if (trimmed.isEmpty() || isPlaceholderCatalogUrl(trimmed)) {
                return@runCatching resetToBundledCatalog()
            }
            require(DistroCatalogParser.isValidHttpsUrl(trimmed)) {
                "Catalog URL must use HTTPS (got: $trimmed)"
            }
            val request = Request.Builder()
                .url(trimmed)
                .header("User-Agent", "LinuxDesk-Android/2.0")
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                require(response.isSuccessful) {
                    if (response.code == 404) {
                        "HTTP 404: No distros.json found at that URL. Using bundled catalog."
                    } else {
                        "HTTP ${response.code} fetching distro catalog"
                    }
                }
                val body = response.body?.string().orEmpty()
                require(body.isNotBlank()) { "Remote catalog response was empty" }
                val parsed = DistroCatalogParser.parseJson(body).getOrThrow()
                require(parsed.distros.isNotEmpty()) { "Remote catalog contained zero distros" }
                cacheFile.writeText(body)
                parsed
            }
        }
    }

    fun resetToBundledCatalog(): DistroCatalog {
        runCatching { if (cacheFile.exists()) cacheFile.delete() }
        return loadActiveCatalog()
    }
}
