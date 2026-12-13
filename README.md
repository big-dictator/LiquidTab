# LiquidTab

LiquidTab 是一个通过 LSPosed 为 Android 应用添加液态玻璃导航栏的开源模块。你可以调整底栏的位置、尺寸和透明度，让它在浏览时自动收起，或在不同应用中单独设置喜欢的效果。部分应用还支持玻璃顶栏、搜索框、输入框和迷你播放器。

## 3.0.1 有什么新变化

- 首次安装默认使用「液态玻璃（旧版）」。想体验 [Glasmio](https://github.com/NEORUAA/Glasmio)，可在「设置」的材质菜单选择「液态玻璃（glasmio）」。
- 新增 Facebook、Telegram 和小米系统界面、智能助理、手机管家适配。小米桌面和系统界面保留独立材质设置。
- 优化页面返回时的背景刷新与底栏折叠，调整按钮外描边、通知角标和连续圆角。

## 使用方法

1. 在 Android 15 及以上设备上安装 LiquidTab，并在支持现代模块 API 101 的 LSPosed 中启用。
2. 按需选择作用域，重新打开目标应用。升级用户请检查新增的作用域。
3. 在「设置」中切换材质，在「外观与布局」中调整底栏高度与边距。进入「应用」可分别设置各应用支持的功能。

模块离线运行，无需账号或联网权限。应用版本、系统版本和服务端下发的布局会影响具体效果。

## 适配范围

高德地图、哔哩哔哩、系统界面、小米桌面、智能助理、手机管家、哔哩哔哩国际版、美团外卖、美团、米家、小米社区、小米运动健康、小米应用商店、网易云音乐、QQ 音乐、Spotify、Apple Music、Apple Music Classical、小红书、拼多多、淘宝、抖音、红果短剧、TikTok、菜鸟、闲鱼、京东、百度贴吧、YouTube、微博、微信、移动交通大学、知乎、ChatGPT、华为运动健康、X、Instagram、Facebook、Reddit、Quora、Telegram。

本版未包含小米相册和超级小爱。应用列表按设备上的安装情况和系统能力显示。Android 系统框架与小米互联服务是部分系统功能的配套作用域，不单独计为应用。

## 特别致谢

- 感谢[喵鲨](https://www.coolapk.com/u/27290696)开发并开源 [Glasmio](https://github.com/NEORUAA/Glasmio)。新版液态玻璃使用 Glasmio 0.1.6 的材质、控件和交互动画。LiquidTab 在此基础上适配原生应用的背景采样、底色透明度和外侧细描边。
- 感谢 [kyant0 / AndroidLiquidGlass（Backdrop）](https://github.com/Kyant0/AndroidLiquidGlass)。LiquidTab 的折射和部分交互控件参考并改编了该项目的开源实现。

## 从源码构建

使用 Windows、JDK 21、Android SDK Platform 37.1、Build Tools 37、Python 3 和 Android NDK r30。在本地配置 Android SDK 路径，将 `ANDROID_NDK_HOME` 指向 NDK 目录，将 `FLUTTER_SHADER_TOOLS` 指向包含 `impellerc.exe` 和 `shader_lib` 的 Flutter 着色器工具目录。

```powershell
.\gradlew.bat :app:assembleRelease --max-workers=2
```

适配代码位于 `app/src/main/java/io/github/offlineglass/hook/adapters/`，作用域由 `app/xposed-scope.list` 生成。构建会编译小米桌面原生组件，并检查智能助理相关组件。源码不包含签名密钥。

## 许可

LiquidTab 源码采用 [GNU GPL v3](LICENSE)。依赖及开源许可见 [NOTICE.md](NOTICE.md)，应用图标等素材的权利说明见 [THIRD_PARTY_ASSETS.md](THIRD_PARTY_ASSETS.md)。
