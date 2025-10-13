package com.aistra.hail.utils

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.util.Log
import android.widget.ImageView
import androidx.collection.LruCache
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.R
import com.aistra.hail.app.HailData
import com.jakewharton.disklrucache.DiskLruCache
import kotlinx.coroutines.*
import me.zhanghai.android.appiconloader.AppIconLoader
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext

/**
 * @author Rikka
 * Source
 * https://raw.githubusercontent.com/RikkaApps/Shizuku/master/manager/src/main/java/moe/shizuku/manager/utils/AppIconCache.kt
 */
object AppIconCache : CoroutineScope {
    private const val TAG = "AppIconCache"
    private const val DISK_CACHE_SIZE = 20L * 1024 * 1024 // 20MB
    private const val DISK_CACHE_VERSION = 1

    private class AppIconLruCache(maxSize: Int) :
        LruCache<CacheKey, Bitmap>(maxSize) {

        override fun sizeOf(key: CacheKey, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    override val coroutineContext: CoroutineContext get() = Dispatchers.Main

    private val lruCache: LruCache<CacheKey, Bitmap>

    private val dispatcher: CoroutineDispatcher

    private var appIconLoaders = mutableMapOf<Int, AppIconLoader>()

    private var shrinkNonAdaptiveIcons: Boolean

    private val cf by lazy { ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }

    private var diskCache: DiskLruCache? = null
    private val diskCacheDir: File

    init {
        // Initialize app icon lru cache
        val maxMemory = Runtime.getRuntime().maxMemory() / 1024
        val availableCacheSize = (maxMemory / 4).toInt()
        lruCache = AppIconLruCache(availableCacheSize)

        // Initialize load icon scheduler
        val availableProcessorsCount = try {
            Runtime.getRuntime().availableProcessors()
        } catch (_: Exception) {
            1
        }
        val threadCount = 1.coerceAtLeast(availableProcessorsCount / 2)
        val loadIconExecutor: Executor = Executors.newFixedThreadPool(threadCount)
        dispatcher = loadIconExecutor.asCoroutineDispatcher()
        shrinkNonAdaptiveIcons = HailData.synthesizeAdaptiveIcons

        diskCacheDir = File(app.cacheDir, "icon_cache")
        launch(dispatcher) {
            initDiskCache()
        }
    }

    private fun getMemoryCache(key: CacheKey): Bitmap? {
        return lruCache[key]
    }

    private fun putMemoryCache(key: CacheKey, bitmap: Bitmap) {
        if (getMemoryCache(key) == null) {
            lruCache.put(key, bitmap)
        }
    }

    private fun initDiskCache() {
        try {
            diskCache = DiskLruCache.open(
                diskCacheDir,
                DISK_CACHE_VERSION,
                1,
                DISK_CACHE_SIZE
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to initialize disk cache", e)
            diskCache = null
        }
    }

    private fun getCacheKeyString(key: CacheKey): String = key.hashCode().toString()

    private fun getDiskCached(key: CacheKey): Bitmap? = try {
        val cacheKey = getCacheKeyString(key)
        diskCache?.get(cacheKey)?.use { snapshot ->
            snapshot.getInputStream(0).use { input ->
                BitmapFactory.decodeStream(input)
            }
        }
    } catch (e: Throwable) {
        Log.w(TAG, "Failed to read from disk cache", e)
        null
    }

    private fun putDiskCached(key: CacheKey, bitmap: Bitmap) {
        runCatching {
            val cacheKey = getCacheKeyString(key)
            diskCache?.edit(cacheKey)?.apply {
                newOutputStream(0).use { output ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
                commit()
            }
        }.onFailure {
            Log.e(TAG, "Failed to write to disk cache", it)
        }
    }

    fun clear() {
        lruCache.evictAll()

        runCatching {
            diskCache?.delete()
            diskCache = DiskLruCache.open(
                    diskCacheDir,
                    DISK_CACHE_VERSION,
                    1,
                    DISK_CACHE_SIZE
            )
        }.onFailure {
            Log.e(TAG, "Failed to clear disk cache", it)
        }
    }

    suspend fun getOrLoadBitmap(context: Context, info: ApplicationInfo, userId: Int, size: Int): Bitmap = withContext(dispatcher) {
        val versionCode = try {
            context.packageManager.getPackageInfo(info.packageName, 0).run {
                if (HTarget.P) longVersionCode
                else versionCode.toLong()
            }
        } catch (_: Throwable) {
            0L
        }
        val key = CacheKey(info.packageName, userId, size, versionCode)

        val cachedBitmap = getMemoryCache(key)
        if (cachedBitmap != null) {
            return@withContext cachedBitmap
        }

        if (diskCache == null) initDiskCache()
        val diskCachedBitmap = getDiskCached(key)
        if (diskCachedBitmap != null) {
            launch { putMemoryCache(key, diskCachedBitmap) }
            return@withContext diskCachedBitmap
        }

        var loader = appIconLoaders[size]
        if (loader == null || shrinkNonAdaptiveIcons != HailData.synthesizeAdaptiveIcons) {
            shrinkNonAdaptiveIcons = HailData.synthesizeAdaptiveIcons
            loader = AppIconLoader(size, shrinkNonAdaptiveIcons, context)
            appIconLoaders[size] = loader
        }
        val bitmap = IconPack.loadIcon(info.packageName) ?: loader.loadIcon(info, false)
        launch {
            putMemoryCache(key, bitmap)
            putDiskCached(key, bitmap)
        }
        return@withContext bitmap
    }

    @JvmStatic
    fun loadIconBitmapAsync(
        context: Context,
        info: ApplicationInfo,
        userId: Int,
        view: ImageView,
        setColorFilter: Boolean = false
    ): Job = launch {
        val size = view.measuredWidth.let {
            if (it > 0) it else context.resources.getDimensionPixelSize(R.dimen.app_icon_size)
        }
        if (shrinkNonAdaptiveIcons != HailData.synthesizeAdaptiveIcons) {
            lruCache.evictAll()
        }

        val bitmap = try {
            getOrLoadBitmap(context, info, userId, size)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }

        if (bitmap != null) {
            view.setImageBitmap(bitmap)
        } else {
            view.setImageDrawable(if (HTarget.O) context.packageManager.defaultActivityIcon else null)
        }
        view.colorFilter = if (setColorFilter) cf else null
    }

    data class CacheKey(val packageName: String, val userId: Int, val size: Int, val versionCode: Long)
}