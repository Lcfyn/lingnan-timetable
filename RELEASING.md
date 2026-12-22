# 发布与版本更新维护

App 内置的更新检查固定读取公开仓库 `Lcfyn/lingnan-timetable` 的最新正式 Release，默认经 `gh-proxy.org` 加速：

```
https://gh-proxy.org/https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest
```

上游地址为 `https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest`。构建时可通过 `-PupdateApiBase=...` 仅覆盖 API 根地址用于联调；正式发布包不得覆盖默认值。仓库尚未发布时，App 的检查会静默失败，不影响正常使用。请保持仓库为公开仓库，否则匿名请求会被 GitHub 拒绝。

## 每次发布新版本

1. 在 `app/build.gradle.kts` 同时提高 `versionCode` 和 `versionName`（例如 versionCode 6 / versionName 1.2.1）。版本比较按 `versionName` 的数字段进行，必须使用 `v主版本.次版本.修订号` 形式的 tag。
2. 运行 `.\gradlew.bat testDebugUnitTest assembleRelease --console=plain`。不要为正式包传入 `-PupdateApiBase`，默认 API 根地址必须是 `https://gh-proxy.org/https://api.github.com`。
3. 用发布密钥验证 `app/build/outputs/apk/release/app-release.apk` 的 v2 签名，将 APK 复制到 `F:\word\release\LingnanTimetable-v<版本>.apk`，并把 SHA-256 追加到 `F:\word\release\SHA256SUMS.txt`。**不要把 `keystore/`、`keystore.properties` 或密码提交到 Git。**
4. 提交源码并打与版本一致的 tag（如 `v1.2.1`），推送到 `https://github.com/Lcfyn/lingnan-timetable`。如本机 Git Credential Manager 交互卡住，可在不禁用终端提示的前提下改用已保存的 GitHub 凭据完成推送；不要把令牌写进 remote URL 配置、脚本或仓库。
5. 在 GitHub 创建 **正式 Release**（不要勾选 prerelease，也不要保存为草稿），tag 使用 `v1.2.1`，上传签名的 `LingnanTimetable-v1.2.1.apk` 作为附件。更新说明直接写纯文本；App 的弹窗按原样展示内容，不会渲染 Markdown。
6. 用安装了旧版本（如 v1.2.0）的 Android 8.0+ 设备启动 App，确认弹出新版本窗口、版本号和说明正确，点「立即更新」能打开浏览器下载 APK，且下载后的同签名 APK 可以覆盖安装并保留原有登录态和缓存。发布后检查 `gh-proxy.org` 的 latest API；若仍返回旧版本，可能是加速节点缓存（实测 `Cache-Control: max-age=180`），等待约 3 分钟后再测。

## 更新弹窗行为

- release 构建只请求 GitHub 的 HTTPS API；同一次运行最多每 6 小时检查一次，每次进程重新启动还会再检查一次。
- 只提示 `tag_name` 版本号大于当前 `BuildConfig.VERSION_NAME` 的正式 Release；草稿、预发布、同版本、旧版本、非数字 tag 均忽略。
- UpdateChecker 经 `gh-proxy.org` 请求 GitHub API；解析出的 APK `browser_download_url` 和 Release 页面链接也会加上同一个加速前缀。若 Release 含 `.apk` 附件，`立即更新` 打开加速后的附件下载地址；否则打开加速后的 Release 页面。
- 不自动下载或静默安装，不需要 GitHub 账号、令牌或代理；失败时静默跳过，不显示原始错误。
- 若日后更换 GitHub 仓库所有者或名称，需要同步修改 `app/build.gradle.kts` 中 `updateApiBase` 的默认值和本说明。

## v1.2.2 发布说明（纯文本，可用于 Release 正文）

```text
岭南课表 v1.2.2

修复
1. 修复「成绩单打印」下载的 PDF 打开后显示“没有成绩数据”：更正官方成绩单提交参数，不再把成绩行里的显示值误当作筛选条件。
2. 下载后检查官方 PDF 正文；若只返回空白占位成绩单，会自动重试并给出友好提示，不再把空白 PDF 交付打印或保存。

验证
- 已用真实账号在 Android 15 模拟器验证：App 生成的官方成绩单可正常提取课程与成绩，系统打印服务显示 1 页 A4 预览，保存 PDF 成功。
- 40 项 JVM 单元测试通过。

说明
- 支持 Android 8.0 及以上，可覆盖安装 v1.0.0–v1.2.1（同一发布密钥）。
- 完全免费，数据仅保存在本机。账号和密码只用于登录学校统一身份认证。
```

## v1.2.1 历史发布说明（该版本生成的成绩单正文为空，已由 v1.2.2 修复）

```text
岭南课表 v1.2.1

修复
1. 修复「成绩单打印」提示 HTTP 404：按学校教务「学生成绩总表打印」当前实际页面流程重新实现本人信息查询、打印格式读取、可打印检查、官方 PDF 生成与下载。
2. 教务请求异常时显示友好提示，不再向界面透传原始错误数据。

说明
- 支持 Android 8.0 及以上，可覆盖安装 v1.0.0–v1.2.0（同一发布密钥）。
- 37 项 JVM 单元测试通过；已用真实账号在 Android 15 模拟器验证生成、系统打印与保存 PDF。
- 完全免费，数据仅保存在本机。
```
