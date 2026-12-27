# 软件图标

主题是「金笺落款」：暖金底上以墨色宋体写一个「笺」字，下方一横落款，右下角一枚青玉印章，印面留出一枚菱形光点。去掉别人的水印、留下自己的落款，就是素笺做的事。

- `icon.svg` 是彩色源稿（`viewBox="18 18 72 72"`，含圆角裁切，用于市场 PNG 与下载页）。
- `icon-monochrome.svg` 是主题单色源稿，保留字形、落款横与印章菱形镂空。
- 自适应图层、Android 13+ 单色层、旧式圆角图标、**页头徽记 `ic_brand_mark`** 都由 `scripts/generate-icons.py` 从这两份 SVG 生成，并纳入 Git；普通 APK 构建不需要 Python。

```sh
python scripts/generate-icons.py
python scripts/generate-icons.py --check
```

市场 PNG 从同一 SVG 导出（512×512，透明圆角），需要 `puppeteer-core` 与 Chromium：

```sh
NODE_PATH=/path/to/node_modules CHROMIUM=/path/to/chromium node scripts/render-icon.cjs
```

依赖装在其他目录时，可用 `NODE_PATH` 指向对应的 `node_modules`。下载页用的 `icon.svg` 由 `deploy/publish-aliyun.sh` 直接上传，无需单独导出。

## 字形来源

「笺」字轮廓取自 Noto Serif CJK SC Black（© 2017–2024 Adobe，SIL Open Font License 1.1），转换为矢量路径后嵌入图标，不含字体文件本身。许可全文见 [OFL-NotoSerifCJK.txt](OFL-NotoSerifCJK.txt)。页头字标使用系统宋体（`serif`），不额外打包字体。
