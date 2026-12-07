# Azahar Fold 3DS

**专为折叠屏（首发适配三星 Galaxy Z Fold7）打造的一体化 3DS 掌机模拟器与仿真前端。**

An integrated Nintendo 3DS emulator & console-style frontend built for foldable Android devices (starting with **Samsung Galaxy Z Fold7**), combining:

- **骁龙/Adreno 性能底座**：基于 [rfandango/azahar-rf](https://github.com/rfandango/azahar-rf) (`experimental`)，完整保留 Adreno Vulkan 管线优化、下屏独立分辨率、超采样与 Turnip 驱动安全探测机制。
- **官方系统文件与全格式兼容**：定向移植自 [AzaharPlus/AzaharPlus](https://github.com/AzaharPlus/AzaharPlus)，支持内置官方 3DS 系统文件一键下载（无需实体 3DS 导机）、`.3ds` / `.z3ds` / `.cci` / `.zcci` / `.cia` / `.zcia` 全格式直读与解密，以及将游戏目录作品直接挂载到真实 3DS HOME 主菜单。
- **Z Fold7 专属仿真 3DS 外壳遮罩与双段微动触感**：默认适配 Z Fold7 竖屏展开（1968×2184）与横屏悬停翻盖（2184×1968，支持 Jetpack WindowManager 折痕对齐），内置 **New 3DS 珍珠白 / 金属黑 / 超任 SFC 灰 / 薄荷白** 4 套配色、上方极简 L/R 触控热区、按键物理按压下沉与十字键 3D 倾斜动效、X 轴线性马达双段锅仔片触感。
- **一体化 3DS 双屏系统前端**：启动即进入 3DS 仿真外壳 + 双屏桌面，上屏显示状态栏与动态悬浮 3D Banner，下屏提供可缩放横向 3DS 图标网格，内置游戏图标、Azahar RF 设置、官方系统文件下载、GPU 驱动管理、真实 3DS 主菜单 / 原生系统应用入口，并支持一键开启「开机直进真实 3DS 原生主菜单」。

---

## 开发路线 / Roadmap

- [x] **阶段 1（v0.1 底座合流）**：基于 `azahar-rf` 建立独立共存包名（`io.github.sansy02.azahar.fold3ds`），移植 `AzaharPlus` 官方系统文件下载（NUS）、加密 ROM 解密与全格式主菜单挂载，打通 GitHub Actions `arm64-v8a` 云端自动编译。
- [x] **阶段 2（v0.2 仿真机身遮罩）**：Z Fold7 竖屏 1968×2184 / 横屏翻盖 2184×1968 仿真遮罩、4 套 New 3DS 配色（默认珍珠白）、上方极简 L/R、动态按压视觉反馈与 X 轴线性马达双段触感。
- [x] **阶段 3（v0.2 一体化 3DS 前端）**：原生双屏 3DS 桌面前端（SMDH 图标网格 + 动态上屏 Banner + 内置 Azahar RF 设置与真 3DS 系统应用入口 + HOME 键快捷菜单 + 开机直进真主菜单开关）。
- [ ] **阶段 4（v0.3 体验打磨）**：3DS 系统交互音效、自定义主题壁纸与更多折叠屏设备实机精调。

---

## 致谢与协议 / Credits & License

本项目基于 [Azahar Emulator](https://github.com/azahar-emu/azahar)、[Azahar RF](https://github.com/rfandango/azahar-rf) 与 [AzaharPlus](https://github.com/AzaharPlus/AzaharPlus) 开发，遵循 GPLv3（或更高版本）开源协议，详见 [LICENSE.txt](LICENSE.txt)。

*Azahar Fold 3DS is not affiliated with or endorsed by Nintendo, the Azahar project, Azahar RF, or AzaharPlus.*
