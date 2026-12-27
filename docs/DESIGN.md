# 素笺 · 设计系统

素笺用 Android Views 实现，视觉与组件以 **Material 3 Expressive**（MDC `material:1.14.0`）为核心。1.14.0 是 Material Views 的最后一个稳定版，官方后续转向 Compose；模块需要保持 Xposed 侧的轻量与可注入，因此继续使用 Views，同时吸收 [shadcn/ui v4](https://ui.shadcn.com/docs/changelog/2026-03-cli-v4) 的语义令牌与克制密度，以及 [HeroUI v3](https://heroui.com/en/docs/react/releases/v3-0-0) 的 1px 描边、软表面与显式状态。流程与无障碍按 [Apple HIG](https://developer.apple.com/design/human-interface-guidelines/)、[WCAG 2.2](https://www.w3.org/TR/WCAG22/) 核对。

## 设计方向

定位是「纸页仪表盘」：打开即看见模块是否生效、分享长图底部长什么样、导出与更新，常见情况下整页落在一屏内。视觉记忆点是纸色底、无阴影的 1dp 细描边卡片、M3E 形状徽记，以及一枚反色药丸的连通分段选择器。

三个方向做过同尺寸（360dp CSS 宽）原型实测：

| 方案 | 结构 | 内容高度 | 结论 |
| --- | --- | --- | --- |
| A · Segmented Stack | 保留分组列表，只压缩间距与三选一 | 768.5dp | 控件仍占纵向空间，导出与更新需要滚动才看得到 |
| B · Paper Ledger | 紧凑页头 + 2 列状态瓦片 + 连通三选一 + 导出/更新卡片 | 667dp | 信息密度最高，主任务一屏完成；选中方案 |
| C · Expressive Stage | 大块主题色 Hero 包住预览与状态 | 735dp | 品牌感强，但 Hero 挤占操作空间，告警态缺少位置 |

最终实现取 B 的骨架，补入 C 的品牌徽记与页头状态胶囊。原型见 [方案 A](design/proposals/a.png) · [方案 B](design/proposals/b.png) · [方案 C](design/proposals/c.png)。最终界面：[浅色](design/screens/light.png)、[深色](design/screens/dark.png)、[自定义](design/screens/light-custom.png)、[更新](design/screens/update.png)、[更新失败](design/screens/update-failed.png)。

## 页面结构

| 区域 | 组件与行为 |
| --- | --- |
| 页头 | 36dp 品牌徽记（与启动图标同形）、素笺标题/副标题；右侧状态胶囊汇总「已生效 / 待处理 / 未安装」 |
| 状态 | 每个已安装应用一枚 2 列瓦片：M3E `Cookie9`（正常）或 `Sunny`（异常/旧版/待授权）徽记，短状态一行；点按重查，缺作用域点按即申请。上一次结果缓存在本地，首屏先画缓存再静默刷新，不闪加载圈 |
| 分享长图底部 | 预览纸页 → M3E 连通按钮组（`MaterialButtonToggleGroup` + `ChoiceButton`，选中项以反色面与整圆形状回应）→ 一句结果说明；自定义时在同一卡片内展开圆角输入框、80 字上限与清空撤销 |
| 导出 | 紧凑卡片：标题、范围说明、隐私提示；每个已安装应用一行「导出 + 选范围」；备份入口与进度/取消内嵌；没有安装应用时整块隐藏 |
| 更新 | 默认只有版本行与自动检查开关；有新版本时才出现顶部强调卡。版本检查、更新说明、系统安装确认都在卡片内完成 |

「此刻没用的不出现」：未生效说明只在异常时出现；更新卡只在有新版时出现；导出按钮只列已安装应用；自定义输入只在自定义模式出现；来源说明压成一行放在更新卡下。

## 令牌

| 系统 | 来源 | 规则 |
| --- | --- | --- |
| 色彩 | `res/values*/colors.xml`、`AppTheme`；Android 12+ 动态色覆盖 | 页面 `surfaceContainer`，卡片 `surfaceBright`，纸页 `surfaceContainerHigh`；卡片一律细描边 `outlineVariant`，不使用海拔阴影；成功/就绪用 `primaryContainer`，提醒/授权用 `tertiaryContainer`，错误用 `errorContainer`；`surfaceInverse` 给 M3E 连通按钮的选中态提供 4.5:1 以上对比 |
| 字体 | M3E typescale + `Text.Sujian.*` | 品牌字 `TitleLargeEmphasized`，分组标题 `TitleSmallEmphasized` + primary，卡片标题 `TitleMediumEmphasized`，标签 `TitleSmallEmphasized`，正文 `BodyMedium`，说明 `BodySmall`，元信息 `LabelSmall`；全部随系统字号缩放 |
| 形状 | `Shape.Sujian.*` 取自 M3 圆角刻度 | 页面卡片 LargeIncreased 20dp，状态瓦片/纸页 Large 16dp，提示与品牌徽记 Medium 12dp，状态胶囊 Full；分段选择器使用 MDC 的 M3E inner-corner 状态表 |
| 间距与尺寸 | `res/values/dimens.xml` | 页边 12dp、卡片内边距 10dp、4/8/12/16/24dp 刻度；可操作元素不小于 48dp；正文最大宽度 680dp |
| 动效 | `MaterialStyle.animate` + MDC 组件 | 只对发生变化的卡片做弹簧过渡（`motionSpringDefaultSpatial` / `Effects`），不整页重排；连通按钮的形状/尺寸变化、开关、涟漪与加载由组件自身完成；系统关闭动画时全部静止；模式切换与自动更新开关带轻触觉反馈 |
| 图标 | `artwork/icon*.svg` → `scripts/generate-icons.py` | 自适应彩色、主题单色与市场 PNG 同形；界面内小图标统一 24dp 线性 |

## 交互与无障碍

- 选择即时保存，无保存按钮、无离开确认；清空水印文字后可在一段短暂的 Snackbar 里撤销。
- 三个选项是单选组：`ChoiceButton` 以单选按钮语义、选中状态和「第几项、共几项」向读屏播报，组本身报告单选集合；自动更新行报告为开关。
- 预览合并成一个摘要节点，示例正文不逐行朗读；状态与导出/更新结果通过实时区域播报。
- 状态除颜色外还以徽记形状、图标和文字区分；所有正文与背景对比度不低于 4.5:1。
- 320dp 宽、两倍字号下：连通按钮组改为纵向堆叠，所有文字换行而不截断，目标尺寸保持 48dp。
- 选择页沿用同一套纸页令牌：圆角搜索框、细描边选中行、固定底栏；已选/可选数量与全选状态由屏幕阅读器完整朗读。

## 更新链路

更新优先请求国内镜像 `https://120.26.241.127/note-watermark/latest.json`；镜像不可用时回退 LSPosed 模块仓库页面，再回退 GitHub API。清单带版本号、APK 大小与 SHA-256；下载支持 HTTP Range 续传，安装前校验包名、版本、签名证书与摘要，再交给系统安装器。发布页 `https://120.26.241.127/note-watermark/` 是同一镜像上的静态下载页。

## 验证

```sh
python scripts/generate-icons.py --check
./build.sh
bash tests/build.sh
bash tests/tiptap.sh
bash tests/run.sh          # 设备设计/行为检查 + 截图
bash tests/bench.sh        # 性能测量
```

`tests/run.sh` 当前 836 项检查：模式持久化与冷启动回读、单选语义、深浅色、失败/进行中的导出与更新、320dp 两倍字号、48dp 目标、全部颜色角色的 WCAG AA 对比度，以及更新清单（国内镜像 / 市场页 / GitHub）解析、签名与摘要字段。静态配色对比度按 `colors.xml` 计算，最低 5.5:1。性能数据见 [performance.md](performance.md)。
