# 听书盒子 275 · Android 原生版 0.1.0

基于用户已成功测试的「275 / 拾音盘」单书访问流程实现的原生 Android 有声书客户端。

## 已实现

- 275 搜索有声小说，搜索结果显示**不同演播版本**，包括书名、演播者和标称集数。
- 首次打开专辑时自动建立设备会话、提交提取任务、等待提取完成、读取完整章节列表。
- 点击章节调用 `https://api.365ting.com/tingyou/stream` 播放，不套网页、不打开浏览器。
- 使用 AndroidX Media3 / ExoPlayer，顺序连播，上一集/下一集、拖动进度、1.0–2.0 倍速。
- 后台前台服务持续播放和通知栏暂停/恢复。
- 书架收藏、单本续听进度和章节位置（SharedPreferences 保存）。
- 导入手机已有的 M4A/MP3 等音频文件，通过 Android 文档选择器获得持续读取权限。
- 刷新章节，连载追更时可重新读取目录。

## 使用方式（首次安装）

1. 安装 APK，首次打开默认检索《捞尸人》。
2. 在结果中找到正确的演播版本（例如「传说中的方片K」），点击专辑。
3. 先读取章节，首次访问可能需要执行服务端提取任务。
4. 点击章节即可在线播放，点击「加入书架」可收藏。暂停或切换页面不会立即停止后台播放。
5. 在「本地」页可导入手机中您已持有、允许使用的音频文件。

## GitHub Actions 一键编译 APK

1. 在 GitHub 新建**独立仓库**，把本工程的全部文件（包含隐藏目录 `.github`）上传到仓库根目录。
2. 打开仓库 **Actions** → **Build TingShuBox APK** → **Run workflow**。
3. 构建成功后，打开对应 Run → **Artifacts** → **TingShuBox275-debug-APK**，下载 ZIP，解压得到 `app-debug.apk`。
4. 把 `app-debug.apk` 安装到 Android 手机上即可（Android 8.0 起）。

注意：这是**调试版 APK**，由 GitHub Actions 自动签名。首次安装即可，不需要自己申请发布证书。

## 本地 Android Studio 编译

环境：Android Studio、Java 17、Android SDK API 35。打开项目根目录，执行 Gradle `:app:assembleDebug`，或直接点击 Run。项目采用 Gradle 8.9 / Android Gradle Plugin 8.7.3（没有附带 Gradle wrapper JAR，GitHub Actions 会直接安装 Gradle）。

## 接口信息及限制

这个项目**没有内置破解、伪装付费身份、签名绕过、会员账号共享或批量抓取受保护音频的功能**。

流量仅访问 `https://api.365ting.com` 的已公开路径，依赖该服务的当前可用性、访问权限及数据合法性。

- 搜索：`GET /tingyou-app/search?keyword=...`
- 设备会话：`POST /api/auth/device-login`
- 提取：`POST /tingyou-app/import` + `GET /tingyou-app/import/status`
- 章节：`GET /api/albums/{id}/tracks?user_id=...`
- 播放：`GET /tingyou/stream?album=...&idx=...`

这些路径来自本次讨论中已试通的测试程序及公开第三方适配源码。接口可能变动，某些作品可能不提供音频，原平台收费内容也不保证具有再传播或下载授权。请只播放您获准访问的内容。

### 尚未实现

- 其它书源（本版先把275跑通）。
- 批量音频下载、受保护收费内容的提取。
- 账户云同步、封面图片加载及车载媒体按钮适配。
- 发布版签名与应用商店上架。

## 安全说明

- 关闭明文 HTTP；应用无内置长期 API 密钥。
- 手机本地生成设备标识，不调用设备硬件 ID。
- 所有网络 IO 在后台线程，播放文件进程使用系统 Media3。
- 不收集通讯录、短信、麦克风、位置等权限。

## 当前验证状态

此前 Windows 单书测试工具由用户确认有效。本工程是基于同一调用流程新编写的 Android 客户端；当前运行环境没有 Android SDK，**这里没有实际编译或设备实测过 APK**。使用 GitHub Actions 首次构建后仍应测试实际播放，不能将“源码完成”视为“安装验证通过”。
