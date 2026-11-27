package com.luna.storynote.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

private const val PINYIN_RESOURCE_PATH = "/fonts/pinyin_school.ttf"

private val cachedDesktopPinyinFont: FontFamily by lazy {
    loadDesktopPinyinFontFamily()
}

internal fun loadDesktopPinyinFontFamily(): FontFamily {
    return try {
        val bytes = object {}.javaClass.getResourceAsStream(PINYIN_RESOURCE_PATH)?.use { it.readBytes() }
        if (bytes != null && bytes.isNotEmpty()) {
            FontFamily(
                Font(identity = "pinyin_school_normal", data = bytes, weight = FontWeight.Normal),
                Font(identity = "pinyin_school_medium", data = bytes, weight = FontWeight.Medium),
                Font(identity = "pinyin_school_semibold", data = bytes, weight = FontWeight.SemiBold),
                Font(identity = "pinyin_school_bold", data = bytes, weight = FontWeight.Bold),
            )
        } else {
            FontFamily.SansSerif
        }
    } catch (_: Throwable) {
        FontFamily.SansSerif
    }
}

@Composable
actual fun rememberPlatformPinyinFontFamily(): FontFamily = remember {
    cachedDesktopPinyinFont
}
