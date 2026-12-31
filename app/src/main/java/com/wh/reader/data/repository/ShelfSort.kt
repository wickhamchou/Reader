package com.wh.reader.data.repository

import androidx.annotation.StringRes
import com.wh.reader.R

enum class ShelfSort(@param:StringRes val label: Int) {
    Imported(R.string.sort_imported),
    Recent(R.string.sort_recent),
    Title(R.string.sort_title),
}
