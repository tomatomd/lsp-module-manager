# LSP 模块管家（LSP Module Manager）

读取本机 LSPosed 的 `modules_config.db`（root），列出所有已安装模块及其作用域应用，支持单个模块或全局**一键停止作用域内所有应用**（`am force-stop`）。

本仓库同时发布两个版本：

| 版本 | 目录 | 说明 | 包名 |
| --- | --- | --- | --- |
| 自实现版 v1.0.4 | `selfimpl/` | 纯 Java + Android 原生 View，零第三方依赖，自绘界面（Material 3 / MIUIX 手写双风格） | `com.yg.lspmodmanager` |
| 标准执行版 v1.1.0 | `standard/` | Kotlin + Jetpack Compose，**使用官方 Material3 组件与官方 Miuix 0.7.0 库**（`top.yukonga.miuix.kmp:miuix:0.7.0`），可切换 M3 / MIUIX 风格 | `com.yg.lspmodmanager` |

两版包名相同、签名证书相同（CN=YG），可在同一台手机上互相覆盖安装。

## 功能

- root 复制 `/data/adb/lspd/config/modules_config.db`（含 -wal/-shm）到缓存目录，只读方式列出模块与作用域应用，显示真实应用名与图标。
- 搜索过滤模块/应用；展开模块查看其作用域应用列表。
- 单模块「停止作用域应用」与全局「一键停止全部」：对每个作用域应用执行 `am force-stop --user <userId> <pkg>`，跳过系统核心与本应用；逐条显示成功/失败/跳过原因。
- 顶部风格切换按钮：M3（官方 Material3）↔ MIUIX（官方 Miuix），选择持久化到 SharedPreferences，默认 M3。

## 使用

1. 手机需已安装 LSPosed（root），并授予本 App root 权限。
2. 安装对应版本的 APK（Release 页可下载 `lsp-module-manager-v1.0.4.apk` 自实现版 / `lsp-module-manager-v1.1.0.apk` 标准执行版）。
3. 打开 App → 等待读取完成 → 展开模块或直接点顶部「一键停止全部」。

## 构建

### 自实现版（无需 Gradle）

```bash
cd selfimpl
# 需要 android.jar、aapt2、d8.jar、apksigner.jar、zipalign；签名密钥库通过 KS 指定
KS=/path/to/your.jks KS_PASS=... KS_ALIAS=... bash build.sh
```

依赖通过环境变量覆盖：`AJ`（android.jar）、`AAPT2`、`D8JAR`、`APKSIGNER_JAR`、`ZIPALIGN`。

### 标准执行版（Gradle）

```bash
cd standard
# local.properties 里配置 sdk.dir
gradle :app:assembleRelease
```

`app/build.gradle.kts` 中 `signingConfig = signingConfigs.getByName("debug")`，发布时请替换为自己的 release 密钥库。

## 签名与版本身份

- 开发者：`@tomatomd`
- 交付签名：`YG-5BE7-351E-C3DA-CEEC`
- 两版 APK 均使用同一发布证书（CN=YG），证书 SHA-256：`a34b50c66a93635b4c6a3be30dbf72c24e1f6227c5964fbc5cba1afe5eb170e0`

## 版本

- **自实现版 v1.0.4**（versionCode 5，41,755 B）：Material 3 改版 + M3/MIUIX 双风格切换；源码 `selfimpl/`。
- **标准执行版 v1.1.0**（versionCode 6，8,427,414 B）：Compose + 官方 Material3 + 官方 Miuix 0.7.0 重写，M3/MIUIX 切换持久化；源码 `standard/`。
