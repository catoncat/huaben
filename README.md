<div align="center">
  <img src="website/assets/app-icon.png" alt="话本本图标" width="88" />
  <h1>话本本</h1>
  <p><strong>开口讲出故事，不用打字成绘本。</strong></p>
  <p>开口讲故事，纸页上长出拼音与中英词卡、留住童声，还能挑 8 种画风配插画、直接用嘴让 AI 帮改整本书。</p>
  <p>
    <a href="https://m0m.app/huaben/"><strong>官网 · m0m.app/huaben</strong></a>
    &nbsp;·&nbsp;
    <a href="https://cnb.cool/lzb-prod/story-note-releases/-/git/raw/main/apk/huaben-latest.apk"><strong>下载 Android APK（国内直连）</strong></a>
    &nbsp;·&nbsp;
    <a href="https://github.com/catoncat/huaben/releases">更新记录</a>
  </p>
</div>

---

给正在学拼音认字、还不会打字的小朋友做的一本温柔故事书。  
打开就能用，没有广告，不强制登录，孩子的作品和原声都安安静静留在本地。

### 为什么做它

| 留住童声 | 改错不怕 | 本地零打扰 |
| :--- | :--- | :--- |
| 点哪句播哪句，写完一键拼成整本童声录音和可打印绘本。 | 语音改词、换同音字、家长全文校对，每一步进时光机随时撤回。 | 无广告、不强制登录；AI 接口完全由家长在设置里掌控。 |

---

### 用起来是什么样子

- **全屏纯净绘本，横竖屏自适应**  
  默认全屏沉浸纵向滚动阅读，横屏竖屏自动切换，纸页上没有多余工具栏、红光标或句首圆点干扰。点红钮开口长段讲故事，文字与标准拼音自动分段实时落纸，每一句完整保留孩子自己的原声。

- **中英双语点词与字词盒**  
  点中文词语弹出田字格识字卡（楷体逐笔动画、拼音拼读、同音字替换与语音换词）；点英文单词弹出儿童英汉词卡（音标、自然拼读音节切分、简明中文释义与 AI 在线兜底）。收藏进「字词盒」随时翻卡听原声复习。

- **8 种画风看图直选**  
  内置温暖水彩、柔彩蜡笔、手绘动画、立体剪纸、黏土羊毛毡、东方水墨、复古彩铅、像素童话 8 种艺术形式，均配同主角真实参考样图，孩子看图一点就能换画风配图。

- **留在书页上的语音 AI 改书 & 长按改句**  
  轻点空白呼出极简 4 键顶栏（朗读 · 配图 · AI改书 · 历史）。点「AI改书」直接在书页下方开口说怎么改整本书、合并英文碎句、调整分段或改书名，也支持一键整理排版并带一键撤回；长按任意句子可播原声、重说、插一句或删除；长按书名可直接语音改书名。

- **时光机与整本带走**  
  每一次改动都会自动留档，随时回听旧录音、一键回到刚才。长按书架上的故事书，就能导出无缝拼接的完整童声录音、带拼音可打印绘本网页和整本故事包。

- **按需开启的 AI 伴读（可完全离线使用）**  
  核心的语音写书、拼音排版、田字格笔顺、离线英文基础词典、字词盒和导出功能均可离线使用。长按书架角落设置图标可进入家长设置，按需填入 OpenAI 兼容接口，开启多画风插画、语音改书与生词查词。

---

### 下载安装

支持 **Android 8.0 及以上平板与手机**（装好后支持在家长设置里一键检查并覆盖更新）。

- **国内直连最新版**：[huaben-latest.apk](https://cnb.cool/lzb-prod/story-note-releases/-/git/raw/main/apk/huaben-latest.apk)
- **历史版本与校验值**：[GitHub Releases](https://github.com/catoncat/huaben/releases)

<p>
  <img src="website/assets/qr-apk.png" alt="手机扫码直接下载话本本 APK" width="140" />
</p>

---

<details>
<summary>开发者本地运行与构建</summary>

需要 JDK 17 与 Android SDK：

```bash
# macOS 本地窗口预览
./run-local.sh

# 运行测试与打包 Android Release APK
./gradlew :app:desktopTest :app:assembleRelease

# 一键发版（同步版本、打包、推送 CNB、更新 GitHub Release 并部署 m0m.app）
./scripts/release.sh 1.4.0 "更新说明"
```

</details>
