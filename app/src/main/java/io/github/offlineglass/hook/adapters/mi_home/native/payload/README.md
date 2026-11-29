# 桌面模块内置载荷

本目录保存 APK `assets/mi_home_bridge` 的构建输入。模块管理器提取并校验载荷，
由 `HomeRootHost` 处理当前桌面进程、开关和配置；不依赖电脑启动渲染。
Java Xposed 不能附加到此 `hasCode=false`、原生 Flutter 桌面进程，因此需要 Root。

所有加载器只接受 `com.miui.home` 的 PID、固定命令和各自固定的 Root 库路径。
管理器拒绝覆盖同名而内容不同的库。修改实现时必须使用新的不可变文件名，
不能覆盖桌面进程已经映射的 `.so`。

当前源文件职责：

| 文件 | 职责 |
| --- | --- |
| scaffold_bridge_v3 / scaffold_v3 | 原生 Dock 背景 widget 生产 |
| semantics_provider / semantics_hooks | 原生语义所有者和更新 |
| search_owner_v2 / search_copies | 搜索胶囊滤镜所有权 |
| folder_interactions_v4 | 原生文件夹来源、锚点、交互语义 |
| dock_layout_v3 | 原生 Dock 布局、图标位置和命中几何 |
| kyant_bridge_v50 / kyant_hook_v50 | GPU 背景、Kyant 光学、原生轮廓、离屏交互材质 |
| menu_scene_background_v2 | 长按场景专用参数与实际背景模糊控件读数 |
| cold_code_guard_settings_v3 | 防止原生冷代码回收覆盖已拥有的补丁页 |

`scene_menu_background.generated.h` 由上级 `resolve_scene_menu_background.py`
从稳定语义元数据、唯一参数写入及真实调用关系生成。当前场景链为
`BlurViewsSceneAnimator._handleBlurSignal -> BlurLayerParams.getShortcutShowParams`
以及 `LauncherBlurGetxController.setTo / _onProgressUpdate -> blurRadius=`。
滑块只改变新建的长按参数首个 double，原生场景保留动画、密度换算和其他参数。
旧 `BlurUtilities._setBlur` window-blur 路径已经被运行记录排除，不作为当前消费者。

`paged_semantic_contract.h` 保持原有公开 POD 和 legacy node prefix 的 ABI。
新增横向分页滚动元数据独立存放；仅有横向滚动动作、有效范围、多个同尺寸整页
子节点及唯一整页平移的容器会修正页偏移。正常绘制与交互读取同一模型。
`folder_interactions_v4` 在 native stream callback 处理增量更新，不逐帧扫描视图。
`provider_refresh.generated.h` 只描述模块自己已验证的旧 provider；刷新走其原生
Shell task runner，不调用 Dart 入口，不重启桌面或手机。

构建使用 NDK r30、AArch64 Android API 35，SO 使用
`-shared -fPIC -O2 -Wl,-z,max-page-size=16384 -llog -ldl -lm`；加载器使用
`-O2 -ldl`。编译器包含本目录；同名前缀 `.cpp` 和 `.S` 一起链接。
`source-manifest.json` 是本次冻结的源输入散列；资产清单记录实际内置二进制散列。
生成头属于经过核验的当前输入执行句柄，不是未来版本通过证明。

设备验证、失败候选和恢复过程见工作区
`analysis/miui-home/801028602-20261107/implementation/HANDOFF.md`。
