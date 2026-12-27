# 软件图标

8.0 的主题是 **「金笺新书」**：暖金纸页上以 Ma Shan Zheng 行书写一个「笺」字，下方一横落款，右下角一枚青玉印章，印面留出一枚菱形光点。相比 7.0 的宋体黑体字，行书笔势更疏朗、更有落款气质，在 24dp 仍能认出字形；青玉印与落款横收进自适应安全圆，圆形遮罩不再切到印章。

- `icon.svg` 是彩色源稿（`viewBox="18 18 72 72"`，含圆角裁切，用于市场 PNG 与下载页）。
- `icon-monochrome.svg` 是主题单色源稿，保留行书字形、落款横与印章菱形镂空。
- 自适应图层、Android 13+ 单色层、旧式圆角图标、**页头徽记 `ic_brand_mark`** 都由 `scripts/generate-icons.py` 从这两份 SVG 生成，并纳入 Git；普通 APK 构建不需要 Python。
- `res/font/sujian_wordmark.ttf` 是同一款 Ma Shan Zheng 只保留「素笺」两字的子集字体（约 4KB），用于页头字标与国内下载页字标。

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

「笺」字与字标轮廓取自 Ma Shan Zheng（© 2018 The Ma Shan Zheng Project Authors，SIL Open Font License 1.1），转换为矢量路径或子集字体后使用，不含完整字体文件。许可全文见 [OFL-MaShanZheng.txt](OFL-MaShanZheng.txt)。

8.0 方案对比见 [docs/design/proposals/icon-concepts.png](../docs/design/proposals/icon-concepts.png)。
