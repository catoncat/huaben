package com.luna.storynote.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily

/**
 * Returns a Grade-1 textbook-compliant Pinyin [FontFamily] featuring single-story `a` and `g`
 * glyphs with full Chinese Pinyin tone-mark coverage (SIL OFL 1.1 Andika subset),
 * falling back gracefully to [FontFamily.SansSerif].
 */
@Composable
expect fun rememberPlatformPinyinFontFamily(): FontFamily
