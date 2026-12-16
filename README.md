# 素笺（note-watermark）

ColorOS 便签与笔记模块：去水印、自定义水印与导出。

[![GitHub](https://img.shields.io/badge/GitHub-araea%2Fnote--watermark-181717?logo=github&logoColor=white)](https://github.com/araea/note-watermark)
[![Xposed Modules Repo](https://img.shields.io/badge/Xposed%20Modules%20Repo-com.jy.notewatermark-2ea44f)](https://github.com/Xposed-Modules-Repo/com.jy.notewatermark)

## 安装

从[模块市场](https://modules.lsposed.org/module/com.jy.notewatermark/)安装 `NoteWatermark.apk`，在 LSPosed 2.x 或更新（libxposed API 102）中启用模块，作用域勾选 `com.coloros.note`（便签）与 `com.oplus.aipaper`（笔记），再冷启动对应应用。两个应用装了哪个就作用于哪个。

## 使用

分享长图时底部样式可选 `不显示`、`留白` 或 `自定义`；在「素笺」里可导出全部笔记或便签为 ZIP，保存到系统「下载」目录，加密内容不导出。样式规则、导出目录结构与字段见[使用说明](docs/usage.md)。

## 限制 / 风险

- 按 ColorOS 17.0.0.107、笔记 17.1.17、便签 17.0.24 核验，其他版本需实机验证。
- 分享页只接管已识别的 NearMe、ColorOS 与 OPlus 路径，无法可靠识别时不修改应用。
- 「笔记」里灵感洞察、AI 对话、网页概览等功能的分享图另有水印，不在处理范围；AI 生成内容的标识也不处理。
- 导出「笔记」借用应用自带的 zstd 解码器读取正文。解码器不可用或某条正文无法解析时仍会导出纯文本，并在 `导出说明.txt` 里计数。

## 链接

- [模块市场](https://modules.lsposed.org/module/com.jy.notewatermark/)
- [MIT](LICENSE-MIT) / [Apache-2.0](LICENSE-APACHE)
