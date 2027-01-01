package app.monoplay

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi

/** Stellt das Laden von Logos und Postern auf lange Listen ein. */
class MonoplayApp : Application(), ImageLoaderFactory {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader {
        val weak = (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice
        return ImageLoader.Builder(this)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (weak) 0.15 else 0.25).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("bilder")).maxSizeBytes(200L * 1024 * 1024).build() }
            // Bilder nicht bei jedem Scrollen neu beim Server anfragen.
            .respectCacheHeaders(false)
            // Nicht mehr als zwei Bilder gleichzeitig dekodieren, sonst fehlt die Leistung beim Scrollen.
            .bitmapFactoryMaxParallelism(2)
            .fetcherDispatcher(Dispatchers.IO.limitedParallelism(8))
            .allowRgb565(true)
            .crossfade(false)
            .build()
    }
}
