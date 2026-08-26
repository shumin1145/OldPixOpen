# OldPix Open（opob 开源版）

> 基于 Android 的 Pixiv 第三方开源客户端（开源 beta 版），项目代号 `opob`。

## 项目简介

本仓库为 OldPix 客户端的开源版本源码，包含完整的 Android 工程结构与 Java 源码。

## 主要功能（基于源码模块推断）

- 作品浏览与详情页（`DetailActivity` / `FullImageActivity`）
- 账号登录（`LoginActivity` / `PixivClient`）
- 插画搜索（`SearchActivity`）
- 收藏管理（`BookmarksActivity`）
- 插画下载与下载管理（`DownloadManager` / `DownloadsActivity`）
- 离线缓存浏览（`OfflineActivity` / `HardCacheManager`）
- 瀑布流图片展示（基于 `Picasso` + 自定义 `WaterfallAdapter`）

## 目录结构

```
├── AndroidManifest.xml      # 应用清单
├── build.ps1                # PowerShell 构建脚本
├── src/                     # Java 源码（包名 com.oldpix.open.beta）
├── res/                     # 资源：布局 / 图片 / 字符串 / 样式
├── libs/                    # 第三方 jar 依赖
└── tools/                   # 辅助脚本（api_audit.py / elf_check.py）
```

## 依赖（libs/）

| 库 | 版本 | 用途 |
|----|------|------|
| Bouncy Castle (bctls / core / prov) | 1.58.0.0 | SSL / 加密 |
| OkHttp | 2.7.5 | 网络请求 |
| Okio | 1.6.0 | IO 支持 |
| Picasso | 2.5.2 | 图片加载 |
| multidex | 1.0.3 | 方法数分包 |

## 构建

使用仓库根目录的 `build.ps1`（PowerShell）进行构建，具体步骤见脚本内注释。

## 安全与合规

- `.gitignore` 已排除签名私钥（`*.keystore` / `*.jks` / `*.p12` / `*.pfx`）与构建产物（`*.apk` / `*.aab` 等），请勿将私钥提交到公开仓库。
- 本项目仅供学习研究之用，相关接口与数据归 Pixiv 所有，请遵守其服务条款及当地法律法规。
