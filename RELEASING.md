# 发布与版本更新维护

App 内置的更新检查固定读取公开仓库 `Lcfyn/lingnan-timetable` 的最新正式 Release：

```
https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest
```

仓库尚未发布时，App 的检查会静默失败，不影响正常使用。请保持仓库为公开仓库，否则匿名请求会被 GitHub 拒绝。

## 每次发布新版本

1. 在 `app/build.gradle.kts` 同时提高 `versionCode` 和 `versionName`（例如 versionCode 5 / versionName 1.2.0）。版本比较按 `versionName` 的数字段进行，必须使用 `v主版本.次版本.修订号` 形式的 tag。
2. 运行 `.\gradlew.bat testDebugUnitTest assembleRelease --console=plain`。不要为正式包传入 `-PupdateApiBase`，默认 API 根地址必须是 `https://api.github.com`。
3. 用发布密钥验证 `app/build/outputs/apk/release/app-release.apk` 的 v2 签名，将 APK 复制到 `F:\word\release\LingnanTimetable-v<版本>.apk`，并把 SHA-256 追加到 `F:\word\release\SHA256SUMS.txt`。**不要把 `keystore/`、`keystore.properties` 或密码提交到 Git。**
4. 提交源码并打与版本一致的 tag（如 `v1.2.0`），推送到 `https://github.com/Lcfyn/lingnan-timetable`。
5. 在 GitHub 创建 **正式 Release**（不要勾选 prerelease，也不要保存为草稿），tag 使用 `v1.2.0`，上传签名的 `LingnanTimetable-v1.2.0.apk` 作为附件。更新说明直接写纯文本；App 的弹窗按原样展示内容，不会渲染 Markdown。
6. 用安装了旧版本（如 v1.1.0）的 Android 8.0+ 设备启动 App，确认弹出新版本窗口、版本号和说明正确，点「立即更新」能打开浏览器下载 APK，且下载后的同签名 APK 可以覆盖安装并保留原有登录态和缓存。

## 更新弹窗行为

- release 构建只请求 GitHub 的 HTTPS API；同一次运行最多每 6 小时检查一次，每次进程重新启动还会再检查一次。
- 只提示 `tag_name` 版本号大于当前 `BuildConfig.VERSION_NAME` 的正式 Release；草稿、预发布、同版本、旧版本、非数字 tag 均忽略。
- 若 Release 含 `https://` 开头的 `.apk` 附件，`立即更新` 打开其 `browser_download_url`；否则打开该 Release 的 HTML 页面。
- 不自动下载或静默安装，不需要 GitHub 账号、令牌或代理；失败时静默跳过，不显示原始错误。
- 若日后更换 GitHub 仓库所有者或名称，需要同步修改 `app/build.gradle.kts` 中 `updateApiBase` 的默认值和本说明。

## 本次 v1.1.0 发布说明（纯文本，可用于 Release 正文）

```text
• 查询下一学期课表失败或课表未开放时，统一提示“查询失败或课表未开放查询”，不再显示原始错误数据。
• 新增 GitHub Releases 版本更新检查，新版本发布后 App 会弹窗提示并打开下载页面。

完全免费，数据仅保存在本机。请下载下方 APK 覆盖安装，原有登录态、课表和设置会保留。
```
