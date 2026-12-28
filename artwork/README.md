# 软件图标

9.0 的主题是 **「金笺一字」**：暖金纸页上一枚居中的 Ma Shan Zheng 行书「笺」——单字即品牌。8.0 的落款横与青玉印在重排验证后被去掉：三者叠压且越界（前景 5.4% 越出安全圆，落款横 39% 越界，字–印重叠 100.7 unit²），而单字更干净、缩到 24dp 也更清晰。

- 字形缩放 0.84，变换 `translate(9.9 14.1) scale(0.84)`，外框 38.61 × 47.88（y 30.06–77.94、x 34.70–73.31），中心正好落在画布中心 (54, 54)。
- 字高占 72dp 真实视野的 66.5%（正常 Logo 比例，不顶满也不缩成小字）；全部采样点距中心最远 29.59（32.5 校验上限内留 2.9 余量）。
- 背景是 4 层柔和光感：金笺线性渐变、左上辉光、暗角、左下琥珀晕。相比 8.0 去掉了硬边纸角色块、同心圆环与为印章服务的青玉晕。
- `icon.svg` 是彩色源稿（`viewBox="18 18 72 72"`，含圆角裁切，用于市场 PNG 与下载页）。
- `icon-monochrome.svg` 是主题单色源稿，只保留字形，变换与彩色稿一致。
- 自适应图层、Android 13+ 单色层、旧式圆角图标、**页头徽记 `ic_brand_mark`** 都由 `scripts/generate-icons.py` 从这两份 SVG 生成，并纳入 Git；普通 APK 构建不需要 Python。
- `res/font/sujian_wordmark.ttf` 是同一款 Ma Shan Zheng 只保留「素笺」两字的子集字体（约 4KB），用于页头字标与国内下载页字标。

```sh
python scripts/generate-icons.py          # 生成 res/ 下的矢量资源并校验布局
python scripts/generate-icons.py --check  # 一致性 + 布局契约校验（失败即非零退出）
```

生成器只用 Python 标准库，支持 `<path>` / `<rect>`（圆角矩形转 `A` 圆弧）、线性与径向渐变（含 `stop-opacity` 合并为 ARGB）、`<g>` 的 translate/scale。旧式图标与页头徽记把 18dp 裁切平移烘焙进形状与渐变坐标，避免渐变受平台 group 变换实现差异影响。`--check` 会采样前景轮廓（直线、二次/三次贝塞尔与圆弧）并校验单字布局契约：前景只含字形；外框中心距 (54, 54) ≤ 0.5；采样点距中心 ≤ 32.5；外框高度 44–51（占 72dp 视野 61%–71%）。

市场 PNG 从同一 SVG 导出（512×512，透明圆角），需要 `rsvg-convert`（librsvg）：

```sh
rsvg-convert -w 512 -h 512 -o marketplace/ic_launcher.png artwork/icon.svg
# 或
node scripts/render-icon.cjs
```

下载页用的 `icon.svg` 由 `deploy/publish-aliyun.sh` 直接上传，无需单独导出。

## 字形来源

「笺」字与字标轮廓取自 Ma Shan Zheng（© 2018 The Ma Shan Zheng Project Authors，SIL Open Font License 1.1），转换为矢量路径或子集字体后使用，不含完整字体文件。许可全文见 [OFL-MaShanZheng.txt](OFL-MaShanZheng.txt)。

9.0 方案对比（8.0 现状、底行横印备选、单字 0.80 / 0.84 / 0.88）见 [docs/design/proposals/icon-concepts.png](../docs/design/proposals/icon-concepts.png)。
