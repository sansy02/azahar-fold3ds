# Azahar Fold 3DS

**专为折叠屏（首发适配三星 Galaxy Z Fold7）打造的一体化 3DS 掌机模拟器与单一中文原生风格系统前端。**

An integrated Nintendo 3DS emulator & unified native-style 3DS OS frontend built for foldable Android devices (starting with **Samsung Galaxy Z Fold7**), combining:

- **骁龙/Adreno 性能底座**：基于 [rfandango/azahar-rf](https://github.com/rfandango/azahar-rf) (`experimental`)，完整保留 Adreno Vulkan 管线优化、下屏独立分辨率、超采样与 Turnip 驱动安全探测机制。
- **官方系统文件与全格式兼容**：定向移植自 [AzaharPlus/AzaharPlus](https://github.com/AzaharPlus/AzaharPlus)，支持内置官方 3DS 系统文件下载（默认中国大陆 CHN 简体中文）、`.3ds` / `.z3ds` / `.cci` / `.zcci` / `.cia` / `.zcia` 全格式直读与解密。
- **Z Fold7 专属仿真 3DS 外壳遮罩与双段微动触感**：默认适配 Z Fold7 竖屏展开（1968×2184）与横屏悬停翻盖（2184×1968，支持 Jetpack WindowManager 折痕对齐），内置 **New 3DS 珍珠白 / 金属黑 / 超任 SFC 灰 / 薄荷白** 4 套配色、**转轴两侧极简 L/R 触控区**、居中单颗 **HOME** 实体药丸键、按键物理按压下沉与十字键 3D 倾斜动效、X 轴线性马达双段锅仔片触感。
- **单一统一、零冗余的中文 3DS 原生风格系统（默认 4× 高清）**：彻底移除双桌面套娃与开机自动跳转原生固件导致的闪退路径。打开 App 即可直接进入无限趋近真实任天堂 3DS 原生 HOME 菜单的单一中文双屏系统：
  - **上屏动态视效**：3DS 光晕点阵与柔和漂浮光环背景、4 格迷你电池/时钟/软件计数状态栏、3D 悬停旋转软件图标与底部椭圆形投影。
  - **下屏 1:1 3DS 网格**：精细点阵磨砂底板、顶部 5 颗快捷功能气泡（游戏目录 / 安装 CIA / 官方中文系统 / GPU 驱动 / RF 设置）+ `−/+` 1~4 排图标缩放、悬停软件标题气泡、四角青色选中光标、空槽占位格与弧形双底栏（`选项` 支持单游戏 1×~6× 分辨率快捷切换、`打开` 一键启动）。
  - **极简游戏内 HOME 暂停菜单**：游玩中按底部居中 **HOME** 键，仅在 4:3 下屏展开简洁的 3×2 3DS 快捷面板（实时 1×~6× 分辨率步进、即时存/读档、外壳触感、超分超采样、RF 设置、更多功能），随时继续游玩或一键关闭软件返回 3DS 主菜单。

---

## 开发路线 / Roadmap

- [x] **阶段 1（v0.1 底座合流）**：基于 `azahar-rf` 建立独立共存包名（`io.github.sansy02.azahar.fold3ds`），移植 `AzaharPlus` 官方系统文件下载（NUS）、加密 ROM 解密与全格式支持，打通 GitHub Actions `arm64-v8a` 云端自动编译。
- [x] **阶段 2（v0.2 仿真机身遮罩）**：Z Fold7 竖屏 1968×2184 / 横屏翻盖 2184×1968 仿真遮罩、4 套 New 3DS 配色（默认珍珠白）、动态按压视觉反馈与 X 轴线性马达双段触感。
- [x] **阶段 3（v0.5 单一统一中文 3DS 原生风格系统重构）**：根治开机自启原生固件闪退问题，彻底清除冗余双桌面与多弹窗，重构为单一统一、1:1 贴近原生 3DS HOME 菜单的中文双屏系统（默认 4× 分辨率、转轴 L/R、1~4 排缩放、单游戏快捷分辨率与极简下屏 HOME 暂停菜单）。
- [x] **阶段 4（v0.6 真 3DS 灵魂体验打磨与通用折叠屏底座）**：内置零版权纯程序合成的 **3DS 原生交互音效**（光标/启动/缩放/HOME/星标）、**主菜单主题配色 + 自定义相册壁纸**、**常用游戏星标置顶 + 最近游玩排序 + 快捷搜索**、**外接蓝牙/USB 手柄自动隐藏虚拟键（纯净双屏最大化模式）**，以及 **`DisplayCutout` 挖孔安全避让 + 悬停 Flex Mode / 竖折 Flip 横折自动对齐 + 转轴/L·R 上下位置微调**。
- [x] **阶段 5（v0.7 1:1 原生 3DS HOME 系统引擎与全套动效）**：彻底舍弃旧版模拟固件主菜单入口（保留 NUS 下载的全部原版 3DS 系统软件直排桌面），完整实现 **1~6 排全档位缩放（含文件夹独立缩放）**、**最多 60 个文件夹（首字封面 + 贴徽章 + 自由移动收入/移出）**、**新软件拆礼物盒动效**、**麦克风吹气/点击物理旋转上屏 3D 图标 + 风丝粒子**、**硬件计步器与原生 `SystemSaveGame` 游戏币双向同步（100 步 = 1 币）**、**全部 6 套官方免费基础主题 + 最多 10 套收藏随机轮换**、**保存/读取最多 8 套完整桌面布局**、**游戏币解锁装饰徽章**，以及 **`Y + 方向键 上/下/右` 原生主菜单截屏存相册 + `B` 键一键回首位**。
- [x] **阶段 6（v0.8 顶部 5 大原生常驻多任务小程序 + 5 宫格本体设置中心）**：1:1 还原 3DS 顶部 5 枚亮面多任务气泡（主桌面与游戏内 HOME 暂停菜单均可用）：**16 页游戏笔记画板**（暂停游戏自动 `PixelCopy` 抓取上/下屏对照 + 3 色画笔/橡皮/撤销/绑定截图/导出相册）、**好友列表与联机大厅**（我的 3DS 好友名片 + 12 位好友码 + 接入真实 `NetPlayManager` 联机房间）、**通知中心**（带 SpotPass 青绿色未读呼吸光点）、**内置互联网浏览器**（真实 WebView + 书签 + 1:1 复刻 New 3DS 马里奥 6 拍节奏书签打砖块彩蛋）、**回忆记录簿**（7/30 天步数与游玩时长柱状图 + 软件图书馆排行与星级评分），并打造 3DS 原生 **5 宫格本体设置中心**（直读写 `SystemSaveGame` 个人资料/语言/声道/MAC/Console ID，并整合全部数据管理与 Azahar RF 设置）。
- [x] **阶段 7（v0.9 快捷相机/QR 扫码 & 任天堂 3DS 声音）**：桌面 **`L + R` 同按秒开 3DS 相机**（Camera2 前后双摄、6 种创意滤镜与拍立得/星光相框、实时手绘涂鸦与贴纸存相册、离线 ZXing 摄像头/相册 QR 扫码直开内置浏览器或添加好友）与 **3DS 声音增强小工具**（互动眨眼张嘴小绿鸟鹦鹉 + 星海/声环/极光 4 套视觉、4 键实时打击乐、10 槽 6 滤镜实时变声录音机与本地音频变调变速播放）。
- [ ] **阶段 8（v1.0.0 全机最终打磨）**：Z Fold7 实机终极细节微调、动画润色与正式版发布。

---

## 致谢与协议 / Credits & License

本项目基于 [Azahar Emulator](https://github.com/azahar-emu/azahar)、[Azahar RF](https://github.com/rfandango/azahar-rf) 与 [AzaharPlus](https://github.com/AzaharPlus/AzaharPlus) 开发，遵循 GPLv3（或更高版本）开源协议，详见 [LICENSE.txt](LICENSE.txt)。

*Azahar Fold 3DS is not affiliated with or endorsed by Nintendo, the Azahar project, Azahar RF, or AzaharPlus.*
