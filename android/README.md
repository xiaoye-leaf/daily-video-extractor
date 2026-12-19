# 视频提取器 · 安卓版 v3.0.0

抖音 / 快手 / B站 主页与单视频提取、批量下载的安卓客户端，是桌面版（`douyin_daily.py`）的移动端重写实现。

## 安装

1. 把 `dist_android/video-extractor-3.0.0.apk` 传到手机（数据线 / 网盘 / 微信文件传输助手均可）。装好这一版之后就不用再传了，见下面的“应用内更新”。
2. 手机上点开安装，首次会提示“未知来源应用”，允许一次即可。
3. 要求 **Android 7.0（API 24）及以上**，targetSdk 34，arm64 / x86 均可（纯 Java，无原生库）。

APK 用调试密钥签名（CN=Video Extractor），因此系统会显示“未通过官方渠道”。想要正式签名时改 `android/build.ps1` 里的 keystore 即可。

## 怎么用

1. 顶部右侧 **登录**：抖音必须登录（WebView 登录一次，Cookie 保存在本机），B站/快手需要看私密或完整列表时也建议登录。
2. 把主页链接或视频链接粘到输入框：
   - 抖音主页 `https://www.douyin.com/user/MS4wLjAB...`
   - 快手主页 `https://www.kuaishou.com/profile/3x...`
   - B站主页 `https://space.bilibili.com/123456`（直接填数字 UID 也行）
   - 单视频：抖音 `/video/七千...`、`v.douyin.com/x`、快手 `/short-video/3x...`、B站 `BV1xx411c7mD`、`av170001`、`b23.tv/x`
3. 选日期范围 → **读取作品**。
4. 勾选（或直接点）**下载选中**：没有勾选时默认下载当前列表。

## 功能对照

| 能力 | 安卓版 |
| --- | --- |
| 抖音单视频（分享链接） | ✅ 解析 `iesdouyin` 分享页，**免登录、免 WebView** |
| 抖音主页 | ✅ WebView 拦截官方接口（需登录） |
| 快手单视频 | ✅ 读取页面 `__APOLLO_STATE__` |
| 快手主页 | ⚠️ 仅首屏（GraphQL 签名接口无法在客户端重放） |
| B站主页 | ✅ wbi 签名 + 分页，纯 HTTP，不需要浏览器 |
| B站单视频 | ✅ `view` + `playurl`；有登录时走 DASH 高码率 |
| 并发下载 | ✅ 默认 3 线程（1~6 可调） |
| 断点续传 | ✅ HTTP Range，未完成的 `.part` 会接着下 |
| 仅音频 | ✅ `MediaExtractor` 抽音轨到 m4a，不重编码 |
| 图文作品 | ✅ 逐张保存到相册 |
| 日期筛选 / 搜索 / 只看未下载 / 重试失败 | ✅ |
| 历史去重 | ✅ 已下载的会自动跳过 |

## 文件保存位置

- 视频：`Movies/视频提取器/<平台>/<作者>/<日期>/日期_时间_ID_标题.mp4`
- 音频：`Music/视频提取器/...`（仅音频模式）
- 图片：`Pictures/视频提取器/...`
- Android 9 及以下会写到同名公共目录并通知相册扫描；临时文件放在应用私有目录，成功后自动删除。

## 去水印（v1.1.0 新增）

抖音单视频走的是 `https://www.iesdouyin.com/share/video/<id>/` 分享页里的 `_ROUTER_DATA`，
把 `play_addr` 的 `playwm` 改写成 `play` 就是无水印直链；解析失败才回落到 WebView 抓包。

所以手机上的用法简化为：**复制抖音分享口令（整段，含“5.33 复制打开抖音…”那串）→ 粘贴 → 读取作品 → 下载选中**，不用先登录。
实测同一个链接在 `aweme/v1/play` 上会 302 到 CDN，返回 `content-type: video/mp4`。

### 变更记录

- v3.0.0：抖音图文作品解析补上 `image_infos` 字段（网页接口里图集用的是这个键，不是 `images`），图文现在能出图。同时引入自动化解析测试：`android/test.ps1` 在普通 JVM 上编译 `Parsers.java` + `VideoMeta.java`，用 `android/test/fixtures/` 里的真实响应结构跑 19 项断言（抖音视频/图文、快手详情/评论、B站 view），全部通过才继续打包。
- v2.9.2：`PageBridge.Listener.onJson` 改为返回 `boolean`，表示“这份数据够用了”。快手页面会连续发多个 graphql 请求（`visionCommentList` 评论、`visionVideoDetail` 详情……），之前拿到第一个就 `done = true`，于是总是解析到评论那份数据，报「快手接口没有返回作品数据」。现在只有解析出作品才停止，否则继续轮询下一个响应；抖音详情同理。
- v2.9.1：修掉「登录页显示已登录、主界面仍弹需要登录」。原因是 `MainActivity` 里还留着一个只看 `kuaishou.server.web_st` 的旧判定，现在统一走 `CookieJar.loggedIn()`。另外快手的**预检查改成软提示**：不再提前拦下来弹窗，直接尝试解析，只有截到的响应真的是人机验证（`result:400002`）才提示去登录 —— 预检查天然容易误判，改成事后判定。
- v2.9.0：登录状态判定与持久化加强。新增 `CookieJar`：登录页每次 flush 时把三个平台的 Cookie 各存一份到 `SharedPreferences`；`LoginActivity` 启动时先把快照写回 `CookieManager`（系统清理掉也能恢复），`Net.cookieFor()` 在浏览器 Cookie 为空时自动用快照兜底。判定改成多标记：快手认 `kuaishou.server.web_st` / `kuaishou.server.web_ph` / `userId` / `passToken` 任一，抖音认 `sessionid` / `sessionid_ss`；状态行每 1.5 秒自动刷新。
- v2.8.2：修掉「登录后返回就掉了」的问题。`CookieManager` 的持久化是异步的，原来 `onDestroy` 里直接 `web.destroy()`，Cookie 还没落盘就被丢了；现在 `onPageFinished`、`onPause`、`onDestroy` 三处都调用 `CookieManager.getInstance().flush()`。登录页顶部新增状态行（`抖音 已登录 · 快手 未登录 · B站 已登录`），扫码确认后当场就能看到变化，再按返回。
- v2.8.1：快手的登录地址去掉 `callback` 参数。`https://passport.kuaishou.com/pc/account/login/?sid=…&callback=…` 这种带回调的形式会被风控判成「跳转地址不合法」并顺带触发短信验证；改成裸的 `https://passport.kuaishou.com/pc/account/login/`（实测 37 KB、含 `qrcode` 元素）即可正常显示二维码。
- v2.8.0：登录页改为直接打开三个平台的**扫码登录页**：抖音 `https://sso.douyin.com/`、快手 `https://passport.kuaishou.com/pc/account/login/?sid=kuaishou.web.cp.api`、B站 `https://passport.bilibili.com/login`。这三个页都是 PC 窄布局（宽度约 400px），桌面 UA 下不会超出屏幕；用手机 App 扫码即可完成登录，Cookie 落到 `.douyin.com` / `.kuaishou.com` / `.bilibili.com`，解析时 `CookieManager` 直接复用。
- v2.7.1：登录页默认使用**移动端 UA**（移动版布局的登录入口在可视区内，不再被桌面侧栏挤到屏外），并加「手机版 / 桌面版」一键切换；`Updater.check()` 改成 `CompletionService` 命中即返回 —— 任一源报出新版本立刻弹窗，其余任务取消，等待上限 2.6 秒（之前要等全部任务完成）。
- v2.7.0：`Capture` 改为**在 `shouldInterceptRequest` 里直接取响应体** —— 用页面自己的 `WebResourceRequest.getRequestHeaders()` 加上 `CookieManager` 的 Cookie 发一次请求，把拿到的 JSON 交给解析器，同时把这份字节原样回给页面（页面功能不受影响）。之前是“拦到 URL 再裸重放”，缺 `a_bogus` 需要的 header，返回空 body，表现为 `End of input at character 0 of`。另外：登录页 `setLoadWithOverviewMode(true)` 让整页适配屏宽（登录按钮不再被裁到屏幕外）；封面下载按平台给 Referer（B站必须 `https://www.bilibili.com/`，抖音/快手用移动端 UA）；「去水印」按钮单条链接也改走 `resolveSingle`。
- v2.6.0：登录页重做（抖音/快手/B站 三个入口 + 双指缩放 + 刷新），不再需要在网页里翻找登录按钮；快手未登录时解析会直接弹「需要登录 → 去登录」；抖音主页/日常列表未登录同样提示；B站封面在 `stripScheme` 里把 `http://` 升级为 `https://`（之前 http 封面被系统拦下，表现为灰色空块）。`Capture` 的作品列表拦截扩展到 `/aweme/post`、`/aweme/daily`、`/aweme/favorite`，并把拦截到的接口 URL 写进日志。
- v2.5.0：`PageBridge` 的 JS 钩子现在记录请求方法并过滤 `OPTIONS` 预检与小于 200 字节的响应 —— 之前会先截到预检的空 body，直接送进 JSON 解析得到 `End of input at character 0 of`。B站单条链接改为解析阶段就把 `view` 的封面/标题/时长和 `playurl` 的音视频流补齐，结果卡能直接显示封面和预览；快手失败时日志打印原始响应片段（含 `result:400002` 人机验证的情况）。
- v2.4.1：修复更新下载缓存 bug。索引模式拿到的 `Info.versionCode` 是 0，缓存文件名退化成 `video-extractor-0.apk`，只要文件存在就直接复用 —— 结果每次“更新”都装回第一次下过的包（表现为小米安装器显示 `2.3.0 -> 2.3.0`）。现在按 `versionName` 命名缓存、下载后用 `PackageManager.getPackageArchiveInfo` 校验包内版本号，不符就换下一个源并报错。
- v2.4.0：**解析链路重做**。抖音 `iesdouyin` 分享页的 `_ROUTER_DATA` 现在 `item_list` 为空（SSR 数据下线），快手页面也没有 SSR 数据，两边都改成在 WebView 里用 JS 钩子截获页面自己发出的接口响应（抖音 `aweme/v1/web/aweme/detail`、快手 `graphql`），签名由页面自己算；B站播放地址从已废弃的 `/x/player/playurl` 改为 wbi 签名的 `/x/player/wbi/playurl`（这是之前 B站一直拿不到直链的原因）。新增 `PageBridge`（JS 注入 + 轮询取响应）与 `Parsers.parseKuaishouGraphql`。
- v2.3.0：深色模式。右上角新增主题按钮，循环 跟随系统 → 日间 → 夜间，选择写入 `SharedPreferences`；实现方式是 `attachBaseContext` 里覆写 `uiMode`，让 `values-night` 整套资源生效，没有另建布局。深色配色：底 `#0F1218`、卡片 `#171B23`、描边 `#262C38`、主色 `#6E86FF`，按钮在深色下用 20% 白的毛玻璃。
- v2.2.0：更新检测改为**版本号索引**——每次发布额外写一个 `dist_android/idx/<versionCode>.json`，文件名随版本变化，CDN 无法返回旧内容；App 并行探测 `idx/(code+1..code+3).json` + GitHub 目录接口，3.5 秒兜底，正常一两个请求就命中。更新弹窗底部加“打不开更新？点这里复制下载链接”。
- v2.1.1：图标改浅色玻璃底（去掉边角蓝）并在鱼尾下加两道白色水圈；修掉 `下载选中` / `保存相册` 等按钮底部被父布局裁切（父容器 `clipChildren=false`，主按钮投影降到 2dp）；按钮改为半透明毛玻璃（`btn_ghost` 55%→85% 白 + 白色描边，`btn_primary` 90% 渐变 + 白色内描边）；启动日志改为读取真实版本号。
- v2.1.0：新图标（矢量渐变：液态玻璃球 + 鲸鱼尾巴）；图文作品改为两列缩略图网格（勾选 / 全选 / 批量保存）；修掉卡片内按钮阴影与文字被父布局裁切的问题；更新弹窗改成自绘白色圆角卡片；`Updater.check()` 改为四个镜像并行取最高版本、总时限 9 秒。
- v2.0.0：预览支持播放 / 暂停 / 继续；整体视觉重做（浅色渐变背景、白色 18dp 圆角卡片 + 细边框 + 轻投影、胶囊按钮、蓝色主色 `#4D6BFE`、浅色状态栏），排版顺序保持原样。
- v1.4.2：更新地址按实测结果重排（`gh-proxy` → `raw.githubusercontent` → jsDelivr → testingcf），并保留“多镜像取最高版本”；原因是 jsDelivr 对 `@main` 有约 12 小时缓存，单靠它会出现“推了新版却提示已是最新”。
- v1.4.1：预览框固定 16:9 横屏小窗（竖屏视频居中、两侧留边），播放器从 `VideoView`（SurfaceView）换成 `TextureView` + `MediaPlayer` —— SurfaceView 放在 ScrollView 里会黑屏，这是黑屏的真正原因；首帧抽不到时用封面兜底，画面不再全黑。
- v1.4.0：整页改成可滚动（结果卡不再被截断，保存按钮可点）；预览改为先把视频下到本地缓存、再抽首帧显示，点一下才播放；播放区按视频真实宽高比撑开，竖屏视频不再是大黑条；保存相册优先复用已缓存的预览文件。
- v1.3.0：输入框粘贴后自动把短链展开成 `https://www.douyin.com/video/<id>` 并直接解析；解析结果改成单条结果卡（封面 + 标题 + 内嵌播放器 + 保存相册/保存封面/复制标题）；新增「解析记录」页。
- v1.2.0：界面按轻抖那种极简风重排（大输入框 + 内置「粘贴」+ 单一主按钮）；新增应用内检查更新（GitHub + jsDelivr）。
- v1.1.1：修复分享口令识别 —— 之前从第一个空格切 URL，口令开头的 `5.33` 被当成了链接，现在用正则先揪出 `https://…`。
- v1.1.0：抖音单视频改走 `iesdouyin` 分享页解析（免登录）；短链解析移到后台线程，避免 `NetworkOnMainThreadException`。
- v1.0.0：首版，三平台主页/单视频、并发下载、断点续传、仅音频、图文存图。

## 结果页与解析记录（v1.3.0）

主界面自上而下：输入框（内置「粘贴」）→ 解析记录入口 → 结果卡 → 状态条 → 批量列表。

**粘贴即解析**：点「粘贴」或直接粘完点「去水印」，会先把短链展开（`v.douyin.com/xxx` → `https://www.douyin.com/video/<id>`），
展开后的完整地址会回填到输入框，紧接着自动解析。

**结果卡**：`✓ 已去除水印` + 封面（点「保存封面」直接进相册）+ 标题（「复制标题文案」）+ 内嵌 `VideoView` 预览 + `保存相册`。
预览直接播 `aweme/v1/play` 的直链（会 302 到 CDN）；某些网络环境下预览起不来会提示一句，保存功能不受影响。

**解析记录**：本地保存最近 50 条粘贴内容（文本 + 标题 + 时间），每张卡片有 `去水印 / 文案提取 / 复制 / 删除`，
点「去水印」回到主界面自动解析；记录存在 `SharedPreferences("video_extract")` 的 `history` 键里。
## 应用内更新（v1.2.0 起）

APK 和版本索引都放在 GitHub 同一个仓库里：

```
dist_android/update.json                       版本索引
dist_android/video-extractor-<ver>.apk         安装包
```

App 启动时（以及点右上角「更新」时）会去拉 `update.json`，比较 `versionCode`：

```json
{ "versionCode": 4, "versionName": "1.2.0",
  "notes": "更新说明",
  "urls": [ "jsDelivr 地址", "gcore 镜像", "raw.githubusercontent 地址" ] }
```

- 三个地址依次尝试，哪个通用哪个（国内 jsDelivr 一般可直连，raw 作为兜底）
- 有新版才弹对话框；下载完交给系统安装器（Android 8+ 需要一次性允许「安装未知应用」）
- 安装包走自己的 `UpdateProvider`（content://）交给安装器，适配 Android 7+ 的 file:// 限制

**发布新版本的流程**（我这边一条命令）：改版本号 → `powershell -File android/build.ps1` → 把 APK 和更新后的 `update.json` 推到 GitHub。手机端下次启动就会提示更新。
## 已知限制
1. **抖音主页仍需登录**：主页列表接口要登录态与签名；只有单视频能靠分享页免登录解析。
2. **快手主页只有首屏**：快手列表走 GraphQL POST，请求体无法在拦截层重放，因此主页只解析 HTML 里第一屏的作品；想要更多请用“视频链接”逐条粘贴。
3. **B站高清**：未登录最高 720P；登录后可取 DASH 1080P，音频轨会用 `MediaMuxer` 合并（无 ffmpeg 依赖）。
4. 后台下载依赖应用进程存活；切后台长时间锁屏可能被系统挂起，建议保持前台。
5. 抖音页面结构或风控变化时读取可能失败，日志区会显示原因。

## 构建（源码）

跑解析测试（不需要模拟器，纯 JVM）：

```powershell
powershell -NoProfile -File android/test.ps1
```

打包：
需要 JDK 17 + Android SDK（platform 34 + build-tools 34.0.0），不需要 Gradle，也不依赖 AndroidX：

```powershell
# 1) 取工具链（脚本自带分块下载，应付断流）
python android/fetch_sdk.py            # platforms;android-34 + build-tools;34.0.0
python android/fetch_buildtools.py     # 上一步失败时单独续传 build-tools

# 2) 打包（aapt2 → javac → d8 → zipalign → apksigner）
powershell -File android/build.ps1
```

产物：`dist_android/video-extractor-1.0.0.apk`（约 57 KB）。

> 构建脚本会把源码复制到 `C:\Android\work` 再编译：`aapt2` / `d8` 在含中文的工作目录下会报 “failed to open directory”。

## 代码结构

```
android/app/java/com/leaf/videoextract/
  MainActivity.java   单页界面：输入、日期筛选、列表、下载控制
  VideoAdapter.java   ListView 行（勾选框 + 标题 + 状态）
  LoginActivity.java  可见 WebView，登录一次即可（Cookie 共享）
  Capture.java        抖音抓取：WebView 拦截接口 URL → 用同一 Cookie 重取 JSON
  BiliApi.java        B站 wbi 签名 + 空间页分页（纯 HTTP）
  Parsers.java        三平台 JSON / Apollo 解析
  Resolver.java       下载前补全播放地址（B站 playurl、快手 Apollo）
  Downloader.java     线程池下载、续传、仅音频、失败重试
  Net.java            HttpURLConnection 封装（Cookie、Referer、Range）
  MediaTools.java     MediaExtractor/Muxer：抽音轨、DASH 音视频合并
  Publisher.java      MediaStore / 公共目录落盘
  VideoMeta.java      数据模型 + 平台识别
```

## 验证状态

- ✅ `aapt2 compile/link`、`javac`（`-source 8 -target 8 -bootclasspath android.jar`）、`d8` 全部通过
- ✅ `apksigner verify`：v2 + v3 签名有效，`aapt2 dump badging` 显示 `launchable-activity: com.leaf.videoextract.MainActivity`、label 视频提取器
- ⚠️ 没有在真机/模拟器上跑过：本机没有 Android 设备也没装模拟器，界面与网络链路属于“能编译、能安装、逻辑自洽”的状态，首次实机使用请留意日志区输出。
