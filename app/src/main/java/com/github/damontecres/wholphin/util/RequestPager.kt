package com.github.damontecres.wholphin.util

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.damontecres.wholphin.ui.DEFAULT_PAGE_SIZE
import com.google.common.cache.CacheBuilder
import com.google.common.cache.RemovalCause
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Predicate

/**
 * Handles paging for an API request. You must call [init] prior to use.
 *
 * Initially, items returned will be null, but requesting the items triggers API calls in the given [CoroutineScope].
 * Since the items are stored in [androidx.compose.runtime.MutableState], it will automatically trigger recompositions when the items are ultimately fetched.
 *
 * Finally, items are cached allow for backward and forward scrolling.
 */
abstract class RequestPager<T>(
    protected val scope: CoroutineScope,
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    cacheSize: Long = 8,
) : AbstractList<T?>(),
    BlockingList<T?> {
    protected var totalCount by mutableIntStateOf(-1)
    protected var items by mutableStateOf(ItemList<T>(0, pageSize, mapOf()))
    protected val mutex = Mutex()

    // chillfin: isolate Compose invalidation per page so loading page N does not recompose visible
    // tiles from page N-1, deduplicate concurrent page fetches, and prefetch the next page near
    // the end of the current one.
    private val pageStates = ConcurrentHashMap<Int, MutableState<List<T>?>>()
    private val inFlightPages = ConcurrentHashMap.newKeySet<Int>()

    protected val cachedPages =
        CacheBuilder
            .newBuilder()
            .maximumSize(cacheSize)
            .removalListener<Int, MutableList<T>> { notification ->
                if (notification.cause != RemovalCause.REPLACED) {
                    notification.key?.let { pageStates[it]?.value = null }
                }
            }.build<Int, MutableList<T>>()

    protected fun publishPage(
        pageNumber: Int,
        page: List<T>,
    ) {
        pageStates.computeIfAbsent(pageNumber) { mutableStateOf(null) }.value = page.toList()
    }

    open suspend fun init(initialPosition: Int = 0): RequestPager<T> {
        if (totalCount < 0) {
            fetchPageBlocking(initialPosition, true)
        }
        return this
    }

    override operator fun get(index: Int): T? {
        if (index in 0..<totalCount) {
            val pageNumber = index / pageSize
            val page =
                pageStates
                    .computeIfAbsent(pageNumber) {
                        mutableStateOf(cachedPages.getIfPresent(pageNumber)?.toList())
                    }.value
            if (page == null) {
                fetchPageForNumber(pageNumber)
                return null
            }
            val offset = index % pageSize
            if (pageSize >= 8 && offset >= pageSize - (pageSize / 4)) {
                val nextPage = pageNumber + 1
                if (nextPage * pageSize < totalCount && cachedPages.getIfPresent(nextPage) == null) {
                    fetchPageForNumber(nextPage)
                }
            }
            return if (offset in page.indices) {
                page[offset]
            } else {
                Timber.w("Index $offset not in data: position=$index, data.size=${page.size}")
                null
            }
        } else {
            throw IndexOutOfBoundsException("$index of $totalCount")
        }
    }

    override suspend fun getBlocking(index: Int): T? {
        if (index in 0..<totalCount) {
            val item = items[index]
            if (item == null) {
                fetchPageBlocking(index, false)
                return items[index]
            }
            return item
        } else {
            throw IndexOutOfBoundsException("$index of $totalCount")
        }
    }

    override suspend fun indexOfBlocking(predicate: Predicate<T?>): Int {
        init(0)
        for (i in 0 until totalCount) {
            val currentItem = getBlocking(i)
            if (currentItem != null && predicate.test(currentItem)) {
                return i
            }
        }
        return -1
    }

    override val size: Int
        get() = totalCount

    private fun fetchPageForNumber(pageNumber: Int): Job? {
        if (!inFlightPages.add(pageNumber)) return null
        return scope.launch(ExceptionHandler() + WholphinDispatchers.IO) {
            try {
                fetchPageBlocking(pageNumber * pageSize, false)
            } finally {
                inFlightPages.remove(pageNumber)
            }
        }
    }

    protected suspend fun fetchPageBlocking(
        position: Int,
        setTotalCount: Boolean,
        force: Boolean = false,
    ) {
        mutex.withLock {
            val pageNumber = position / pageSize
            if (cachedPages.getIfPresent(pageNumber) == null || setTotalCount || force) {
                if (DEBUG) Timber.v("fetchPage: $pageNumber")
                val result = fetchPage(pageNumber, setTotalCount)
                if (setTotalCount && result.totalCount != null) {
                    totalCount = result.totalCount.coerceAtLeast(0)
                }
                val pageData = result.items.toMutableList()
                cachedPages.put(pageNumber, pageData)
                publishPage(pageNumber, pageData)
                items = ItemList(totalCount, pageSize, cachedPages.asMap())
            }
        }
    }

    suspend fun refresh() {
        // chillfin: force, otherwise every cached page except the first was skipped (still cached),
        // so a refresh left stale items there. toList: the loop writes into the same cache.
        cachedPages.asMap().keys.toList().forEachIndexed { index, pageNum ->
            if (DEBUG) Timber.v("refresh: pageNum=%s", pageNum)
            fetchPageBlocking(pageNum * pageSize, index == 0, force = true)
        }
    }

    protected abstract suspend fun fetchPage(
        pageNumber: Int,
        includeTotalCount: Boolean,
    ): QueryResult<T>

    companion object {
        internal const val DEBUG = false
    }

    class ItemList<T>(
        val size: Int,
        val pageSize: Int,
        val pages: Map<Int, List<T>>,
    ) {
        operator fun get(position: Int): T? {
            val page = position / pageSize
            val data = pages[page]
            if (data != null) {
                val index = position % pageSize
                if (index in data.indices) {
                    return data[index]
                } else {
                    // This can happen when items are removed while scrolling
                    Timber.w(
                        "Index $index not in data: position=$position, data.size=${data.size}",
                    )
                    return null
                }
            } else {
                return null
            }
        }
    }
}

data class QueryResult<T>(
    val items: List<T>,
    val totalCount: Int?,
)
