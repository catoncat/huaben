package com.luna.storynote.model

enum class IllustrationStyle(
    val id: String,
    val labelZh: String,
    val subtitleZh: String,
    val swatchHex: Long,
    val promptDirectives: String,
) {
    WATERCOLOR(
        id = "watercolor",
        labelZh = "温暖水彩",
        subtitleZh = "透明水彩与棉纸肌理",
        swatchHex = 0xFFE59B6C,
        promptDirectives = "Warm hand-painted watercolor children's picture book illustration (温暖水彩绘本风格), " +
            "soft translucent gouache washes, delicate ink-brush contours, textured cream cotton paper grain, " +
            "and soft organic watercolor edges fading into warm cream paper.",
    ),
    OIL_PASTEL(
        id = "oil_pastel",
        labelZh = "柔彩蜡笔",
        subtitleZh = "厚涂油画棒温暖童真",
        swatchHex = 0xFFE0715E,
        promptDirectives = "Rich hand-drawn oil pastel and soft crayon children's picture book illustration (柔彩油画棒蜡笔绘本风), " +
            "tactile impasto pastel strokes, warm golden sunlight, cozy textured sketch paper, expressive childlike charm, " +
            "and soft painterly edges blending gently into warm cream paper.",
    ),
    GHIBLI_GOUACHE(
        id = "ghibli_gouache",
        labelZh = "手绘动画",
        subtitleZh = "通透光影与清澈自然",
        swatchHex = 0xFF639CD4,
        promptDirectives = "Luminous hand-painted Japanese animated film background illustration (吉卜力式手绘动画水粉风), " +
            "rich poster-color gouache foliage, sunlit dappled light, fluffy storybook clouds, charming rounded character design, " +
            "warm nostalgic color harmony, and gentle soft edges.",
    ),
    PAPER_CUT(
        id = "paper_cut",
        labelZh = "立体剪纸",
        subtitleZh = "多层彩纸拼贴投影",
        swatchHex = 0xFFE3B146,
        promptDirectives = "Whimsical layered paper-cut and handmade collage children's picture book illustration (多层手工彩纸立体剪纸拼贴风), " +
            "Eric Carle inspired painted tissue paper textures, crisp layered cardstock depth with soft studio shadows, " +
            "playful handcrafted shapes, and warm cream background.",
    ),
    CLAY_FELT(
        id = "clay_felt",
        labelZh = "黏土羊毛毡",
        subtitleZh = "软萌手工微缩定格风",
        swatchHex = 0xFFCC7F95,
        promptDirectives = "Adorable handmade wool felt and soft polymer clay miniature diorama illustration (羊毛毡与黏土微缩定格动画风), " +
            "fuzzy needle-felted textures, tiny sculpted props, warm miniature tabletop lighting, gentle shallow depth of field, " +
            "cozy tactile storybook warmth.",
    ),
    CHINESE_INK(
        id = "chinese_ink",
        labelZh = "东方水墨",
        subtitleZh = "青绿淡墨与留白意境",
        swatchHex = 0xFF568B7A,
        promptDirectives = "Poetic modern Chinese ink-and-mineral-color children's picture book illustration (现代东方青绿水墨绘本风), " +
            "expressive sumi ink brushstrokes on warm rice paper, soft mineral malachite green, ochre and vermilion accents, " +
            "graceful breathing whitespace, charming storybook characters.",
    ),
    COLORED_PENCIL(
        id = "colored_pencil",
        labelZh = "复古彩铅",
        subtitleZh = "细腻排线经典童书感",
        swatchHex = 0xFFA47A53,
        promptDirectives = "Delicate vintage colored pencil and soft woodblock storybook illustration (复古彩色铅笔与经典童书插画风), " +
            "fine crosshatched pencil shading, gentle warm sepia ink outlines, Beatrix Potter inspired botanical details, " +
            "warm antique cream paper texture.",
    ),
    COZY_PIXEL(
        id = "cozy_pixel",
        labelZh = "像素童话",
        subtitleZh = "温暖柔和复古像素画",
        swatchHex = 0xFF777EC2,
        promptDirectives = "Cozy high-craft 16-bit storybook pixel art illustration (温暖精致像素童话绘本风), " +
            "harmonious pastel sunset palette, charming crisp pixel clusters, warm glowing lanterns and lush pixel nature, " +
            "inviting nostalgic fairytale atmosphere.",
    );

    companion object {
        fun fromId(id: String?): IllustrationStyle =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: WATERCOLOR
    }
}
