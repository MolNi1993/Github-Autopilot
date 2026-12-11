<p align="center">
  <img src="docs/icon.png" width="112" alt="Github Autopilot 应用图标">
</p>

<h1 align="center">Github Autopilot</h1>

<p align="center">
  <b>用一个 ZIP 在 GitHub 上发布项目</b><br>
  仓库 · 一次提交上传全部文件 · 主题 · 带文件的发布版本 · 后台运行 · 11 种语言
</p>

<p align="center">
  <a href="LICENSE"><img alt="许可证：Apache-2.0" src="https://img.shields.io/badge/License-Apache--2.0-blue"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 1.0" src="https://img.shields.io/badge/Version-1.0-success"></a>
  <img alt="仅连接 GitHub API" src="https://img.shields.io/badge/Internet-GitHub%20API%20only-lightgrey">
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.ru.md">Русский</a> ·
  <b>中文</b> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

只需放入一个 ZIP：这款 Android 应用会创建 GitHub 仓库、上传全部文件、设置主题（topics），并发布带有文件的发布版本。无需浏览器，无需来回拖动文件，也没有每次上传最多 100 个文件的限制。

**下载：** APK 位于[发布页面](../../releases/latest)。需要 Android 8.0 或更高版本。

<p>
  <img src="docs/screenshots/zh/01-form.png" width="200" alt="根据 ZIP 填好的表单">
  <img src="docs/screenshots/zh/02-running.png" width="200" alt="显示已用时间和剩余时间的进度">
  <img src="docs/screenshots/zh/03-done.png" width="200" alt="运行完成">
  <img src="docs/screenshots/zh/04-settings.png" width="200" alt="设置">
</p>

## 功能

| 部分 | 内容 |
|---|---|
| **A · 仓库** | 创建仓库：名称、描述、网站、公开或私有，以及 Issues、Projects、Wiki 和 Discussions 开关。 |
| **B · 文件** | 无论文件有多少，都在一次提交中上传项目的全部文件。 |
| **C · 主题** | 设置仓库的主题（topics）。 |
| **D · 发布版本** | 创建带有标签、标题和说明的发布版本，附加发布文件并发布。 |

每个部分都可以关闭，因此应用也能只执行单个步骤，例如为已有仓库发布新版本。打开“如果仓库已存在：更新它”后，项目的新版本会成为一次新的提交加一个新的发布版本。

有两件事仍需手动完成，因为 GitHub 没有为它们提供接口：创建访问令牌（只需一次），以及仓库的社交预览图（social preview）。

## 安装

从[最新发布版本](../../releases/latest)下载 `Github-Autopilot-v1.0.apk` 并在手机上打开。Android 会询问一次是否允许浏览器或文件管理器安装应用。

签名证书的 SHA-256：
`e2639f43243a5a78e650652ac6b237b507109bbb28cae1acc94f8cc37b689474`

## 快速上手

1. 在 GitHub 上**创建令牌**，以下两种方式均可：
   - *经典令牌*：范围 `repo`；如果项目包含 `.github/workflows/` 中的文件，还需 `workflow`。
   - *细粒度令牌*：选择“All repositories”，将仓库权限 **Administration**、**Contents**（如有需要还有 **Workflows**）设为 *Read and write*。

   令牌属于你在浏览器中登录的那个账号。
2. 在应用中：*菜单 → 设置 → GitHub 令牌*，粘贴令牌，点**保存**，再点**检查**。
3. **选择 ZIP**，或从文件管理器把它分享给本应用。
4. 检查应用根据 ZIP 填好的字段，然后点**开始**。

运行期间，应用会在界面和通知中显示百分比进度、已用时间和预计剩余时间。即使其他应用在前台或屏幕关闭，任务也会继续。如果出错，点**继续**即可从中断处接着执行；已经在 GitHub 上的内容不会重复发送。

## ZIP 结构

```
My-App-autopilot.zip
├── autopilot.json        文字和设置
├── RELEASE_NOTES.md      发布版本的说明
├── repo/                 成为仓库的内容
└── release/              附加到发布版本的文件
```

格式的完整说明见 [`app/src/main/assets/universal-prompt.md`](app/src/main/assets/universal-prompt.md)（英文；[德文版](docs/universal-prompt-de.md)）。它是以提示词的形式写成的：把它连同你的项目交给任意 AI 助手，它就会给出完全符合此格式的 ZIP。应用中的*菜单 → ZIP 格式与帮助*里也有同样的文字，可直接复制。

不含这些文件夹的普通 ZIP 也可以使用：其中所有文件都会放入仓库，字段由你手动填写。

## 工作原理

- 文件通过 GitHub 的 Git 数据库接口写入。文本文件随描述目录树的请求一起发送，其他文件作为单独的 blob 发送，从而减少请求数量。
- 创建提交之前，应用会读回完成的目录树，并把每个文件与手机上计算出的校验和进行比对。不一致的文件会重新发送。
- 新仓库只有一次提交。已有仓库会在顶部新增一次提交；ZIP 中没有的文件会被删除。
- 发布版本先以草稿形式创建，然后附加文件，最后发布。半成品的发布版本永远不会出现。
- 按照 GitHub 的建议，应用在两次写入请求之间等待一秒；遇到速率限制时会等待，而不是直接失败。
- 第一次写入之前，应用会检查一切可检查的内容：令牌、名称、仓库或标签是否已存在、文件大小和命名规则。

## 其他功能

- 11 种语言：英语、德语、中文（普通话）、印地语、西班牙语、法语、阿拉伯语、孟加拉语、葡萄牙语、俄语和乌尔都语。首次启动时应用会询问语言。
- 文本文件形式的调试日志（*菜单 → 调试日志*：查看、分享、保存、删除）。首次安装后 24 小时内开启，之后每次启动后开启一分钟。时长可按分钟设置，也可以始终记录或立即开启。令牌永远不会写入日志。
- **重置**会清除所选 ZIP 和所有字段；**退出**会取消正在运行的任务并关闭应用。

## 隐私

应用只与 `api.github.com` 和 `uploads.github.com` 通信，不与其他任何地方通信。没有跟踪，没有广告。令牌使用 Android Keystore 中的密钥加密。备份和设备迁移均已关闭，因此令牌和日志只保留在手机上。

## 构建

在 Android Studio 中打开该文件夹，或使用 Gradle wrapper：

```
./gradlew assembleGithubRelease        （Windows：gradlew.bat assembleGithubRelease）
./gradlew testGithubDebugUnitTest
```

没有签名文件时会生成未签名的发布版 APK。如需签名，请在 `app/` 旁边创建 `signing/signing.properties`：

```
github.storeFile=<signing/ 中的 keystore 文件>
github.storePassword=<密码>
github.keyAlias=<别名>
github.keyPassword=<密码>
```

单元测试会针对模拟的 GitHub 服务器运行完整任务：150 多个各种棘手类型的文件、速率限制、丢失的响应、取消和继续。`ReadmeScreenshotTest` 会把本 README 中的图片生成到 `app/build/outputs/readme-screens`。

## 许可证

Apache License 2.0，详见 [LICENSE](LICENSE)。

本应用使用 AndroidX、Jetpack Compose、Kotlin、kotlinx.coroutines 和 OkHttp，均采用 Apache License 2.0。
