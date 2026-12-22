package com.example.linux.runtime

import com.example.domain.model.LinuxDistro
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Pure-Kotlin OCI / Docker Registry v2 anonymous pull client.
 * Allows installing virtually any Linux distribution published on Docker Hub, ghcr.io, quay.io,
 * or any OCI-compliant registry (e.g., opensuse/tumbleweed, rockylinux/rockylinux:9,
 * almalinux:9, chimeralinux/chimera, debian:trixie-slim, alpine:edge, busybox:glibc, etc.)
 * with automatic host ABI selection (arm64 vs amd64).
 */
class OciRegistryPuller(private val client: OkHttpClient) {

    data class ParsedImageRef(
        val registryHost: String,
        val repository: String,
        val tag: String
    ) {
        val canonicalName: String get() = "$registryHost/$repository:$tag"
    }

    data class LayerSpec(
        val digest: String,
        val mediaType: String,
        val size: Long
    )

    data class PulledLayerFile(
        val file: File,
        val mediaType: String,
        val digest: String
    )

    companion object {
        private const val ACCEPT_MANIFEST =
            "application/vnd.oci.image.index.v1+json, " +
                "application/vnd.docker.distribution.manifest.list.v2+json, " +
                "application/vnd.oci.image.manifest.v1+json, " +
                "application/vnd.docker.distribution.manifest.v2+json"

        fun parseImageReference(rawInput: String): ParsedImageRef {
            val cleaned = rawInput.trim()
                .removePrefix("docker://")
                .removePrefix("oci://")
                .removePrefix("https://")
                .removePrefix("http://")
                .trim()

            require(cleaned.isNotEmpty()) { "OCI image reference cannot be empty" }

            // Split tag/digest (only after the last slash so registry port colons stay intact)
            val lastSlash = cleaned.lastIndexOf('/')
            val lastColon = cleaned.lastIndexOf(':')
            val (namePart, tag) = if (lastColon > lastSlash) {
                cleaned.substring(0, lastColon) to cleaned.substring(lastColon + 1).ifBlank { "latest" }
            } else {
                cleaned to "latest"
            }

            val segments = namePart.split('/').filter { it.isNotBlank() }
            require(segments.isNotEmpty()) { "Invalid OCI image name: $rawInput" }

            val first = segments.first()
            val hasExplicitRegistry = segments.size > 1 &&
                (first.contains('.') || first.contains(':') || first == "localhost")

            return if (hasExplicitRegistry) {
                val host = if (first.equals("docker.io", ignoreCase = true) ||
                    first.equals("index.docker.io", ignoreCase = true)
                ) {
                    "registry-1.docker.io"
                } else {
                    first
                }
                val repoPath = segments.drop(1).joinToString("/")
                val finalRepo = if (host == "registry-1.docker.io" && !repoPath.contains('/')) {
                    "library/$repoPath"
                } else {
                    repoPath
                }
                ParsedImageRef(host, finalRepo, tag)
            } else {
                val repoPath = if (segments.size == 1) "library/${segments[0]}" else segments.joinToString("/")
                ParsedImageRef("registry-1.docker.io", repoPath, tag)
            }
        }

        fun targetOciArch(): String = if (LinuxDistro.isHostAbiX86_64()) "amd64" else "arm64"
    }

    /**
     * Resolves image manifest for host ABI and streams all rootfs layer blobs into [downloadDir].
     */
    suspend fun pullImageLayers(
        rawImageRef: String,
        downloadDir: File,
        onStatus: suspend (String) -> Unit,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long, percent: Float) -> Unit
    ): Pair<List<PulledLayerFile>, String> {
        val ref = parseImageReference(rawImageRef)
        val desiredArch = targetOciArch()
        downloadDir.mkdirs()

        onStatus("Connecting to ${ref.registryHost} (${ref.repository}:${ref.tag})...")
        var bearerToken: String? = null

        fun executeAuthorized(url: String, accept: String? = null): okhttp3.Response {
            fun buildReq(tok: String?): Request {
                val b = Request.Builder()
                    .url(url)
                    .header("User-Agent", "LinuxDesk-OCI/2.3 (Android ${LinuxDistro.hostAbiLabel()})")
                if (accept != null) b.header("Accept", accept)
                if (!tok.isNullOrBlank()) b.header("Authorization", "Bearer $tok")
                return b.build()
            }

            val firstResp = client.newCall(buildReq(bearerToken)).execute()
            if (firstResp.code != 401) return firstResp

            val authHeader = firstResp.header("WWW-Authenticate").orEmpty()
            firstResp.close()

            val freshToken = fetchBearerToken(authHeader, ref)
                ?: error("Registry ${ref.registryHost} requires authentication for ${ref.repository}")
            bearerToken = freshToken
            return client.newCall(buildReq(bearerToken)).execute()
        }

        // 1. Fetch top-level manifest or multi-arch index
        val topManifestUrl = "https://${ref.registryHost}/v2/${ref.repository}/manifests/${ref.tag}"
        val topJson = executeAuthorized(topManifestUrl, ACCEPT_MANIFEST).use { resp ->
            if (!resp.isSuccessful) {
                error("Registry returned HTTP ${resp.code} for ${ref.repository}:${ref.tag}")
            }
            JSONObject(resp.body?.string().orEmpty())
        }

        // 2. Resolve platform-specific manifest if this is an OCI Index / Docker Manifest List
        val platformManifest = if (topJson.has("manifests")) {
            val manifests = topJson.getJSONArray("manifests")
            var chosenDigest: String? = null
            var fallbackDigest: String? = null
            val availableArches = mutableSetOf<String>()

            for (i in 0 until manifests.length()) {
                val item = manifests.getJSONObject(i)
                val platform = item.optJSONObject("platform") ?: continue
                val os = platform.optString("os", "")
                val arch = platform.optString("architecture", "")
                val variant = platform.optString("variant", "")
                if (os.equals("linux", ignoreCase = true) && arch.isNotBlank() && arch != "unknown") {
                    availableArches.add(arch)
                    if (arch.equals(desiredArch, ignoreCase = true)) {
                        if (desiredArch == "arm64") {
                            if (variant.isEmpty() || variant.equals("v8", ignoreCase = true)) {
                                chosenDigest = item.getString("digest")
                                break
                            } else if (fallbackDigest == null) {
                                fallbackDigest = item.getString("digest")
                            }
                        } else {
                            chosenDigest = item.getString("digest")
                            break
                        }
                    }
                }
            }
            val selectedDigest = chosenDigest ?: fallbackDigest
                ?: error(
                    "Image ${ref.repository}:${ref.tag} does not publish a Linux/$desiredArch image " +
                        "(available: ${availableArches.joinToString().ifEmpty { "none" }})"
                )

            onStatus("Resolved Linux/$desiredArch manifest...")
            val subUrl = "https://${ref.registryHost}/v2/${ref.repository}/manifests/$selectedDigest"
            executeAuthorized(subUrl, ACCEPT_MANIFEST).use { resp ->
                if (!resp.isSuccessful) {
                    error("Failed to fetch $desiredArch manifest (HTTP ${resp.code})")
                }
                JSONObject(resp.body?.string().orEmpty())
            }
        } else {
            topJson
        }

        val layersArr = platformManifest.optJSONArray("layers")
            ?: error("OCI manifest for ${ref.repository}:${ref.tag} contains no rootfs layers")
        if (layersArr.length() == 0) {
            error("OCI manifest contains 0 layers")
        }

        val specs = mutableListOf<LayerSpec>()
        for (i in 0 until layersArr.length()) {
            val obj = layersArr.getJSONObject(i)
            specs.add(
                LayerSpec(
                    digest = obj.getString("digest"),
                    mediaType = obj.optString("mediaType", "application/vnd.docker.image.rootfs.diff.tar.gzip"),
                    size = obj.optLong("size", 0L)
                )
            )
        }

        val totalBytes = specs.sumOf { it.size.coerceAtLeast(0L) }
        var totalDownloaded = 0L
        val combinedDigest = MessageDigest.getInstance("SHA-256")
        val pulledFiles = mutableListOf<PulledLayerFile>()

        specs.forEachIndexed { index, layer ->
            val blobUrl = "https://${ref.registryHost}/v2/${ref.repository}/blobs/${layer.digest}"
            val safeName = "layer_${index}_${layer.digest.substringAfter(':').take(12)}.bin"
            val outFile = File(downloadDir, safeName)

            executeAuthorized(blobUrl).use { resp ->
                if (!resp.isSuccessful) {
                    error("Failed to download layer ${index + 1}/${specs.size} (HTTP ${resp.code})")
                }
                val body = resp.body ?: error("Empty layer blob ${index + 1}")
                val buf = ByteArray(32 * 1024)
                var lastEmit = 0L
                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            combinedDigest.update(buf, 0, n)
                            totalDownloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120L) {
                                lastEmit = now
                                val pct = if (totalBytes > 0L) {
                                    (totalDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.82f)
                                } else {
                                    ((index + 0.5f) / specs.size.toFloat() * 0.8f).coerceIn(0.05f, 0.82f)
                                }
                                onProgress(totalDownloaded, totalBytes.coerceAtLeast(totalDownloaded), pct)
                            }
                        }
                    }
                }
            }
            pulledFiles.add(PulledLayerFile(outFile, layer.mediaType, layer.digest))
        }

        val shaHex = combinedDigest.digest().joinToString("") { "%02x".format(it) }
        return pulledFiles to shaHex
    }

    private fun fetchBearerToken(wwwAuthHeader: String, ref: ParsedImageRef): String? {
        val params = mutableMapOf<String, String>()
        val regex = Regex("""(\w+)="([^"]*)"""")
        regex.findAll(wwwAuthHeader).forEach { m ->
            params[m.groupValues[1].lowercase()] = m.groupValues[2]
        }
        val realm = params["realm"] ?: return null
        val service = params["service"]
        val scope = params["scope"] ?: "repository:${ref.repository}:pull"

        val urlBuilder = StringBuilder(realm)
        val sep = if (realm.contains('?')) '&' else '?'
        urlBuilder.append(sep)
        var first = true
        if (!service.isNullOrBlank()) {
            urlBuilder.append("service=").append(URLEncoder.encode(service, "UTF-8"))
            first = false
        }
        if (scope.isNotBlank()) {
            if (!first) urlBuilder.append('&')
            urlBuilder.append("scope=").append(URLEncoder.encode(scope, "UTF-8"))
        }

        val req = Request.Builder()
            .url(urlBuilder.toString())
            .header("User-Agent", "LinuxDesk-OCI/2.3")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val json = JSONObject(resp.body?.string().orEmpty())
            json.optString("token").takeIf { it.isNotBlank() }
                ?: json.optString("access_token").takeIf { it.isNotBlank() }
        }
    }
}
