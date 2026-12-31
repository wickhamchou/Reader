package com.wh.reader.data.repository

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.wh.reader.core.designsystem.ReadingFont
import com.wh.reader.core.designsystem.ReadingStyle
import com.wh.reader.data.datasource.ReaderAssets
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ReadingProblem { Load, Save, MissingAsset }

internal class ReadingProfile(val bookId: Long?) {
    val style = MutableStateFlow(ReadingStyle())
    val customized = MutableStateFlow(false)
    val ready = MutableStateFlow(false)
    val problem = MutableStateFlow<ReadingProblem?>(null)
    val keys = ReadingStyleStorage(bookId)
    var readers = 0
}

/** A single writer owns the default style, open books and all their shared private files. */
internal class ReadingPreferences(
    context: Context,
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val assets: ReaderAssets = ReaderAssets(context),
) {
    val defaults = ReadingProfile(null)
    val ready = defaults.ready
    private val books = mutableMapOf<Long, ReadingProfile>()
    private val dirty = mutableMapOf<ReadingProfile, ReadingStyle?>()
    private val removed = mutableSetOf<Long>()
    private val writes = Channel<Boolean>(Channel.CONFLATED)
    // Base legacy dp conversion on the short side, independent of launch orientation.
    private val legacyWidthDp = context.resources.configuration.run {
        smallestScreenWidthDp.takeIf { it > 0 } ?: screenWidthDp.takeIf { it > 0 } ?: 400
    }
    // Only in-memory updates use the monitor. File loads, commits and pruning share an IO mutex.
    private val storage = Mutex()

    init {
        scope.launch(Dispatchers.IO) {
            load(defaults)
            for (immediate in writes) {
                if (!immediate) awaitSettleOrFlush()
                commit()
            }
        }
    }

    @Synchronized
    fun open(bookId: Long?): ReadingProfile {
        if (bookId == null) return defaults
        val profile = books[bookId] ?: ReadingProfile(bookId).also {
            books[bookId] = it
            scope.launch(Dispatchers.IO) { load(it) }
        }
        profile.readers++
        return profile
    }

    @Synchronized
    fun close(profile: ReadingProfile) {
        if (profile.bookId != null) profile.readers--
        releaseIfUnused(profile)
        flush()
    }

    private fun releaseIfUnused(profile: ReadingProfile) {
        val id = profile.bookId ?: return
        if (profile.readers == 0 && profile !in dirty) books.remove(id, profile)
    }

    private fun active(profile: ReadingProfile) =
        profile.bookId == null || books[profile.bookId] === profile

    private suspend fun load(profile: ReadingProfile) {
        if (profile !== defaults) {
            ready.first { it }
            if (defaults.problem.value == ReadingProblem.Load) {
                profile.problem.value = ReadingProblem.Load
                profile.ready.value = true
                defaults.problem.first { it != ReadingProblem.Load }
            }
        }
        while (true) {
            try {
                storage.withLock {
                    if (!synchronized(this) { active(profile) }) return
                    val saved = if (profile === defaults) store.readWithMigratedMargins(legacyWidthDp) else store.data.first()
                    // A previous process may have stopped between the DataStore commit and
                    // cleanup. Finish that work before restore publishes the ready state.
                    if (profile === defaults) prune(saved)
                    restore(profile, saved)
                }
                return
            } catch (_: IOException) {
                // Keep books readable, but never overwrite an unread profile with default values.
                profile.problem.value = ReadingProblem.Load
                profile.ready.value = true
                delay(3_000)
            }
        }
    }

    private suspend fun restore(profile: ReadingProfile, saved: Preferences) {
        val customized = profile !== defaults && profile.keys.exists(saved)
        val stored = if (customized || profile === defaults) {
            profile.keys.read(saved, assets, defaults.style.value)
        } else null
        synchronized(this) {
            profile.style.value = stored ?: defaults.style.value
            profile.customized.value = customized
            profile.problem.value = when {
                stored == null -> defaults.problem.value
                profile.keys.missingAssets(saved, stored) -> ReadingProblem.MissingAsset
                else -> null
            }
            profile.ready.value = true
        }
    }

    @Synchronized
    fun change(profile: ReadingProfile, style: ReadingStyle) {
        if (!active(profile) || !profile.ready.value || profile.problem.value == ReadingProblem.Load) return
        if (profile.style.value == style) return
        profile.customized.value = profile !== defaults
        profile.style.value = style
        if (profile === defaults) {
            for (book in books.values) {
                if (book.ready.value && !book.customized.value) book.style.value = style
            }
        }
        dirty[profile] = style
        writes.trySend(false)
    }

    @Synchronized
    fun reset(profile: ReadingProfile) {
        if (!active(profile) || !profile.customized.value) return
        profile.customized.value = false
        profile.style.value = defaults.style.value
        profile.problem.value = defaults.problem.value
        dirty[profile] = null
        flush()
    }

    suspend fun selectFont(profile: ReadingProfile, uri: Uri) = storage.withLock {
        val custom = assets.font(uri).custom()
        synchronized(this) {
            change(profile, profile.style.value.copy(font = ReadingFont.Custom, customFont = custom))
        }
        flush()
    }

    suspend fun selectImage(profile: ReadingProfile, uri: Uri, dark: Boolean) = storage.withLock {
        val image = assets.image(uri).image()
        synchronized(this) {
            val style = profile.style.value
            change(profile, style.withPaper(dark, style.paper(dark).copy(image = image, useImage = true)))
        }
        flush()
    }

    // Backups contain preferences but no books. Discard stale overrides before a new
    // import can reuse a former id. Also covers a process death just after a Room delete.
    suspend fun reconcile(bookIds: Set<Long>) {
        val stale = try {
            store.data.first().styleBookIds() - bookIds
        } catch (_: IOException) {
            // Do not block access to a healthy library if preferences are temporarily unreadable.
            return
        }
        if (stale.isNotEmpty()) removeBooks(stale)
    }

    /** Called after Room removes the books. Ignore any late callback from their former readers. */
    suspend fun removeBooks(ids: Set<Long>) = withContext(Dispatchers.IO) {
        synchronized(this@ReadingPreferences) {
            for (id in ids) books.remove(id)?.let { dirty.remove(it) }
            removed.addAll(ids)
        }
        commit()
    }

    fun flush() {
        writes.trySend(true)
    }

    private suspend fun awaitSettleOrFlush() {
        while (true) {
            val flush = withTimeoutOrNull(180) { writes.receive() } ?: return
            if (flush) return
        }
    }

    private suspend fun commit() = storage.withLock {
        val (changes, deletions) = synchronized(this) { dirty.toMap() to removed.toSet() }
        if (changes.isEmpty() && deletions.isEmpty()) return@withLock
        try {
            val saved = store.edit { values ->
                val reset = deletions.toMutableSet()
                for ((profile, snapshot) in changes) {
                    if (snapshot == null) reset.add(checkNotNull(profile.bookId))
                    else profile.keys.write(values, snapshot)
                }
                if (reset.isNotEmpty()) values.removeBookStyles(reset)
            }
            synchronized(this) {
                removed.removeAll(deletions)
                for ((profile, snapshot) in changes) {
                    dirty.remove(profile, snapshot)
                    profile.problem.compareAndSet(ReadingProblem.Save, null)
                    releaseIfUnused(profile)
                }
            }
            prune(saved)
        } catch (_: IOException) {
            for (profile in changes.keys) profile.problem.value = ReadingProblem.Save
        }
    }

    // Include both unopened books on disk and any edits made during the DataStore commit.
    private fun prune(saved: Preferences) {
        val keep = saved.referencedAssets()
        synchronized(this) {
            for (style in dirty.values.filterNotNull()) {
                style.customFont?.let { keep.add(it.file) }
                style.light.image?.let { keep.add(it.file) }
                style.dark.image?.let { keep.add(it.file) }
            }
        }
        assets.prune(keep)
    }
}
