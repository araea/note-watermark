ColorOS 便签与笔记模块：去水印、自定义水印与导出。

按 ColorOS 17.0.2、笔记 17.10.50、便签 17.1.0 核验，其他版本需实机验证。

## 安装

从[模块市场](https://modules.lsposed.org/module/com.jy.notewatermark/)安装 `NoteWatermark.apk`，在 LSPosed 2.x 或更新的框架中启用，作用域勾选「笔记」（`com.oplus.aipaper`）与「便签」（`com.coloros.note`），再冷启动应用。

## 使用

分享长图时底部样式三选一：`不显示` 隐藏底部、`留白` 保留约两行空白、`自定义` 替换文字（最多 80 字符）。改动即时保存，重新打开分享页生效。

在「素笺」里导出全部或所选范围的笔记、便签为 ZIP，保存到系统「下载」目录。选择页是一棵与笔记库一一对应的可展开文件夹树：点文件夹展开/收起，三态勾选框一次选择整个子树，搜索自动展开命中路径，展开状态与范围都会记住。导出包包含可离线搜索的 `index.html` 笔记库、纸墨阅读页、干净纯文本与真实附件，自动跳过分享缩略图与加密内容；导出过程显示进度并可取消；也可备份应用数据（数据库、附件与设置）。

自动更新优先走国内镜像，失败回退 LSPosed 模块仓库与 GitHub，下载支持断点续传与签名、SHA-256 校验。

## 限制 / 风险

分享页只接管已识别的 NearMe、ColorOS 与 OPlus 路径，无法可靠识别时不修改应用。「笔记」里灵感洞察、AI 对话、网页概览等功能的分享图另有水印，不在处理范围。应用数据备份不含自动恢复，恢复需要 root，步骤写在压缩包的 `备份说明.txt` 里。

## 链接

- [源码](https://github.com/araea/note-watermark)
- [设计系统](https://github.com/araea/note-watermark/blob/main/docs/DESIGN.md)
- [性能实测](https://github.com/araea/note-watermark/blob/main/docs/performance.md)
