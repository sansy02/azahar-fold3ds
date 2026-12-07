# Azahar Fold 3DS

**专为折叠屏（首发适配三星 Galaxy Z Fold7）打造的一体化 3DS 掌机模拟器与仿真前端。**

An integrated Nintendo 3DS emulator & console-style frontend built for foldable Android devices (starting with **Samsung Galaxy Z Fold7**), combining:

- **骁龙/Adreno 性能底座**：基于 [rfandango/azahar-rf](https://github.com/rfandango/azahar-rf) (`experimental`)，完整保留 Adreno Vulkan 管线优化、下屏独立分辨率、超采样与 Turnip 驱动安全探测机制。
- **官方系统文件与全格式兼容**：定向移植自 [AzaharPlus/AzaharPlus](https://github.com/AzaharPlus/AzaharPlus)，支持内置官方 3DS 系统文件一键下载（无需实体 3DS 导机）、`.3ds` / `.z3ds` / `.cci` / `.zcci` / `.cia` / `.zcia` 全格式直读与解密，以及将游戏目录作品直接挂载到真实 3DS HOME 主菜单。
- **Z Fold7 专属仿真 3DS 外壳遮罩与双段微动触感**：默认适配 Z Fold7 竖屏展开（1968×2184）与横屏悬停翻盖（2184×1968，支持 Jetpack WindowManager 折痕对齐），内置 **New 3DS 珍珠白 / 金属黑 / 超任 SFC 灰 / 薄荷白** 4 套配色、**转轴两侧极简 L/R 触控区**、机身底部 **「功能」/「HOME」/「卡带」** 快捷中控键、按键物理按压下沉与十字键 3D 倾斜动效、X 轴线性马达双段锅仔片触感。
- **真实中文 3DS 原生主菜单 × DDScitra 风格融合体验（默认 4× 高清）**：打开 App 自动直进真实任天堂 3DS 原生主菜单（优先中国大陆 CHN 简体中文 / 港台 TWN 繁体中文，默认 **4× 内部分辨率**），并内置 1:1 复刻 3DS HOME 菜单视觉（四角青色选中框、空槽网格、顶部功能图标栏、`−/+` 缩放与弧形双底栏）的**下屏原位融合面板**——点机身「功能」/「卡带」/「HOME」仅在 4:3 下屏内部展开，上屏真实 3DS 画面始终保持完整可见，随时切分辨率、插卡/直启游戏、管理目录、装 CIA 与调 Azahar RF 设置。

---

## 开发路线 / Roadmap

- [x] **阶段 1（v0.1 底座合流）**：基于 `azahar-rf` 建立独立共存包名（`io.github.sansy02.azahar.fold3ds`），移植 `AzaharPlus` 官方系统文件下载（NUS）、加密 ROM 解密与全格式主菜单挂载，打通 GitHub Actions `arm64-v8a` 云端自动编译。
- [x] **阶段 2（v0.2 仿真机身遮罩）**：Z Fold7 竖屏 1968×2184 / 横屏翻盖 2184×1968 仿真遮罩、4 套 New 3DS 配色（默认珍珠白）、动态按压视觉反馈与 X 轴线性马达双段触感。
- [x] **阶段 3（v0.3–v0.4 DDScitra 风格 × 真实中文 3DS 原生主菜单融合）**：开机自动直进真实中文 3DS 原生主菜单（默认 4× 高清，优先 CHN 简体中文）、L/R 移至转轴位置、1:1 3DS HOME 菜单外观与下屏原位融合面板（不遮挡上屏，原生实体按键可直接导航）。
- [ ] **阶段 4（v0.5 体验打磨）**：3DS 系统交互音效、自定义主题壁纸与更多折叠屏设备实机精调。

---

## 致谢与协议 / Credits & License

本项目基于 [Azahar Emulator](https://github.com/azahar-emu/azahar)、[Azahar RF](https://github.com/rfandango/azahar-rf) 与 [AzaharPlus](https://github.com/AzaharPlus/AzaharPlus) 开发，遵循 GPLv3（或更高版本）开源协议，详见 [LICENSE.txt](LICENSE.txt)。

*Azahar Fold 3DS is not affiliated with or endorsed by Nintendo, the Azahar project, Azahar RF, or AzaharPlus.*
