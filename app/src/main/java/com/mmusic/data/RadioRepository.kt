package com.mmusic.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Client for the free, key-less Radio Browser API (https://api.radio-browser.info).
 * Multiple mirrors are tried in order so a single dead node does not break the app.
 */
class RadioRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val servers = listOf(
        "https://de1.api.radio-browser.info",
        "https://de2.api.radio-browser.info",
        "https://all.api.radio-browser.info",
    )

    suspend fun topStations(limit: Int = 80): List<RadioStation> =
        fetch { server ->
            "$server/json/stations/search?hidebroken=true&order=clickcount&reverse=true&limit=$limit"
        }

    suspend fun searchStations(query: String, limit: Int = 80): List<RadioStation> =
        fetch { server ->
            "$server/json/stations/search?hidebroken=true&order=clickcount&reverse=true" +
                "&limit=$limit&name=${URLEncoder.encode(query, "UTF-8")}"
        }

    suspend fun stationsByTag(tag: String, limit: Int = 20): List<RadioStation> =
        fetch { server ->
            "$server/json/stations/search?hidebroken=true&order=clickcount&reverse=true" +
                "&limit=$limit&tagList=${URLEncoder.encode(tag, "UTF-8")}"
        }

    private suspend fun fetch(buildUrl: (String) -> String): List<RadioStation> =
        withContext(Dispatchers.IO) {
            var lastError: Exception? = null

            for (server in servers) {
                try {
                    val request = Request.Builder()
                        .url(buildUrl(server))
                        .header("User-Agent", "M-Music/1.0 (Android)")
                        .build()

                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val body = response.body?.string().orEmpty()
                        if (body.isBlank()) throw IOException("Respons kosong")

                        val stations = json.decodeFromString<List<RadioStationDto>>(body)
                            .mapNotNull { it.toModel() }
                        return@withContext stations
                    }
                } catch (e: Exception) {
                    lastError = e
                }
            }

            throw lastError ?: IOException("Tidak bisa terhubung ke Radio Browser")
        }
}
