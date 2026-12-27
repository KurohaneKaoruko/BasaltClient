<p align="center">
  <img src="core/common/src/main/resources/assets/basalt-client/logo.png" alt="Basalt Client 玄武岩标志" width="148" height="148">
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
  <img src="https://img.shields.io/badge/version-0.9.0-606f91?style=flat-square" alt="Version 0.9.0">
</p>

<p align="center">
  <a href="#features">功能特性</a> ·
  <a href="#support">支持版本</a> ·
  <a href="#install">安装与操作</a> ·
  <a href="#build">构建</a> ·
  <a href="docs/repository.md">仓库与附属开发</a> ·
  <a href="#credits">许可与致谢</a>
</p>

<p align="center">
  <img src="docs/images/module-panel.webp" alt="Basalt Client 中文模块面板：六分类并排显示，支持搜索、分组设置和快捷键绑定" width="960">
</p>

<a id="features"></a>

## 功能特性

- **模块分页与附属分区**：保留战斗、移动、渲染、玩家、世界与杂项六分类；按可用宽度整列分页，各分类独立滚动，附属有自己的分区。
- **搜索与快捷操作**：按名称或描述搜索；左键开关、右键设置、中键绑定，已绑定按键直接显示在列表中。
- **分组设置**：相似功能汇总到总模块，同时保留子功能各自的参数和按键。
- **随窗口调整的界面**：独立于 Minecraft GUI 缩放，支持从标题页打开。
- **主题与 HUD 编辑器**：调整界面外观、语言、HUD 元素位置和模块列表尺寸。
- **双语与 AI 工作台**：提供中文和英文界面，GUI 内管理 AI 操控、独立玩家会话、模型和读取范围；每个会话分别维护任务、模型选择、本机汇报与公开聊天开关。
- **世界下载**：在杂项中持续保存已接收的服务器区块、模组数据和玩家状态，支持可配置更新间隔及单人存档；[使用说明](docs/world-download.md)。
- **单人无敌模式**　在「杂项」中右键设置当前生命、生命上限、完全免伤、无限图腾和攻击倍率。仅对未开放局域网的单人房主生效。[配置说明](docs/module-panel.md#单人无敌模式)
- **AI 玩家与多账号**　在「账户」手动切换游戏账号，在「AI 玩家 → 玩家会话」添加和连接后台账号。连接期间可以继续玩，多个 AI 会话可同时行动。单人角色拥有独立背包与存档。[使用说明](docs/ai-player.md)
- **本地 AI 脚本** 支持搜矿存储、拾取、巡查、防守、收获补种、空地播种和定点守候。任务由左上角选中的账号执行，无需模型或 API Key。[脚本目录](docs/ai-scripts.md)
- **长期任务记忆** 按服务商上报的输入 Token 数、上下文字符数或模型规划轮数压缩历史，分别保存目标、指导、持久记忆和任务清单。重启后手动继续，重新观察世界后规划。
- **矿物透视**支持在原版、Sodium 和 Embeddium 下隐藏地形，保留矿石的模型和纹理。可以单独显示熔岩、水或基岩，也可手动选择方框与填充。[模块面板与矿透说明](docs/module-panel.md)
- **群峦传说附属** 提供自动打铁、削制助手，并在 [AI 脚本目录](docs/ai-scripts.md) 中增加自动磨矿、坩埚冶炼和自动灌模。支持 Forge 1.20.1 和 NeoForge 1.21.1。[安装与使用](addons/tfc/README.md)

<a id="support"></a>

## 支持版本

| 加载器 | Minecraft | Java | 依赖 |
|:--|:--:|:--:|:--|
| Fabric | 1.21.1 | 21+ | Fabric Loader 0.16.14+、Fabric API |
| Fabric | 1.20.1 | 17+ | Fabric Loader 0.14.21+、Fabric API 0.92.2+ |
| NeoForge | 1.21.1 | 21+ | NeoForge 21.1.x |
| Forge | 1.20.1 | 17+ | Forge 47.3.0+ |

<a id="install"></a>

## 安装与操作

下载或构建与 Minecraft 版本及加载器匹配的 JAR，将它放进游戏实例的 `mods` 文件夹。Fabric 还需要安装对应 Minecraft 版本的 Fabric API。首次启动后，从标题页选择 **Basalt 面板**，或进入游戏后按 `Right Shift` 打开。

| 操作 | 功能 |
|:--|:--|
| 左键 / 右键 / 中键 | 开关 / 设置 / 绑定模块 |
| 滚轮 | 浏览指针所在分类 |
| 底部左右箭头 / `←` `→` / `Shift` + 滚轮 | 按整列翻页；编辑搜索文字时方向键仍用于移动光标 |
| `.help` · `.panic` | 查看命令 / 关闭所有模块 |
| `.hud` · `.theme` | 打开 HUD 编辑器 / 主题设置 |
| `.ai [control\|player]` | 打开游戏内 AI 工作台，选择 AI 操控或独立 AI 玩家 |

主题、HUD 与预设可直接从面板顶部管理；配置自动保存在游戏目录的 `basalt/` 文件夹。

<a id="build"></a>

## 从源码构建

构建需要 JDK 21。Forge 1.20.1 模组需 Java 17 运行；Gradle 构建本身仍使用 JDK 21。

```bash
./gradlew :core:build
```

Windows PowerShell 使用 `.\gradlew.bat :core:build`。本体产物位于 `core/<加载器>/build/libs/`；JAR 文件名、模组 ID 和游戏配置目录保持不变。原有 `:fabric:build` 等命令仍然可用。启动开发客户端：

```bash
./gradlew :fabric:runClient
./gradlew :fabric1201:runClient
./gradlew :neoforge:runClient
./gradlew :forge:runClient
```

仓库同时管理本体与独立附属，二者不会合并打包：

```bash
./gradlew :core:build                    # 只构建本体的四个目标
./gradlew :addons:build                  # 构建所有附属及其所需的本体依赖
./gradlew :addons:example:fabric:build   # 只构建示例附属的 Fabric 1.21.1 目标
./gradlew :addons:tfc:build              # 群峦传说附属：Forge 1.20.1 + NeoForge 1.21.1
./gradlew :build                         # 检查并构建整个仓库
```

附属放在 `addons/<名称>/`，各自维护版本并生成单独的 JAR；示例默认不加入本体开发客户端，也不随本体发布。详见[仓库结构](docs/repository.md)和[附属开发说明](addons/README.md)。

<a id="credits"></a>

## 许可与致谢

项目采用 [GPL-3.0](LICENSE) 许可。内置 Noto Sans SC 字体依据 [SIL Open Font License](core/common/src/main/resources/META-INF/licenses/NotoSansSC-OFL.txt) 发布。

- 模块功能的交互设计参考 [Tweakeroo](https://github.com/maruohon/tweakeroo)。
- 多账号会话设计参考 [Tandem](https://github.com/releaseofliability/tandem)。

<p align="center"><sub>Basalt Client · 为 Minecraft Java Edition 打造</sub></p>
