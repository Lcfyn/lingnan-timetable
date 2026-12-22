# 岭南课表 Android

面向岭南师范学院同学的免费、原生 Android 课程表 App。每位同学使用自己的学号和统一身份认证密码登录，直接查看自己的课表、成绩和考试安排，并可在上课前收到本机提醒。

- **完全免费**：没有账号系统、付费功能、广告或统计 SDK，也不需要把密码交给任何第三方服务器。
- **原生 Android**：Kotlin + 经典 View，最低 Android 8.0（API 26），安装包约 5.5 MB。
- **当前版本**：`1.2.2`（versionCode 7），包名 `com.lingnan.timetable`。
- **安装包**：[GitHub Releases](https://github.com/Lcfyn/lingnan-timetable/releases/latest) 的 `LingnanTimetable-v1.2.2.apk` 附件（无法直连 GitHub 时可[经 gh-proxy.org 加速下载](https://gh-proxy.org/https://github.com/Lcfyn/lingnan-timetable/releases/download/v1.2.2/LingnanTimetable-v1.2.2.apk)；本地副本位于 `../release/LingnanTimetable-v1.2.2.apk`）。发布密钥 v2 签名；校验值见 Release 附件摘要、本地 `SHA256SUMS.txt` 及下方验证记录。
- **1.2.2 官方成绩单有效性修复**：修正成绩单提交参数：`sfzx` 应保持空值，旧版误传教务行数据里的显示值「是」，会让教务把全部课程过滤掉并返回写着「没有成绩数据!」的占位 PDF。现在下载后会解析官方 PDF 正文，发现占位/空白成绩单自动重试并显示友好错误，不再把空白 PDF 交给用户打印或保存。
- **1.2.1 官方成绩单流程修复**：按岭南教务系统「学生成绩总表打印」页面真实使用的请求顺序重写生成流程：加载成绩单页 → 查询本人信息 → 读取当前可选格式 → 检查可打印状态 → 确认返回 PDF → 生成文件 → 下载官方 PDF。修复旧版 HTTP 404；此版本生成的 PDF 正文可能为空，已由 1.2.2 修正。
- **1.2.0 成绩单打印入口**：成绩页新增「成绩单打印」，实时从教务系统「信息查询 → 学生成绩总表打印」读取当前账号可打印的成绩单格式并申请生成官方 PDF；成功后可直接调用系统打印服务，或通过系统文件选择器保存 PDF。成绩单只在内存中处理，不写入 App 缓存。
- **1.2.0 GitHub 加速**：版本检查默认走 `https://gh-proxy.org/https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest`，Release 里的 APK 下载链接和发布页链接也自动套用 `https://gh-proxy.org/` 前缀，方便无法直连 GitHub 的网络。学校教务请求不会经过该加速服务。
- **1.1.0 查询提示修复**：查询未来学期（如下一学期）时，如果学校返回空课表、非预期数据或请求失败，App 统一显示 **“查询失败或课表未开放查询”**，不再显示空表格或原始接口错误；旧版本留下的空课表缓存也不会被当作有效课表展示。当前及历史学期的正常查询保持原逻辑。
- **1.1.0 版本更新提醒**：App 启动时扫描 GitHub 最新 Release。如果发布了比当前安装版本更新的正式版本，会弹窗显示当前版本、最新版本与更新说明；点「立即更新」会打开系统浏览器下载 APK（没有 APK 附件时打开 Release 页面），不会静默安装或强制更新。
- **1.0.2 下一学期选择**：学期列表加入下一学期（当前第一学期可选同学年第二学期，当前第二学期可选下一学年第一学期），保留当前与历史学期；首次打开仍默认当前学期。查看未来学期时课表从第 1 周开始，提醒排程仍按实际当前学期计算；课表、成绩、考试三个页面共用该选择器。
- **1.0.1 界面优化**：课表改为单屏七日视图，不再左右滑动；去掉表格边框和多余的本周列表；优化成绩页导出按钮位置、「我的」设置行间距与图标对齐，解决窄屏下的挤压、贴边问题。

> 本项目是非官方学生工具，与岭南师范学院官方无关。学校登录页、验证码或教务接口调整后可能需要更新；请仅查询本人信息，不要用他人的学号或密码登录。

## 界面截图

以下截图均来自 Android 模拟器，数据是通过**本地演示缓存**注入的虚构学生「陈思远」及虚构课程、成绩、考试，**不是真实同学的数据，也不代表学校实际返回的数据格式**。

| 课表（第 1 周） | 课表（切换到第 3 周） | 周次校准 |
| --- | --- | --- |
| <img src="docs/screenshots/timetable.png" width="240" alt="课表界面"> | <img src="docs/screenshots/timetable-week3.png" width="240" alt="第3周课表"> | <img src="docs/screenshots/week-chooser.png" width="240" alt="周次选择器"> |
| **成绩** | **考试地点查询** | **我的** |
| <img src="docs/screenshots/grades.png" width="240" alt="成绩界面"> | <img src="docs/screenshots/exams.png" width="240" alt="考试界面"> | <img src="docs/screenshots/me.png" width="240" alt="我的界面"> |
| **登录** | **选择学期** | **导出 Excel** |
| <img src="docs/screenshots/login.png" width="240" alt="登录界面"> | <img src="docs/screenshots/term-chooser.png" width="240" alt="学期选择器"> | <img src="docs/screenshots/export-xlsx.png" width="240" alt="导出 Excel 的文件选择器"> |
| **本机提醒通知** | **新版本更新弹窗** | **官方成绩单已生成** |
| <img src="docs/screenshots/reminder-notification.png" width="240" alt="上课提醒通知"> | <img src="docs/screenshots/update-dialog.png" width="240" alt="发现新版本更新弹窗"> | <img src="docs/screenshots/transcript-generated.png" width="240" alt="官方成绩单已生成，可打印或保存 PDF"> |

## 功能

### 课表为主页
- 登录后直接进入课表。**周一至周日共七列和 12 个节次完整显示在一屏内，不需要左右滑动**。课表不绘制外框、网格线或分割线，只用无描边的柔和课程块和极淡的隔行底色帮助对齐。
- 可切换学年学期（列表顶部包含下一学期，并保留当前及历史学期）、查看上一周 / 下一周，或点「回到本周」。首次打开默认当前学期；未来学期从第 1 周开始，按钮显示「回到第 1 周」。在「我的 → 当前教学周」中可把当前教学周校准为第 1–30 周。
- 课程块按星期和节次展示课程名称、地点、教师；窄列里课程名、楼名与教室号自动换行，不会把「A203」硬拆开。单周、双周、分段周次会被展开为具体周列表。点击任意课程可查看完整时间、周次、地点、教师、校区、学分、学时等信息。
- 顶部显示当前学年学期和缓存中的学生姓名。
- 「我的课表」页右上角的刷新按钮会从学校教务重新拉取并更新本机缓存与提醒；无网络时仍可查看已经缓存的数据。
- 查询未来学期（例如当前为第一学期时查看第二学期）时，如果教务返回空 `kbList`、缺字段、无法解析的数据或请求失败，页面与提示统一为 **「查询失败或课表未开放查询」**，只显示友好空状态，不会展示服务器原始报错内容；查询成功但解析不出任何课程也按未开放处理，且不会把空结果写入缓存。学校会话过期时仍会引导重新登录。

### 成绩
- 按学年学期查询并缓存成绩，展示课程、成绩、绩点、学分、课程性质、教师、考核方式等。
- 成绩页汇总课程数、总学分、加权成绩、加权平均绩点（仅按实际存在数值的课程计算）。
- 「导出成绩（Excel）」生成真正的 `.xlsx` 文件，可保存到系统文件选择器中的位置。
- **「成绩单打印」**的数据来源是教务系统「信息查询 → 学生成绩总表打印」。App 会实时打开官方成绩单页面，查询并只匹配当前登录学号的本人信息（不读取身份证号、手机号），读取当前账号可选的成绩单格式，优先使用中文成绩单，再按教务系统实际的检查、生成、下载流程提交请求并取得官方生成的 PDF；不使用 App 自己排版的替代表格，也不硬编码某一种成绩单格式。下载后会在内存里检查 PDF 正文：只有「没有成绩数据!」等占位文字或没有可提取正文时视为生成失败，自动重试并提示「成绩单生成失败：教务系统返回的成绩单没有成绩数据，请稍后重试。」。
- 获取成功后弹出「成绩单已生成」，显示格式与文件大小，可选择 **「打印」**（调用 Android 系统 `PrintManager`，由系统打印服务完成打印或另存为 PDF）或 **「保存 PDF」**（调用系统文件选择器保存到用户选择的位置）。
- 成绩单属于个人敏感信息：PDF 字节仅在内存中用于当次打印或保存，不写入 App 缓存/SharedPreferences，也不上传到第三方；只有用户在系统界面确认保存时才会写入所选位置。
- 成绩单功能需要已登录、有可用网络且教务当前开放成绩单打印。会话失效仍会提示重新登录；未开放、格式列表为空、返回空白占位成绩单、生成失败或网络异常时显示友好提示，不显示服务器 HTML/JSON 原文，也不会把不合格的 PDF 交给系统打印或保存。

### 考试地点查询
- 按学年学期查询考试安排，展示考试名称、时间、校区与教室地点、座位、考试形式、教师等。
- 考试、补考等不同考试类型按接口返回的 `ksmc` 等字段显示；地点由校区和教室组合而来。

### 上课时间提醒
- 在「我的」中开启提醒后，App 会根据当前课表在本机用 `AlarmManager` 排程每节课的提醒。
- 可提前 **5 / 10 / 15 / 30 / 60 分钟**提醒；默认 15 分钟。
- 可在「上课时间」中修改 12 节课的起止时间，保存后课表展示和提醒排程同步更新。
- 通知权限需由用户授予；Android 12+ 若系统未允许「闹钟和提醒」，会显示提示并引导到系统设置。若不允许精确闹钟，App 会退回非精确排程，提醒可能稍有延迟。
- 支持开机后/应用更新后重新排程（`BootReceiver`）。若用户手动「强行停止」App，系统会清除闹钟，再次打开 App 后会重新排程。

### 导出
- 课表、成绩均支持导出 `.xlsx`（自实现的最小 OOXML 写入器，不依赖第三方 Office 库或网络服务）。
- 导出时会打开 Android 系统 DocumentsUI，保存成功后给出提示。
- 导出文件包含表头、数据列、自定义列宽、表头样式及冻结首行。

### 版本更新提醒
- 更新源默认为经加速的 `https://gh-proxy.org/https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest`。`GitHubAcceleration.wrap()` 只对 `https://github.com/...` 和 `https://api.github.com/...` 加 `https://gh-proxy.org/` 前缀（已带前缀不重复），并把 Release 信息中的 APK 下载地址与发布页地址一并转换为加速地址；本地联调用的 `http://127.0.0.1`、`http://10.0.2.2` 不经过加速。可在构建时通过 `updateApiBase` 覆盖 API 根地址（例如直连 `https://api.github.com`）。
- 每次启动进入前台时检查一次，同一次运行中两次检查至少间隔 6 小时；只读取 Release 元数据，不读取账号、学号、课表或本机文件。
- 只比较正式版本的 `tag_name`（例如 `v1.1.0`）；草稿、预发布版本、相同版本和旧版本都不会弹窗。比较按数字逐段进行，因此 `1.10.0` 会正确大于 `1.9.0`。
- 有新版本时弹窗显示「发现新版本 vX.Y.Z」、当前安装版本、最新版本与 Release 更新说明。点「立即更新」用系统浏览器打开该 Release 的 HTTPS APK 附件下载地址（经 `gh-proxy.org` 加速）；没有 APK 附件时打开 Release 页面（同样加速）。是否下载安装由用户在浏览器/系统中确认，App 不会自动安装。
- 检查失败（断网、超时、GitHub 限流、返回异常等）会静默跳过，不影响登录、查课表或本地提醒；下次启动再检查。

### 账号与隐私
- 每位同学使用**自己的学号 + 统一身份认证密码**登录；不使用开发者账号，也不向其他同学展示彼此的信息。
- 密码只在登录过程中存在于内存中，用于学校统一身份认证，不写入 SharedPreferences、数据库或日志，也不上传到任何第三方。
- 登录 Cookie、课表/成绩/考试缓存保存在应用私有目录（其他普通应用无法读取），`android:allowBackup="false"`。
- 退出登录会清除 Cookie 和全部个人课表、成绩、考试缓存并取消已排程的提醒，但保留作息时间与提醒偏好，且会在登录页保留学号便于下次登录。
- 所有学校网页请求走 `https://csvpn.lingnan.edu.cn` 原生复现 WebVPN/CAS 协议，再通过 WebVPN 网关访问正方教务；没有引入 WebView 自动填密码或绕过验证码。学校要求验证码时由用户手动输入图片验证码。
- 版本检查仅发送普通的 HTTPS Release 元数据请求（带有应用标识 `LingnanTimetable-Android`），不携带任何学校账号、Cookie、成绩或设备标识。默认经第三方 `gh-proxy.org` 转发到 GitHub API，点击更新时浏览器也从该加速服务下载 Release 附件；GitHub 与 `gh-proxy.org` 会看到常规网络请求信息（如 IP 地址、User-Agent）。除更新检查/下载外，学校教务和成绩单请求不经过 `gh-proxy.org`。
- 应用不包含广告、统计或追踪 SDK；依赖只有 AndroidX/Material、OkHttp、Gson 和 Kotlin 协程。

## 安装与使用

1. 在 Android 8.0 及以上手机浏览器中从 [GitHub Releases](https://github.com/Lcfyn/lingnan-timetable/releases/latest) 下载 `LingnanTimetable-v1.2.2.apk`（无法直连 GitHub 时使用上方加速下载链接），允许浏览器「安装未知应用」后安装。当前版本是自签名发布包；已安装 v1.0.0–v1.2.1 的同学可直接覆盖安装 v1.2.2（同一发布密钥），首次安装也无需卸载其他应用；以后升级必须使用同一个发布密钥签名。收到更新弹窗后点「立即更新」会在浏览器打开下载页（经 `gh-proxy.org`），下载完成后仍需在系统中确认安装。
2. 打开「岭南课表」，输入学号与学校**统一身份认证密码**，点击登录。不是正方教务的单独密码。
3. 若学校要求验证码，在弹窗中按图片输入；验证码错误会自动刷新重试，可取消后重新登录。连续输错账号密码可能触发学校安全策略，请确认后再试。
4. 登录后进入课表页，按提示授予通知权限；在「我的」开启提醒、检查精确闹钟权限，并按学校校历校准本周是第几周。
5. 若需查询成绩、考试，可在对应页面选择学年学期并点击刷新。首次查询需要网络，之后即使断网也能查看已缓存内容。打印官方成绩单时，在「成绩」页点「成绩单打印」；生成成功后点「打印」调起系统打印服务，或「保存 PDF」后自行保存/打印。
6. 在部分厂商系统（小米、华为、OPPO、vivo 等）上，如希望提醒准时，建议在系统设置中允许 App 自启动/后台运行并将省电策略设为不受限制。不要将 App 强行停止。

## 构建与测试

本机环境（Windows PowerShell）：

```powershell
$env:JAVA_HOME='C:\Users\Administrator\.jdks\jbr-21.0.11'
$env:ANDROID_HOME='F:\Android\Sdk'
$env:ANDROID_SDK_ROOT='F:\Android\Sdk'
cd F:\word\lingnan-android
.\gradlew.bat testDebugUnitTest assembleRelease --console=plain
```

- JDK 17 及以上（当前使用 JDK 21）、Android SDK platform 35 与 build-tools 35.0.0。
- 首次运行需要联网下载 Gradle 8.9、AGP 8.7.0、Kotlin 2.0.21 及 AndroidX/OkHttp/Gson 依赖；`--offline` 在缺少 `aapt2-8.7.0-12006047` 缓存时会失败。
- 单元测试：`.\gradlew.bat testDebugUnitTest --console=plain`。当前为 **40 个 JVM 单元测试**：密码协议 4 个、课表/成绩/考试解析与学期/查询工具 10 个、XLSX 2 个、未来学期错误归一化 5 个、成绩单格式解析/下载路径/错误文案/官方生成表单 9 个、官方 PDF 正文占位校验 3 个、版本比较/GitHub Release 解析与加速地址 7 个，全部通过。
- 发布构建输出：`app/build/outputs/apk/release/app-release.apk`。
- 调试构建：`.\gradlew.bat assembleDebug`，输出 `app/build/outputs/apk/debug/app-debug.apk`。
- 默认发布构建只允许 HTTPS 访问 GitHub API。若需在本地联调更新弹窗，可显式覆盖 API 根地址：`.\gradlew.bat assembleDebug -PupdateApiBase=http://10.0.2.2:8766 --console=plain`。只有 debug 构建允许对 `10.0.2.2`/`127.0.0.1` 使用明文 HTTP，release 不包含该测试配置；交付 APK 不使用该覆盖参数。

### 发布签名

- 专用自签名密钥库：`keystore/lingnan-release.jks`，别名 `lingnan`，RSA 2048，有效期 10000 天。
- `keystore.properties` 保存路径与密码，供 Gradle 自动签名。**请妥善备份该密钥和密码，且不要把它们上传到公开仓库或发给同学**；只需分发 APK。
- 缺失 `keystore.properties` 时仍可执行 `assembleRelease`，但会得到未签名包，不能直接安装。
- 不要把 debug 包当成稳定的升级包分发；发布 APK 使用本项目的 `app-release.apk`。

## 项目结构

```
app/src/main/java/com/lingnan/timetable/
├── model/Models.kt                 数据模型（Timetable、Grade、Exam、报告与摘要）
├── core/
│   ├── Crypto.kt                   WebVPN 主机加密、CAS AES-CBC、正方 RSA
│   ├── Http.kt                     WebVPN 客户端、持久 CookieJar、HTML 清洗
│   ├── WebVpnAuth.kt               WebVPN + CAS 登录、验证码桥接、错误文案
│   ├── ZfClient.kt                 正方 SSO 入口、课表/成绩/考试/官方成绩单请求
│   ├── TimetableParser.kt          课表 JSON → Timetable
│   ├── GradeExamParsers.kt         成绩/考试 JSON → 报告
│   ├── Terms.kt                    学期估算、周次计算、作息时间
│   ├── TimetablePolicy.kt          未来学期空结果/错误归一化与固定提示文案
│   ├── Transcript.kt               官方成绩单格式解析、下载地址校验与 PDF 内容校验
│   ├── PdfTextReader.kt            官方成绩单 PDF 正文提取（Flate 流与 ToUnicode 映射）
│   ├── Updates.kt                  版本号比较、Release 解析、GitHub 加速与更新检查器
│   └── ...
├── export/XlsxExporter.kt          课表、成绩的 .xlsx 导出
├── reminder/                       本机闹钟排程、通知/开机接收器
├── ui/                             登录、主界面与四个页面
└── AppRepository.kt                网络、缓存、登录态、偏好统一入口
app/src/test/                        JVM 单元测试与本地课表 fixture
app/src/main/res/                    布局、颜色、主题、图标
keystore/                            本地发布密钥（不要公开）
```

## 验证记录（2026-12-22，v1.2.2）

**v1.2.2 本次验证：**
- `.\gradlew.bat testDebugUnitTest assembleRelease --console=plain` 成功，**40 个 JVM 单元测试全部通过**。新增 `PdfTranscriptTest` 3 个：合成的占位 PDF 被拒绝、缺少有效正文的 PDF 被拒绝、含有效文本的 PDF 被接受；`TranscriptPolicyTest` 更新为断言成绩单筛选表单只提交 `ids`、`gsdygx`，`sfzx` 等行显示值不进入打印表单。
- 发布包 `LingnanTimetable-v1.2.2.apk` 为 5,522,433 字节，SHA-256 `f50b8d3c2e1e07969015a47cfd1120837b31b4514bcaabe410aceca2884baace`；`aapt2` 确认为 `com.lingnan.timetable`、versionCode 7 / versionName 1.2.2、compileSdk 35 / targetSdk 35；`apksigner verify --verbose --print-certs` 确认仅 APK Signature Scheme v2 有效，证书 SHA-256 为 `8cd238a6652efe4f10fbe38ae679d0009dd49fa9394636391ade20ab21c7abff`（与 v1.0.2–v1.2.1 相同，可覆盖升级）；发布构建默认 `UPDATE_API_BASE` 仍为 `https://gh-proxy.org/https://api.github.com`。
- **真实账号端到端验证（Android 15 模拟器，最终发布包）**：通过统一身份认证与图片验证码登录，成绩页读取到本人成绩；点击「成绩单打印」成功弹出「成绩单已生成」，格式「中文成绩单」，文件大小 104 KB。通过 App「保存 PDF」到系统文件选择器后拉取文件检查：PDF 为 1 页、106,572 字节，PyPDF 提取正文 1,585 个字符，首行是「岭南师范学院学业成绩表」，含实际课程与成绩，不含「没有成绩数据」占位文字；另一次保存的 106,672 字节 PDF 同样有 1,585 个字符的有效正文。点击「打印」成功进入 Android 系统 `com.android.printspooler`，显示 A4、1 页预览（Page 1 of 1）。测试账号信息只用于当次验证，未写入源码、文档、测试资源或提交记录。
- **线上更新链路（Android 15 模拟器）**：公开仓库 `main` 与 `v1.2.2` 标签已推送，正式 Release [v1.2.2](https://github.com/Lcfyn/lingnan-timetable/releases/tag/v1.2.2) 已发布 APK 附件。直接请求与经 `gh-proxy.org` 请求的 latest API 均返回 `v1.2.2`、纯文本更新说明与 5,522,433 字节的 APK 附件；通过加速地址完整下载后的 SHA-256 与本地发布包一致。模拟器在保留登录数据的情况下降级到官方 v1.2.1 后重新启动，实际弹出「发现新版本 v1.2.2」，正确显示当前版本 1.2.1、最新版本 1.2.2 及修复说明；点「立即更新」实际调起系统浏览器，地址为 `https://gh-proxy.org/https://github.com/Lcfyn/lingnan-timetable/releases/download/v1.2.2/LingnanTimetable-v1.2.2.apk`。随后用官方 v1.2.2 覆盖安装成功，仍保留登录状态并进入课表，重启后因已是最新正式版不再提示更新。
- 修复前的真实请求对照测试（仅本地诊断，不进入仓库）：同一账号、同一时刻，旧版表单生成 56,259 字节占位 PDF，提取正文只有「没有成绩数据!」；将 `sfzx` 置空后生成约 106–107 KB、正文含课程和成绩的有效 PDF。对照结果确认根因是错误提交行中的显示值，而非账号权限或等待时间不足。

**v1.2.1 历史验证（保留原始记录；其生成的 PDF 正文为空，已由 v1.2.2 修复，不能作为有成绩的证据）：**

**v1.2.1 本次验证：**
- `.\gradlew.bat testDebugUnitTest assembleRelease --console=plain` 成功，**37 个 JVM 单元测试全部通过**。新增 3 个成绩单协议测试：解析官方格式码与中文优先选择、仅按当前学号匹配本人且表单不含身份证号/手机号/姓名及 `wjlx`、官方 jqGrid 查询表单与带引号文件类型响应。其余覆盖密码协议 4 个、课表/成绩/考试解析与学期/查询工具 10 个、XLSX 2 个、未来学期错误归一化 5 个、成绩单旧有解析/下载路径/错误文案 6 个、版本比较/GitHub Release 解析与加速地址 7 个。
- 发布包 `LingnanTimetable-v1.2.1.apk` 为 5,517,453 字节，SHA-256 `fbb7ed85d00fd7f29e434254f9cb1fca12e72436ea8140278000e6ce266d6990`；`aapt2` 确认为 `com.lingnan.timetable`、versionCode 6 / versionName 1.2.1、compileSdk 35 / targetSdk 35；`apksigner verify --verbose --print-certs` 确认仅 APK Signature Scheme v2 有效，证书 SHA-256 为 `8cd238a6652efe4f10fbe38ae679d0009dd49fa9394636391ade20ab21c7abff`（与 v1.0.2–v1.2.0 相同，可覆盖升级）；发布构建默认 `UPDATE_API_BASE` 仍为 `https://gh-proxy.org/https://api.github.com`。
- **真实账号端到端验证（Android 15 模拟器）**：使用学校统一身份认证账号和图片验证码登录成功，App 实际加载本人课表与成绩。点击「成绩单打印」后成功显示「成绩单已生成」：成绩单格式「中文成绩单」、文件大小 55 KB，不再出现 HTTP 404。测试所用账号信息只用于当次验证，没有写入源码、README、测试资源或提交记录；验证后已清理模拟器内的登录数据。
- **系统打印链路**：点「打印」成功打开 Android 系统打印服务，预览显示「Page 1 of 1」与 A4；选择系统内置「Save as PDF」后通过 DocumentsUI 保存，得到 56,632 字节、`%PDF-1.4` 文件头的 PDF。点 App 的「保存 PDF」同样打开系统文件选择器并保存了 56,259 字节的 `%PDF-1.4` 官方 PDF，与直接经教务接口取得的官方文件大小一致。本次验证了系统打印服务交接及生成 PDF，未连接实体打印机、未在实体手机上验证厂商打印服务。
- **线上更新链路**：公开仓库已推送 `main` 与 `v1.2.1` 标签，正式 Release [v1.2.1](https://github.com/Lcfyn/lingnan-timetable/releases/tag/v1.2.1) 已发布，GitHub 资产摘要、`gh-proxy.org` 的 latest API 返回结果以及经加速服务完整下载的 APK SHA-256 均与本地发布包一致。在 Android 15 模拟器安装官方 v1.2.0 旧包后启动，经加速 API 实际弹出「发现新版本 v1.2.1」，当前版本、最新版本与纯文本更新说明显示正确；点击「立即更新」实际调起系统浏览器，地址为 `https://gh-proxy.org/https://github.com/Lcfyn/lingnan-timetable/releases/download/v1.2.1/LingnanTimetable-v1.2.1.apk`。随后用官方 v1.2.1 包覆盖安装成功，登录状态保留，重新启动因已是最新正式版不再提示更新。

**v1.2.0 历史验证（保留原始记录；其成绩单生成已由 v1.2.1 修正）：**

**v1.2.0 本次验证：**
- `.\gradlew.bat testDebugUnitTest assembleRelease --console=plain` 成功，**34 个 JVM 单元测试全部通过**：新增成绩单 6 个（教务页面可用格式解析、无可用格式判断、带引号/转义的下载地址提取、仅允许同源下载地址、仅接受 PDF 文件头与安全错误文案、PDF 文件名生成）及 GitHub 加速 1 个（默认 API、附件下载和 Release 页面均使用 `gh-proxy.org`）。
- 发布包 `LingnanTimetable-v1.2.0.apk` 为 5,514,637 字节，SHA-256 `be569309b352b57d6f59763849ac82819278372d3f724689843aa673eee96785`；`aapt2` 确认为 `com.lingnan.timetable`、versionCode 5 / versionName 1.2.0、minSdk 26 / targetSdk 35；`apksigner verify` 确认仅 APK Signature Scheme v2 有效，证书 SHA-256 为 `8cd238a6652efe4f10fbe38ae679d0009dd49fa9394636391ade20ab21c7abff`（与 v1.0.2–v1.1.0 相同，可覆盖升级）；release 的 `UPDATE_API_BASE` 已确认是 `https://gh-proxy.org/https://api.github.com`。
- 成绩单打印界面回归（Android 15 模拟器、本地虚构演示缓存）：成绩页显示「成绩单打印」及说明「数据来源：教务系统『学生成绩总表打印』· 官方 PDF」，与成绩列表不重叠。点击后，在无有效学校会话的演示环境中显示友好系统 Toast「成绩单生成失败：未找到可用的成绩单格式，可能当前暂未开放成绩单打印。」，未出现原始 HTML；真实会话过期仍走重新登录。**没有真实学校账号，未实际取得并打印/保存一份官方成绩单**；格式解析基于教务页面结构的样例，学校真实页面若不同可能需调整。
- GitHub 线上发布：公开仓库 <https://github.com/Lcfyn/lingnan-timetable> 已推送 v1.2.0 源码与标签，Release `v1.2.0` 已发布 APK 附件，GitHub 记录的附件 digest、经 `gh-proxy.org` API 返回的结果、通过 `gh-proxy.org` 完整下载文件的 SHA-256 均与本地发布包一致。Release 正文已改为纯文本，App 弹窗可直接阅读。
- 真实更新链路（模拟器）：安装官方 v1.1.0 旧包并载入演示缓存后启动，成功弹出「发现新版本 v1.2.0」；再用当前源码构建一个仅把版本临时降为 1.1.0 的 debug 包（验证后已还原，默认仍走 `gh-proxy.org`），启动后同样经线上加速 API 弹出纯文本更新说明。点击「立即更新」实际调起系统浏览器并打开 `https://gh-proxy.org/https://github.com/Lcfyn/lingnan-timetable/releases/download/v1.2.0/LingnanTimetable-v1.2.0.apk`。最终签名 v1.2.0 包全新安装并载入演示缓存后显示版本 1.2.0，因已是最新正式版不弹窗，成绩页新入口正常。
- 本次未用真实账号验证官方成绩单生成、系统打印或保存 PDF 的端到端流程；未在实体手机上验证系统浏览器下载 APK 与厂商打印服务。

**v1.1.0 本次验证：**
- `.\gradlew.bat testDebugUnitTest assembleRelease --console=plain` 成功，**27 个 JVM 单元测试全部通过**（新增未来学期策略 5 个、版本检查 6 个）。发布包 5,502,617 字节，SHA-256 `881c51d9c9abcbac74d1319269bcca4642e974bf0f18e0a410e0e62da2dd4fbc`；`aapt2 dump badging` 确认为 `com.lingnan.timetable`、versionCode 4 / versionName 1.1.0、minSdk 26 / targetSdk 35；`apksigner verify` 确认 APK Signature Scheme v2 有效，签名证书 SHA-256 为 `8cd238a6652efe4f10fbe38ae679d0009dd49fa9394636391ade20ab21c7abff`，与 v1.0.2 相同。
- 未来学期策略单测：无数据未来学期（`kbList` 为空或所有行被跳过）归一为固定文案「查询失败或课表未开放查询」；当前/历史学期空课表、未来学期有数据、未来学期任意接口/解析/网络异常、非未来会话过期等分支均按预期处理，会话过期仍走重新登录。
- Android 15（API 35）模拟器、虚构演示缓存、飞行模式：选择「2026-2027学年 第二学期」时，① 无缓存、② 已有旧版写入的空课表缓存，两种情况界面均显示「2026-2027学年 第二学期 · 暂无可查课表」和空态正文「查询失败或课表未开放查询」，不出现空表格、服务器 HTML 或缺失字段名。该 UI 验证走的是断网失败路径及旧空缓存迁移；学校返回空 `kbList`/异常数据的分支由 JVM 单测覆盖，未用真实账号查询真实下一学期。
- 版本更新本机联调（debug 构建指向本机模拟 GitHub Release API）：远端与当前同为 v1.1.0 时启动无弹窗；远端 v1.2.0 时弹出「发现新版本 v1.2.0」，正文正确显示当前版本、最新版本和纯文本更新说明；点「稍后再说」弹窗消失；点「立即更新」确认调起系统浏览器（`WebViewBrowserActivity`）。检查失败时静默，不影响主界面。
- 最终 release APK 验证：先从已签名 v1.0.2 覆盖安装 v1.1.0，返回 `Success`，旧演示登录态与课表保留，「我的」页显示「岭南课表 Android 1.1.0 · 完全免费」，无更新弹窗（线上尚无 Release，失败静默）；随后卸载并全新安装 v1.1.0，冷启动正常停在统一身份认证登录页。release 构建的 `UPDATE_API_BASE` 已确认是 `https://api.github.com`，未使用本机 HTTP 覆盖。
- 正式 GitHub 仓库及 v1.1.0 Release 的线上更新弹窗需在仓库发布后实测；本地测试服务器仅用于界面/逻辑联调，不作为 App 更新源。

**v1.0.2 下一学期功能（本次验证）：**
- `testDebugUnitTest` 16 个 JVM 测试全部通过（密码协议 4、解析与学期/查询工具 10、XLSX 2）；`assembleRelease` 成功。发布包 5,494,801 字节，SHA-256 `d49d89c8f5b2e60a3572948036a983f6d00674e20f8a1c004002339be316f20b`，`apksigner verify` 确认 APK Signature Scheme v2 有效、证书与 v1.0.1 相同；`aapt2 dump badging` 确认为 `com.lingnan.timetable` versionCode 3 / versionName 1.0.2。
- 学期规则单测覆盖：当前为 2026-2027 第一学期时，下一学期是 2026-2027 第二学期；当前为第二学期时，下一学期跨到下一学年第一学期。默认列表 9 项（下一学期置顶 + 当前 + 7 个历史学期），当前仍为默认选中；正方查询参数 `xnm/xqm` 与学期标签均正确映射。
- Android 15 模拟器 + 本地演示缓存回归（演示日期 2026-12-22）：首次打开且没有已保存的学期选择时，课表标题为 `2026-2027学年 第一学期`，选中第 1 周。「选择学期」对话框有 9 项，`2026-2027学年 第二学期` 位于顶部，当前第一学期带选中标记，其后是 7 个历史学期，取消按钮可见。选择下一学期后，标题与学期按钮均变为 `2026-2027学年 第二学期`，从第 1 周显示（5 个上课安排），按钮为「回到第 1 周」；再切到第 3 周（6 个安排）后点该按钮回到第 1 周。强制停止后重新打开仍保留选中的下一学期与第 1 周。成绩页、考试页的学期列表同样出现下一学期并可切换（测试时使用本地演示缓存，没有向学校请求该学期数据）。
- 已复核 v1.0.2 正式发布包：课表页同样显示 9 项学期列表、可选下一学期并显示「回到第 1 周」；「我的」页显示 `岭南课表 Android 1.0.2 · 完全免费`。README 的学期选择器截图已更新为含下一学期的 9 项列表。
- 提醒排程代码固定读取真实当前学期（`Terms.current()`），提前查看下一学期课表不会把下一学期课表用于当前学期的提醒；本次为代码路径核对，未等待真实到点提醒。
- 覆盖升级验证：先安装已签名的 v1.0.1 并注入本地演示缓存，旧版可选学期列表为 8 项（没有下一学期）；用同一发布密钥执行 `adb install -r LingnanTimetable-v1.0.2.apk` 返回 `Success`，版本更新为 1.0.2，数据保留并自动进入已登录课表，默认仍为 2026-2027 第一学期。随后卸载测试数据并全新安装 v1.0.2，冷启动正常停在统一身份认证登录页。

**v1.0.1 / 基础功能验证（历史，仍适用）：**
- `testDebugUnitTest` 14 个测试全部通过；`assembleRelease` 成功。
- 发布 APK 通过 `apksigner verify`（APK Signature Scheme v2）与 `aapt2 dump badging` 检查，SHA-256 记录在发布目录。
- v1.0.1 界面优化回归（Android 15 模拟器 + 本地演示缓存）：在 1080×2340 屏幕中，课表周一至周日七列、12 个节次和左侧时间从 08:00 到 23:00 全部一屏可见，没有横向滚动控件；第 1 周 → 第 3 周 → 回到本周切换正常，第 3 周增加了 1 个上课安排；点击课程仍能打开完整详情。
- 逐页检查课表、成绩、考试、我的四个页面：成绩页「导出 Excel」与学期按钮分居第二行两侧，「更新于」位于成绩概览卡右上角；「我的」设置行之间、分隔线、文字与右箭头之间均有独立间距，底部退出按钮和版本号不再贴近。UI 层级 bounds 与 OCR 检查未发现内容控件重叠。
- 课表窄列优化：地点「博学楼A203」「致远楼C302」「博学楼B305」等按「楼名 / 教室号」换行显示，不再省略为「A20…」或拆开数字；文字行间留有可见间隙。
- 在 Android 15（API 35）x86_64 模拟器上卸载 debug 包后全新安装 release APK，冷启动到登录页正常，显示「岭南课表」「统一身份认证登录」「完全免费 · 数据仅保存在本机」。
- 覆盖升级验证：先安装已签名的 v1.0.0 release 并写入本地演示缓存（旧版界面正常读取），随后用同一发布密钥签名的 v1.0.1 执行 `adb install -r`，返回 `Success`；启动后仍是已登录状态，自动进入 v1.0.1 的单屏七日课表，「我的」显示 `岭南课表 Android 1.0.1 · 完全免费`。最后卸载测试数据并全新安装 v1.0.1，确认默认停在登录页。
- 对学校真实统一认证端点做过无敏感数据的探测：可获得图形验证码；故意输入不存在的测试账号时，学校返回 401 和真实错误提示，App 捕获并显示友好文案；取消验证码可回到登录页；错误提示与「动态码」错误识别正常。相关过程中未使用或保存真实同学的账号密码。
- 用**本地演示缓存**（非真实课表）在模拟器上逐页运行：课表第 1 周与切换第 3 周后的内容变化；成绩 6 门与摘要；考试 4 场及地点；周次选择器 1–30 周（滚动到底部按钮仍可见、可取消、可保存）；学期选择器 8 个选项；作息时间编辑保存；提醒开关、提前时间切换；退出登录确认后 Cookie 清空、课表/成绩/考试缓存删除。
- Excel 导出：通过系统文件选择器把演示课表导出为 `课表_2025_1.xlsx`、成绩导出为 `成绩_2025_1.xlsx`，用 openpyxl 重新打开验证行数/列数/表头/数据正确。
- 提醒：已确认 `dumpsys alarm` 中当前演示数据排程出多个 `RTC_WAKEUP` 闹钟；通过 `am broadcast` 触发 `ReminderReceiver`，`dumpsys notification` 中实际出现标题、正文正确的通知（`class_reminders` 通道）；真实到点提醒尚未等待触发验证。

**尚未验证 / 已知限制：**
- v1.2.2 已使用真实学生账号在 Android 15 模拟器完成统一身份认证（含图片验证码）、本人课表与成绩读取，以及官方成绩单 PDF 的生成、正文检查、系统打印服务交接和保存。**考试查询未在本轮真实账号验证**；不同部署若路径、权限或字段有差异，仍可能查询失败。
- 学校登录页、验证码或教务接口可能调整。若后续真实环境与当前实现不一致，当前/历史学期的查询错误会显示原因以便排查，未来学期则统一显示「查询失败或课表未开放查询」（会话过期仍提示重新登录）。
- 成绩单生成按 2026-12-22 本校教务页面实际的接口路径和提交顺序实现；正文校验针对本校当前返回的文本型 PDF（Flate 流 + ToUnicode）。若学校升级正方教务、调整打印流程或改为扫描图片/加密 PDF，需要重新核对参数并调整校验；校验失败会安全地拒绝打印或保存，不会交付空白成绩单。
- 未在实体手机上测试厂商后台限制、通知展示样式或厂商打印服务；模拟器为 Android 15 原生界面，本次成绩单验证使用系统打印服务生成 PDF。
- 未接入应用商店、未配置推送服务（提醒完全本地，不需要联网推送）；卸载应用会删除本机缓存与偏好，但提醒闹钟也会随卸载清除。
- Python 版仍可用于电脑端/网页端查看与导出，位于兄弟目录 `..\lingnan-timetable`；网页版部署信息不在此 Android 仓库内。

## 许可与分发

本项目为同学间免费使用的非官方工具，不提供任何成绩或教务数据担保。请仅查询本人信息，不要修改为收费或插入广告。若学校要求整改或接口不可用，应停止分发并联系维护者。
