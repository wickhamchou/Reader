package com.wh.reader.data.repository

import android.content.res.Resources
import androidx.annotation.RawRes
import com.wh.reader.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LibraryLicense(val name: String, val license: String, val credits: String, val text: String)

class LicenseRepository(private val resources: Resources) {
    private fun read(@RawRes id: Int) = resources.openRawResource(id).bufferedReader().use { it.readText() }

    suspend fun readLicenses(): List<LibraryLicense> = withContext(Dispatchers.IO) {
        val apache = read(R.raw.apache_license)
        listOf(
            LibraryLicense(
                "AndroidX · Kotlin · Material Icons", "Apache License 2.0",
                "AndroidX, Kotlin, Kotlin Coroutines, Material Icons", apache,
            ),
            LibraryLicense(
                "jsoup 1.24.1", "MIT",
                "https://jsoup.org/", read(R.raw.license_jsoup),
            ),
            LibraryLicense(
                "commonmark-java 0.24.0", "BSD-2-Clause",
                "https://github.com/commonmark/commonmark-java", read(R.raw.license_commonmark),
            ),
            LibraryLicense(
                "RE2/J 1.8", "BSD-3-Clause",
                "The RE2/J Contributors\nhttps://github.com/google/re2j", read(R.raw.license_re2j),
            ),
            LibraryLicense(
                "RTF Parser Kit 1.16.0", "Apache License 2.0",
                "Copyright 2013 Jon Iles\nhttps://github.com/joniles/rtfparserkit", apache,
            ),
            LibraryLicense(
                "jchmlib 0.5.4", "Apache License 2.0",
                "Copyright 2017 chimenchen. All rights reserved.\nhttps://github.com/chimenchen/jchmlib", apache,
            ),
            LibraryLicense(
                "libarchive-android 1.1.7", "Apache License 2.0",
                "Copyright 2023 Google LLC\nhttps://github.com/zhanghai/libarchive-android\n\n" +
                    "Mbed TLS (libmbedcrypto)\nhttps://github.com/Mbed-TLS/mbedtls", apache,
            ),
            LibraryLicense(
                "libarchive 3.8.8", "BSD-2-Clause · BSD-3-Clause",
                "https://github.com/libarchive/libarchive", read(R.raw.license_libarchive),
            ),
            LibraryLicense(
                "bzip2 · liblzma · LZ4 · Zstandard · zlib", "bzip2 · 0BSD · BSD-2-Clause · BSD-3-Clause · zlib",
                "libarchive-android", read(R.raw.license_archive_codecs),
            ),
            LibraryLicense(
                "DjVuLibre 0.1.4 · libdjvu 3.5.27-4", "GPL-2.0-or-later",
                "Android DjVuLibre · Alexey Kuznetsov\nhttps://gitlab.com/axet/android-djvulibre\n\n" +
                    "DjVuLibre 3.5.27\nhttps://djvu.sourceforge.net/", read(R.raw.license_djvu),
            ),
        )
    }
}
