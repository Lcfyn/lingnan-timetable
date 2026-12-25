# 发布与版本更新维护

App 内置的更新检查固定读取公开仓库 `Lcfyn/lingnan-timetable` 的最新正式 Release，默认优先经 `xsadwsd.kdns.fr` 加速，主源超时或异常时自动切换到 `gh-proxy.org`：

```text
主源：https://xsadwsd.kdns.fr/https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest
备用：https://gh-proxy.org/https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest
```

上游地址为 `https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest`。只有构建时可用 `-PupdateApiBase=...`、`-PupdateFallbackApiBase=...` 临时覆盖两个 API 根地址做本地联调；交付的正式包必须使用默认值。仓库需要保持公开，否则匿名请求会被 GitHub 拒绝。

## 更新日志写法

**GitHub Releases 和 README 只记录面向用户的重要功能、较大的体验变化或重要兼容性变化，小修补、文案调整和零碎优化不单独写入版本日志。** 更新说明使用纯文本，App 弹窗会原样显示，不渲染 Markdown。

## 发布新版本

1. 在 `app/build.gradle.kts` 同时提高 `versionCode` 和 `versionName`（例如 versionCode 9 / versionName 1.4.0）。版本比较按 `versionName` 的数字段进行，tag 使用 `v主版本.次版本.修订号`。
2. 执行 `.\gradlew.bat testDebugUnitTest assembleRelease --console=plain`。正式包不要传更新源覆盖参数；默认主 API 根地址必须是 `https://xsadwsd.kdns.fr/https://api.github.com`，备用 API 根地址必须是 `https://gh-proxy.org/https://api.github.com`。
3. 用发布密钥验证 `app/build/outputs/apk/release/app-release.apk` 的 v2 签名，复制为 `F:\word\release\LingnanTimetable-v<版本>.apk`，并把 SHA-256 追加到 `F:\word\release\SHA256SUMS.txt`。**不要把 `keystore/`、`keystore.properties` 或密码提交到 Git。**
4. 提交源码并打与版本一致的 tag，推送到 `https://github.com/Lcfyn/lingnan-timetable`。Git Credential Manager 交互卡住时，可使用本机已保存的 GitHub 凭据完成推送；不要把令牌写进 remote URL、脚本或仓库。
5. 在 GitHub 创建**正式 Release**（非草稿、非预发布），tag 与版本一致，上传签名 APK 作为附件。没有 APK 附件时，App 会打开 Release 页面。
6. 用安装了旧版本的 Android 8.0+ 设备启动 App，确认更新弹窗、版本号和说明正确；点「立即更新」应在 App 内显示实时下载进度，下载完成后校验 SHA-256 并调起系统安装器，用同一签名的 APK 覆盖安装后登录态和缓存仍在。发布后检查加速 API；若仍返回旧版本，可能是节点缓存（约 3 分钟），稍后再测。

## 官网与 GitHub Pages

- 官网是 `docs/` 目录下的纯静态页面，由 `main` 分支的 GitHub Pages 发布；`docs/CNAME` 指向 `lingshi.185-199-110-153.sslip.io`，证书由 GitHub Pages 签发。站点不依赖服务器或构建步骤，修改后直接提交、推送即可。
- 发布新版本时，同步更新 `docs/index.html` 中可见版本号、软件版本元数据和所有 APK 下载链接（主线路 `xsadwsd.kdns.fr`，备用线路 `gh-proxy.org`），以及官网页脚更新时间；界面有明显变化时同步替换预览截图与 `docs/assets/` 中的分享封面。
- 官网的「更新记录」与 Release 正文、README 使用同一原则：面向用户的大更新才写一条，小修复、文案和零碎优化合并记录，不单独堆叠版本条目。

## 更新弹窗行为

- Release 构建只请求 GitHub 的 HTTPS API；同一次运行至少间隔 6 小时检查一次，进程重新启动后会再次检查。
- 只提示正式 Release 的 `tag_name` 版本高于当前 `BuildConfig.VERSION_NAME` 的版本；草稿、预发布、同版本和旧版本均忽略。
- 更新检查先经 `xsadwsd.kdns.fr` 请求 GitHub API；主源超时（8 秒）、网络失败、限流或响应异常时自动切换到 `gh-proxy.org`。解析出的 Release 页面与 APK 主下载地址使用主源前缀，APK 备用下载地址使用备用源前缀。
- 检查更新失败时静默跳过，不显示原始错误，不需要 GitHub 账号。用户确认「立即更新」后在 App 内下载 APK，展示字节进度；应用切到后台或重建界面后继续下载，可取消或重试。下载与哈希校验通过后，由用户通过系统安装器确认安装；更新下载和校验只读取公开的 Release 文件，不上传账号、Cookie 或学习数据。
- 更换仓库所有者、名称或加速服务时，同步修改 `app/build.gradle.kts` 的 `updateApiBase`、`updateFallbackApiBase` 默认值和相关测试。下载时主源超时、网络失败或返回非成功 HTTP 状态，会清理临时文件并从备用源从头下载；大小或哈希校验失败不会自动重试，避免接受损坏的安装包。

## v1.5.2 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.5.2

课表界面细节优化
每周的具体日期移到周一至周日下方显示，学期选择更简洁，日期随周次切换同步更新。
```

## v1.5.1 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.5.1

更新线路优化
版本检测和安装包下载优先使用新的加速线路，主线路超时或不可用时自动切换备用线路，让获取新版本更稳定。
```

## v1.5.0 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.5.0

应用内更新，一步到位
发现新版本后，可以直接在 App 内下载安装包，实时查看进度，支持取消和重试。下载完成后会校验安装包并通过系统安装器完成安装，无需再跳转浏览器。
```

## v1.4.4 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.4.4

稳定性优化
修复长时间未使用后，课表、成绩和考试查询显示字段缺失的问题。教务会话过期时，App 会自动恢复会话并继续查询；统一身份认证也已过期时，会明确提示重新登录。
```

## v1.4.3 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.4.3

细节优化
精简登录页和关于页，主页课表全宽展示，让界面更清爽。
```

## v1.4.2 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.4.2

细节优化
调整底部导航栏图标的位置，让操作区更协调。
```

## v1.4.1 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.4.1

细节优化
修复底部导航栏图标与文字显示拥挤的问题，优化系统导航栏适配。
```

## v1.4.0 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.4.0

界面焕新
1. 课表、成绩、考试、我的、登录和关于页面全面换装，采用与官网一致的薄荷青绿配色、圆角卡片、柔和渐变和轻量动效。
2. 课程网格、上下课时间编辑和弹窗同步采用更柔和的圆角样式，信息层次更清晰。

原有功能保持不变：课表与开学日期推算、上课提醒、成绩与考试查询、官方成绩单打印、Excel 导出与应用内更新。
```

## v1.3.0 发布说明（纯文本，可用于 GitHub Release 正文）

```text
岭师助手 v1.3.0

主要更新
1. 正式更名为「岭师助手」。
2. 「我的」学习设置改为设置开学日期，当前教学周根据开学日期自动推算；旧版的周次校准数据会自动换算并保留。
3. 新增「关于岭师助手」：查看应用简介、技术栈、免责声明和当前版本号。
4. 新增「软件反馈」：显示联系邮箱 runro@qq.com，可复制邮箱或发送邮件。
```

## 之后怎么记录更新

- 新版本有重要功能或重大变化时，在 README「主要更新」补一条，并在 GitHub Release 正文写同样简洁的纯文本说明。
- 小修复不新增日志条目；如果必须发版，可在上一项大更新下合并说明，或仅发布 APK。
- 更新说明不写账号、令牌、内部排查过程或个人验证数据。
