package com.maxrave.media3.service.download

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet

/**
 * Least-recently-used eviction like Media3's own, with a limit that can change while the app runs.
 * A limit of -1 means no limit. Only ever given to the player cache: downloads are never evicted.
 */
@UnstableApi
class RvxCacheEvictor(
    limitMb: Int,
) : CacheEvictor {
    @Volatile
    private var maxBytes = bytes(limitMb)
    private var size = 0L
    private val oldestFirst =
        TreeSet<CacheSpan> { a, b ->
            val byTime = a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp)
            if (byTime != 0) byTime else a.compareTo(b)
        }

    private fun bytes(mb: Int) = if (mb < 0) Long.MAX_VALUE else mb * 1024L * 1024L

    fun limit(
        cache: Cache,
        mb: Int,
    ) {
        // The cache calls this class while holding its own lock, so take the same one.
        synchronized(cache) {
            maxBytes = bytes(mb)
            evict(cache, 0)
        }
    }

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(
        cache: Cache,
        key: String,
        position: Long,
        length: Long,
    ) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
    }

    override fun onSpanAdded(
        cache: Cache,
        span: CacheSpan,
    ) {
        oldestFirst.add(span)
        size += span.length
        evict(cache, 0)
    }

    override fun onSpanRemoved(
        cache: Cache,
        span: CacheSpan,
    ) {
        if (oldestFirst.remove(span)) size -= span.length
    }

    override fun onSpanTouched(
        cache: Cache,
        oldSpan: CacheSpan,
        newSpan: CacheSpan,
    ) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    private fun evict(
        cache: Cache,
        needed: Long,
    ) {
        while (maxBytes != Long.MAX_VALUE && size + needed > maxBytes && oldestFirst.isNotEmpty()) {
            val oldest = oldestFirst.first()
            cache.removeSpan(oldest)
            // removeSpan calls back into onSpanRemoved; drop it here too so the loop always ends.
            onSpanRemoved(cache, oldest)
        }
    }
}
