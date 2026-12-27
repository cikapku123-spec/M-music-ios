package com.mmusic

import android.app.ActivityManager
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade

class MMusicApp : Application(), SingletonImageLoader.Factory {

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // Entry-level phones: skip crossfade animations and keep a smaller
        // in-memory bitmap cache so artwork cannot starve the app heap.
        val lowRam = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory()) }
            .crossfade(!lowRam)
            .memoryCache(
                MemoryCache.Builder()
                    .maxSizePercent(context, if (lowRam) 0.12 else 0.25)
                    .build()
            )
            .build()
    }
}
