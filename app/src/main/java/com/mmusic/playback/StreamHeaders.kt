package com.mmusic.playback

import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps per-stream request headers (User-Agent, cookies, ...) that the extractor
 * returned for a signed media URL. The playback service's data source looks them up
 * by URL when it opens a stream.
 */
object StreamHeaders {

    private val headersByUrl = ConcurrentHashMap<String, Map<String, String>>()

    fun register(url: String, headers: Map<String, String>) {
        if (url.isBlank()) return
        if (headers.isEmpty()) {
            headersByUrl.remove(url)
        } else {
            headersByUrl[url] = headers
        }
    }

    fun forUrl(url: String): Map<String, String> = headersByUrl[url].orEmpty()
}
