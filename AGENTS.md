# 话本本（StoryNote / huaben）项目开发与维护约定

## 1. 积极维护 `catoncat/huaben` 与 `m0m.app`（重要）

本仓库同时承载 Android/Desktop 客户端（`app/`）与官网聚合站 **`m0m.app`**（`website/` + `cloudflare.config.ts`）。凡完成经过验证的功能迭代、产品体验升级或关键修复后，**主动保持线上同步更新**（不要只留在本地工作区或只推单个渠道）：

1. **同步文案与元数据**：若面向用户的功能、交互或画风能力有变化，顺手同步更新 [README.md](README.md) 与 [website/huaben/index.html](website/huaben/index.html)（以及按需刷新展示图），避免官网介绍落后于实际 App。
2. **一键全链路发版**：优先使用 `./scripts/release.sh <version> "<更新点1>" "<更新点2>" ...`，一次性完成：
   - 同步版本号（`app/build.gradle.kts` + `AppUpdateManager.kt`）与构建 Release APK；
   - 推送国内 CNB 直链及应用内自动更新源（`huaben-v<ver>.apk`、`huaben-latest.apk`、`latest.json`）并做 ETag 校验；
   - 更新 `website/releases.json`，提交推送到 `github.com/catoncat/huaben`（`main`）并创建/更新对应 GitHub Release；
   - 运行 `cf deploy website` 将最新官网部署到 `m0m.app`，并回查 `https://m0m.app/releases.json` 确认线上版本号已生效。
3. **保护工作区其他子产品**：`website/film/` 等由其他项目维护的静态资源（见 `.gitignore`）在部署 `m0m.app` 时原样保留，不要误删。

## 2. 产品第一性原理与极简设计红线

- **儿童语音优先绘本，不是 Word 文档**：
  - 阅读页默认全屏沉浸连续纵滚，自动适配横竖屏（`fullSensor`）；
  - 纸页保持纯粹：无常驻闪烁红光标、无挡字光标提示条、无正文满屏 `◎` 句首圆点、无标题下多余按钮胶囊；
  - 顶栏收口为极简 4 键（`朗读 · 配图 · AI改书 · 历史`），长按任意句子只弹 4 键（`播放 · 重说 · 插一句 · 删`），长按书名可直接语音改名；
  - **画风选择必须带真实参考样图**（`app/src/commonMain/resources/style_previews/*.jpg`，已在 `app/build.gradle.kts` 纳入 Android 资源），让孩子看图直选；
  - **全书 AI 编辑留在书页上语音优先**（开口说怎么改或一键整理排版 + 一键撤回），不把孩子赶进键盘打字页。
- **拒绝 XY 补丁**：遇交互痛点先做减法与形态反思，不靠在界面上不断叠加小胶囊和提示条来修补错误抽象。

## 3. 工程、测试与真机验收

- **静态卫生硬门禁**：任何改动必跑 `./e2e/check_static_hygiene.sh`（单文件目标 `≤ 450` 行、硬上限 `600` 行，禁止 UI 出现 emoji 或说教文案）。
- **测试与构建**：使用 JDK 17（`/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`）跑 `./gradlew :app:desktopTest :app:e2eTest :app:assembleDebug`（发版打 `:app:assembleRelease`）。
- **Android 实机验证**：以物理华为平板 **`RCJ6R20924000668`** 为准（严禁拿 MuMu 模拟器 `emulator-5554` 验收），一律 `adb -s RCJ6R20924000668 install -r` 覆盖安装以保留用户书架数据；凡 UI 改动必实机截屏走查。
