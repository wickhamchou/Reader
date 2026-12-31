package com.wh.reader.data.repository

import android.content.res.Resources
import com.wh.reader.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LicenseRepository(private val resources: Resources) {
    suspend fun readLicense(): String = withContext(Dispatchers.IO) {
        resources.openRawResource(R.raw.apache_license).bufferedReader().use { it.readText() }
    }
}
