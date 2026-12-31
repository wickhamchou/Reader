package com.wh.reader.feature.reader

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wh.reader.core.designsystem.ReadingStyle
import com.wh.reader.data.repository.ReadingPreferences
import com.wh.reader.data.repository.ReadingProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal enum class AssetTarget { Font, LightImage, DarkImage }

/** The settings route owns defaults; each reader route edits only its book. */
internal class ReadingDefaultsViewModel(
    private val preferences: ReadingPreferences,
    val bookId: Long? = null,
) : ViewModel() {
    private val profile = preferences.open(bookId)
    val style = profile.style.asStateFlow()
    val ready = profile.ready.asStateFlow()
    val customized = profile.customized.asStateFlow()
    val problem = profile.problem
    val loading = MutableStateFlow(false)
    val failed = MutableStateFlow<AssetTarget?>(null)

    fun change(style: ReadingStyle) = preferences.change(profile, style)

    fun reset() {
        if (loading.value) return
        failed.value = null
        preferences.reset(profile)
    }

    fun flush() = preferences.flush()

    override fun onCleared() = preferences.close(profile)

    fun select(target: AssetTarget, uri: Uri) {
        if (loading.value) return
        failed.value = null
        loading.value = true
        viewModelScope.launch {
            try {
                // A picker can deliver its result just after the process was recreated.
                ready.first { it }
                if (problem.value == ReadingProblem.Load) return@launch
                if (target == AssetTarget.Font) {
                    preferences.selectFont(profile, uri)
                } else {
                    preferences.selectImage(profile, uri, dark = target == AssetTarget.DarkImage)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed.value = target
            } finally {
                loading.value = false
            }
        }
    }
}
