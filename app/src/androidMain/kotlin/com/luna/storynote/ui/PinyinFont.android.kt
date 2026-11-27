package com.luna.storynote.ui

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily

private const val PINYIN_ASSET_PATH = "fonts/pinyin_school.ttf"

@Volatile
private var cachedAndroidPinyinFont: FontFamily? = null

@Composable
actual fun rememberPlatformPinyinFontFamily(): FontFamily {
    val context = LocalContext.current
    return remember(context) {
        cachedAndroidPinyinFont ?: try {
            val typeface = Typeface.createFromAsset(context.assets, PINYIN_ASSET_PATH)
            FontFamily(typeface).also { cachedAndroidPinyinFont = it }
        } catch (_: Throwable) {
            FontFamily.SansSerif
        }
    }
}
