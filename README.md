<p align="center">
  <img src="common/src/main/resources/assets/basalt-client/logo.png" alt="Basalt Client 玄武岩标志" width="148" height="148">
</p>

<h1 align="center">Basalt Client</h1>

<p align="center">
  玄武岩客户端 · Minecraft Java Edition 多加载器辅助模组
  <br>
  集中管理模块、HUD 与主题，支持 Fabric、NeoForge 和 Forge。
</p>

<p align="center">
  <a href="https://github.com/kurohanekaoruko/BasaltClient"><img src="https://img.shields.io/badge/GitHub-BasaltClient-24292f?style=flat-square&logo=github" alt="GitHub repository"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-7356bf?style=flat-square" alt="GPL-3.0 license"></a>
  <img src="https://img.shields.io/badge/Minecraft-1.21.1%20%7C%201.20.1-4e9561?style=flat-square" alt="Minecraft 1.21.1 / 1.20.1">
  <img src="https://img.shields.io/badge/version-0.8.1-606f91?style=flat-square" alt="Version 0.8.1">
</p>

<p align="center">
  <a href="#features">功能特性</a> ·
  <a href="#support">支持版本</a> ·
  <a href="#install">安装与操作</a> ·
  <a href="#build">构建</a> ·
  <a href="#credits">许可与致谢</a>
</p>

<p align="center">
  <img src="docs/images/module-panel.webp" alt="Basalt Client 中文模块面板：六分类并排显示，支持搜索、分组设置和快捷键绑定" width="960">
</p>

<a id="features"></a>

## 功能特性

- **一览六类模块**：战斗、移动、渲染、玩家、世界与杂项并排显示，各分类可独立滚动。
- **搜索与快捷操作**：按名称或描述搜索；左键开关、右键设置、中键绑定，已绑定按键直接显示在列表中。
- **分组设置**：相似功能汇总到总模块，同时保留子功能各自的参数和按键。
- **随窗口调整的界面**：独立于 Minecraft GUI 缩放，支持从标题页打开。
- **主题与 HUD 编辑器**：调整界面外观、语言、HUD 元素位置和模块列表尺寸。
- **双语与本地工具**：提供中文和英文界面、本地 AI 工作台；Fabric 另支持实验性多账号会话。

<a id="support"></a>

## 支持版本

| 加载器 | Minecraft | Java | 依赖 |
|:--|:--:|:--:|:--|
| Fabric | 1.21.1 | 21+ | Fabric Loader 0.16.14+、Fabric API |
| NeoForge | 1.21.1 | 21+ | NeoForge 21.1.x |
| Forge | 1.20.1 | 17+ | Forge 47.3.0+ |

<a id="install"></a>

## 安装与操作

下载或构建与 Minecraft 版本及加载器匹配的 JAR，将它放进游戏实例的 `mods` 文件夹。Fabric 还需要安装对应版本的 Fabric API。首次启动后，从标题页选择 **Basalt 面板**，或进入游戏后按 `Right Shift` 打开。

| 操作 | 功能 |
|:--|:--|
| 左键 / 右键 / 中键 | 开关 / 设置 / 绑定模块 |
| 滚轮 / `Shift` + 滚轮 | 浏览当前分类 / 横向浏览分类 |
| `.help` · `.panic` | 查看命令 / 关闭所有模块 |
| `.hud` · `.theme` | 打开 HUD 编辑器 / 主题设置 |

主题、HUD 与预设可直接从面板顶部管理；配置自动保存在游戏目录的 `basalt/` 文件夹。

<a id="build"></a>

## 从源码构建

构建需要 JDK 21。Forge 1.20.1 模组需 Java 17 运行；Gradle 构建本身仍使用 JDK 21。

```bash
./gradlew build
```

Windows PowerShell 使用 `.\gradlew.bat build`。构建产物位于各加载器的 `build/libs/` 目录。启动开发客户端：

```bash
./gradlew :fabric:runClient
./gradlew :neoforge:runClient
./gradlew :forge:runClient
```

<a id="credits"></a>

## 许可与致谢

项目采用 [GPL-3.0](LICENSE) 许可。内置 Noto Sans SC 字体依据 [SIL Open Font License](common/src/main/resources/META-INF/licenses/NotoSansSC-OFL.txt) 发布。

- 模块功能的交互设计参考 [Tweakeroo](https://github.com/maruohon/tweakeroo)。
- Fabric 多账号会话设计参考 [Tandem](https://github.com/releaseofliability/tandem)。

<p align="center"><sub>Basalt Client · 为 Minecraft Java Edition 打造</sub></p>
