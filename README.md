# 素笺（note-watermark）

ColorOS 便签与笔记模块：去水印、自定义水印与导出。

[![GitHub](https://img.shields.io/badge/GitHub-araea%2Fnote--watermark-181717?logo=github&logoColor=white)](https://github.com/araea/note-watermark)
[![Xposed Modules Repo](https://img.shields.io/badge/Xposed%20Modules%20Repo-com.jy.notewatermark-2ea44f)](https://github.com/Xposed-Modules-Repo/com.jy.notewatermark)

## 安装

从[模块市场](https://modules.lsposed.org/module/com.jy.notewatermark/)安装 `NoteWatermark.apk`，在 LSPosed 2.x 或更新（libxposed API 102）中启用模块，作用域勾选 `com.coloros.note`（便签）与 `com.oplus.aipaper`（笔记），再冷启动对应应用。两个应用装了哪个就作用于哪个。

## 使用

分享长图时底部样式可选 `不显示`、`留白` 或 `自定义`；改动即时保存，重新打开分享页后生效。

在「素笺」里可按全部或所选范围导出笔记、便签为 ZIP：选择页按应用里的笔记库层级展开/收起，支持文件夹三态勾选、搜索自动展开命中路径、展开全部与收起全部，选择结果和展开状态都会记住。导出包附带可离线搜索的 `index.html` 笔记库、纸墨排版的阅读页、干净的纯文本与真实附件；导出过程显示进度并可取消。也可备份应用数据到「下载」。

自动更新优先走国内镜像，失败时回退 LSPosed 模块仓库与 GitHub；下载支持断点续传，安装前校验签名、版本与 SHA-256。选择范围、导出格式、备份与更新说明见[使用说明](docs/usage.md)。

## 设计

素笺 8.0 以「金笺新书」为徽记——暖金纸页、Ma Shan Zheng 行书「笺」、落款横与青玉印，页头字标也换成同一套行书字形。不跟随壁纸动态取色，浅色与深色保持同一套纸墨令牌；选择页是一棵与笔记库一一对应的可展开文件夹树，导出的 `index.html` 把纸墨阅读体验带到任何浏览器。细节见[设计系统](docs/DESIGN.md)与[性能实测](docs/performance.md)。

## 限制 / 风险

- 按 ColorOS 17.0.2、笔记 17.10.50、便签 17.1.0 核验，其他版本需实机验证。
- 分享页只接管已识别的 NearMe、ColorOS 与 OPlus 路径，无法可靠识别时不修改应用。
- 「笔记」里灵感洞察、AI 对话、网页概览等功能的分享图另有水印，不在处理范围；AI 生成内容的标识也不处理。
- 导出「笔记」借用应用自带的 zstd 解码器读取正文。解码器不可用或某条正文无法解析时仍会导出纯文本，并在 `导出说明.txt` 里计数。
- 导出包不包含应用自动生成的分享缩略图；笔记正文引用的图片、附件会原样保留。
- 应用数据备份包含数据库、附件与设置，不含自动恢复；恢复步骤写在压缩包的 `备份说明.txt` 里，需要 root。

## 链接

- [模块市场](https://modules.lsposed.org/module/com.jy.notewatermark/)
- [MIT](LICENSE-MIT) / [Apache-2.0](LICENSE-APACHE)
