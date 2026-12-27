# 素笺 · 设计系统

素笺用 Android Views 实现，视觉与组件以 **Material 3 Expressive**（MDC `material:1.14.0`）为核心。1.14.0 是 Material Views 的最后一个稳定版，官方后续转向 Compose；模块需要保持 Xposed 侧的轻量与可注入，因此继续使用 Views，同时吸收 [shadcn/ui v4](https://ui.shadcn.com/docs/changelog/2026-03-cli-v4) 的语义令牌与克制密度，以及 [HeroUI v3](https://heroui.com/en/docs/react/releases) 的 1px 描边、软表面与显式状态。流程与无障碍按 [Apple HIG](https://developer.apple.com/design/human-interface-guidelines/)、[WCAG 2.2](https://www.w3.org/TR/WCAG22/) 核对。

## 设计方向

定位是「纸页仪表盘 · 金笺落款」：打开即看见模块是否生效、分享长图底部长什么样、导出与更新，常见情况下整页落在一屏内。视觉记忆点由两件事共同建立：

- **金笺落款徽记**：暖金底、墨色宋体「笺」字、一横落款与右下角青玉印。名字、材质与核心动作合成一个符号——去掉别人的水印，留下自己的落款。
- **纸色 + 墨色 + 青玉**：页面、卡片、纸页三级暖色表面，无阴影 1dp 细描边卡片，反色药丸的连通分段选择器，以及只在选中项出现的对勾。

品牌色不随壁纸变化：Android 12+ 的动态取色会把手写「笺」的暖金界面改成系统蓝紫，和图标、下载页、文档脱节。7.0 移除了 `DynamicColors` 覆盖，浅色与深色都固定使用同一套纸墨令牌；动态取色带来的「随壁纸变化」在这里让位于可识别的品牌一致性。

## 图标

图标 6 个方向按 108dp 自适应画布、66dp 安全圆绘制，在 512 / 192 / 96 / 48 / 24dp 与圆角方形、圆形、主题单色遮罩下实测对比，方案与取舍见 [图标方案](design/proposals/icon-concepts.png)。

| 方案 | 概念 | 结论 |
| --- | --- | --- |
| A · 折笺落款 | 叠笺、折角与青玉签名 | 清楚但折角与签名在 24dp 糊在一起 |
| B · 留白卷角 | 卷起的页角露出青玉底 | 动作感强，卷角在圆形遮罩下易被裁掉 |
| C · 纸卡笺印 | 象牙纸卡 + 笺字 + 玉印 | 48dp 精致；24dp 纸卡与字都变得碎 |
| D · 青玉笺印 | 青玉底 + 象牙笺字 | 对比强，但冷色底与暖纸界面有距离 |
| E · 双笺新印 | 双笺 + 青玉页脚签名 | 延续旧稿，记忆点仍偏「文档图标」 |
| **F · 金笺落款** | 金底墨书「笺」+ 落款横 + 青玉印 | **采纳**：字形在 24dp 仍可辨，暖金与青玉恰好是界面主色；印章与横线让「落款」主题一眼可读 |

落地细节：

- `artwork/icon.svg`（彩色）与 `artwork/icon-monochrome.svg`（主题单色）是唯一源稿，`scripts/generate-icons.py` 生成自适应前后景、Android 13+ 单色层、旧式圆角图标、**页头徽记 `drawable/ic_brand_mark.xml`** 与 `--check` 一致性校验；字形取自 Noto Serif CJK SC Black 的「笺」轮廓并转成路径。
- 页头徽记使用与启动图标相同的 72dp 可见裁切，54dp 方形（两倍字号时为 64dp）；图形自带圆角裁切，不依赖运行时阴影或轮廓生成。
- 页头字标改用宋体（`Text.Sujian.Wordmark`，27sp / bold / 0.03em），与徽记的墨书字形连成一体；正文继续使用系统无衬线。
- 市场 PNG、下载页 `icon.svg`、favicon 与页头使用同一份图形。

## 页面方案对比

在 409×887dp 同尺寸原型上对比过三个主页面方向，见 [主页面三方案](design/proposals/screen-options.png)：

| 方案 | 结构 | 实测高度 | 结论 |
| --- | --- | --- | --- |
| A · 纸页仪表盘 | 54dp 徽记 + 宋体字标 + 两枚状态瓦片 + 预览/连通三选一 + 导出卡 + 更新卡 | 原型 827dp → 实机 **797dp** | **采纳**：徽记放大后仍一屏放下，状态、恢复、导出层级清楚，所有目标 ≥ 48dp |
| B · 金箔 Hero | 金色 Hero 卡包住徽记、状态与预览；选择器另起一张卡 | 840dp | 品牌感强，但预览与选择器被拆成两处，小屏挤出更新区，重复占用纵向空间 |
| C · 墨签编辑版 | 页头放小状态筹码；导出改为应用行 + 迷你按钮 | 738dp（但状态筹码与导出按钮仅 40dp） | 最紧凑；筹码丢失版本与刷新提示，迷你按钮低于 48dp 触控标准，在 320dp / 两倍字号下不可用 |

最终实现取 A，并把 C 的两点长处吸收进来：选择器选中项用反色药丸（墨色），导出范围按钮收成 48dp 纯图标分裂按钮，标题行右侧放「加密自动跳过」。最终界面：[浅色](design/screens/light.png)、[深色](design/screens/dark.png)、[自定义](design/screens/light-custom.png)、[待处理](design/screens/scope.png)、[更新](design/screens/update.png)、[更新失败](design/screens/update-failed.png)、[选择页](design/screens/picker.png)、[320dp 两倍字号](design/screens/large-text.png)。

## 页面结构

| 区域 | 组件与行为 |
| --- | --- |
| 页头 | 54dp 金笺落款徽记（两倍字号 64dp）、宋体「素笺」字标、副标题；右侧状态胶囊汇总「已生效 / 待处理 / 未安装」，两倍字号窄屏时移到字标下方 |
| 状态 | 每个已安装应用一枚瓦片：M3E `Cookie9`（正常）或 `Sunny`（异常/旧版/待授权）徽记，短状态一行；点按重查，缺作用域点按即申请。上一次结果缓存在本地，首屏先画缓存再静默刷新，不闪加载圈；两倍字号窄屏改为纵向堆叠 |
| 分享长图底部 | 预览纸页 → M3E 连通按钮组（`MaterialButtonToggleGroup` + `ChoiceButton`，选中项以墨色反色面与整圆形状回应，对勾只在选中项出现）→ 一句结果说明；自定义时在同一卡片内展开圆角输入框、80 字上限与清空撤销 |
| 导出 | 紧凑卡片：标题行（「整理为 ZIP」+ 锁图标「加密自动跳过」）、一行范围说明；每个已安装应用一行「导出 + 48dp 滑杆范围按钮」；备份入口与进度/取消内嵌；没有安装应用时整块隐藏 |
| 更新 | 默认只有版本行与自动检查开关；有新版本时才出现顶部强调卡。版本检查时刷新字形持续旋转并显示 M3E loading indicator；更新说明、系统安装确认都在卡片内完成 |
| 选择页 | 同色纸页：圆角搜索框、带描边的卡片行（选中行为 `secondaryContainer` + primary 描边）、固定底栏；已选/可选数量与全选状态实时更新 |

「此刻没用的不出现」：未生效说明只在异常时出现；更新卡只在有新版时出现；导出按钮只列已安装应用；自定义输入只在自定义模式出现；来源说明压成一行。

## 令牌

| 系统 | 来源 | 规则 |
| --- | --- | --- |
| 色彩 | `res/values*/colors.xml`、`AppTheme`；不跟随动态取色 | 页面 `#F3EADB` / `#16120B`，卡片 `surfaceBright` `#FFFBF4` / `#30291F`，纸页 `surfaceContainerHigh` `#EFE4D1` / `#241F17`；卡片一律 1dp 细描边 `outlineVariant`，不使用海拔阴影；成功/就绪用 `primaryContainer` 暖金，提醒/授权用 `tertiaryContainer` 青玉，错误用 `errorContainer`；`surfaceInverse` 给 M3E 连通按钮的选中态提供 11.9:1 / 10.2:1 对比 |
| 字体 | M3E typescale + `Text.Sujian.*` | 字标宋体 27sp bold，分组标题 `TitleSmallEmphasized` + primary，卡片标题 `TitleMediumEmphasized`，标签 `TitleSmallEmphasized`，正文 `BodyMedium`，说明 `BodySmall`，元信息 `LabelSmall`；全部随系统字号缩放 |
| 形状 | `Shape.Sujian.*` 取自 M3 圆角刻度 | 页面卡片 LargeIncreased 20dp，状态瓦片/纸页 Large 16dp，提示 12dp，徽记 Large 16dp，状态胶囊 Full，输入框 16dp；分段选择器使用 MDC 的 M3E inner-corner 状态表 |
| 间距与尺寸 | `res/values/dimens.xml` | 页边 12dp、卡片内边距 10dp、4/8/12/16/24dp 刻度；可操作元素不小于 48dp；正文最大宽度 680dp |
| 动效 | `MaterialStyle.animate` + MDC 组件 | 只对发生变化的卡片做弹簧过渡（`motionSpringDefaultSpatial` / `Effects`），不整页重排；连通按钮的形状变化、对勾切换、开关、涟漪与加载由组件自身完成；检查更新时刷新字形慢转；系统关闭动画时全部静止；模式切换与自动更新开关带轻触觉反馈 |
| 图标 | `artwork/icon*.svg` → `scripts/generate-icons.py` | 自适应彩色、主题单色、页头徽记、旧式图标与市场 PNG 同形；界面内小图标统一 24dp 线性 Material Symbols |
| 语义令牌 | 运行时 `MaterialStyle` | 颜色、尺寸、圆角、状态徽记只在启动时解析一次；状态瓦片、胶囊、错误提示、版本徽记的背景 Drawable 在 `paint()` 一次构建并复用 |

## 性能设计

- **选择页 O(1) 点选**：`PickerSelection` 维护 `selectableTotal / chosen / visibleSelectable / visibleChosen` 四个计数器，行点按只更新整数与选中集合；筛选变化时才遍历可见结果。20,000 条库的行点选摘要从每次 6.4–8.2ms 降到约 0.35µs（约 18,000×）。
- **搜索索引**：`PickerIndex` 预计算小写键；大库（≥256 条）在后台线程预热二元组 + 三元组倒排索引，查询取最稀有候选桶再校验完整子串；索引就绪前自动退化为线性扫描，首帧不卡主线程。20,000 条库：对线性基线约 1,100×，比 6.0.0 的二元组索引（40µs）快约 6×（7µs）；小于 256 条不建索引。
- **渲染缓存**：`renderStatus` 跳过未变化瓦片，背景 Drawable、版本名与选择计数均缓存，20,000 条下状态重绘从 190µs 降到 3µs（约 63×）；`renderExport` 不再每次解析选择偏好。
- 详细方法与同机对照见 [性能实测](performance.md)。

## 交互与无障碍

- 选择即时保存，无保存按钮、无离开确认；清空水印文字后可在一段短暂的 Snackbar 里撤销。
- 三个选项是单选组：`ChoiceButton` 以单选按钮语义、选中状态和「第几项、共几项」向读屏播报，组本身报告单选集合；自动更新行报告为开关；范围按钮带 `tooltipText` 与完整 `contentDescription`。
- 预览合并成一个摘要节点，示例正文不逐行朗读；状态与导出/更新结果通过实时区域播报。
- 状态除颜色外还以徽记形状、图标和文字区分；全部颜色角色在当前纸墨令牌下对比度不低于 5.4:1（见 `tests/run.sh` 的运行时核对）。
- 320dp 宽、两倍字号下：页头徽记放大到 64dp、状态胶囊移到字标下方、状态瓦片改为纵向堆叠、连通按钮组改为纵向堆叠，所有文字换行而不截断，目标尺寸保持 48dp。
- 所有可点区域 ≥ 48dp；选择页沿用同一套纸页令牌与 16dp 圆角卡片行。

## 更新链路

更新优先请求国内镜像 `https://120.26.241.127/note-watermark/latest.json`；镜像不可用时回退 LSPosed 模块仓库页面，再回退 GitHub API。清单带版本号、APK 大小与 SHA-256；下载支持 HTTP Range 续传，安装前校验包名、版本、签名证书与摘要，再交给系统安装器。发布页 `https://120.26.241.127/note-watermark/` 是同一镜像上的静态下载页，使用同一份 `icon.svg` 与纸墨令牌，Caddy 对图标做一天缓存、对清单与页面 no-cache，并沿用全站 zstd/gzip 压缩。

## 验证

```sh
python scripts/generate-icons.py --check
./build.sh
bash tests/build.sh
bash tests/tiptap.sh
bash tests/run.sh          # 设备设计/行为检查 + 截图
bash tests/bench.sh        # 性能测量
```

`tests/run.sh` 当前 807 项检查：模式持久化与冷启动回读、单选语义、对勾与页头徽记尺寸、深浅色、失败/进行中的导出与更新、320dp 两倍字号（状态瓦片与选择器纵向堆叠、无文字截断）、48dp 目标、全部颜色角色的 WCAG AA 对比度，以及更新清单（国内镜像 / 市场页 / GitHub）解析、签名与摘要字段。静态配色对比度按 `colors.xml` 计算，最低 5.4:1。性能数据与同机对照见 [performance.md](performance.md)。
