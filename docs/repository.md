# 仓库结构与构建边界

本仓库同时维护 Basalt Client 本体及依赖本体的客户端附属模组。源码组织与 Gradle 任务路径分开管理，避免目录整理破坏已有单目标构建命令。

```text
Basalt-Client/
├── core/
│   ├── common/              本体共享源码、资源和回归测试
│   ├── fabric/              Fabric 1.21.1
│   ├── fabric1201/          Fabric 1.20.1
│   ├── forge/               Forge 1.20.1
│   ├── neoforge/            NeoForge 1.21.1
│   └── build.gradle         本体聚合任务
├── addons/
│   ├── example/
│   │   ├── common/          附属自己的共享源码
│   │   ├── fabric/
│   │   ├── fabric1201/
│   │   ├── forge/
│   │   ├── neoforge/
│   │   └── build.gradle     附属版本与元数据、聚合任务
│   ├── tfc/                 群峦传说自动打铁附属
│   │   ├── common/          最短路径规划、控制器与共享测试
│   │   ├── forge/           TFC 3.2.30 / Minecraft 1.20.1
│   │   ├── neoforge/        TFC 4.2.16 / Minecraft 1.21.1
│   │   └── build.gradle     独立版本 0.1.0
│   └── build.gradle         所有附属的聚合任务
├── gradle/
│   ├── java-conventions.gradle
│   ├── core-conventions.gradle
│   ├── addon-conventions.gradle
│   └── wrapper/
├── scripts/                 仓库与发布辅助工具
├── docs/
├── settings.gradle          显式登记项目与任务路径映射
├── build.gradle             全仓库聚合，不向所有子项目注入本体配置
└── gradle.properties        本体版本、Minecraft 和加载器工具链版本
```

## 构建入口

| 命令 | 范围 |
| --- | --- |
| `./gradlew :build` | 全仓库，包括本体回归检查和所有附属 |
| `./gradlew :core:build` | 本体四个目标，不构建附属 |
| `./gradlew :addons:build` | 所有附属及其需要的本体编译/打包依赖 |
| `./gradlew :addons:example:build` | 示例附属四个目标 |
| `./gradlew :addons:example:fabric:build` | 示例附属 Fabric 1.21.1 |
| `./gradlew :addons:tfc:build` | 群峦传说附属的 Forge 1.20.1 与 NeoForge 1.21.1 |
| `./gradlew :fabric:build` | 原有单目标本体命令，其他加载器同理 |

`:core` 是聚合项目。为了兼容旧命令，四个本体目标仍叫 `:fabric`、`:fabric1201`、`:forge` 和 `:neoforge`，通过 `projectDir` 映射到 `core/` 下；不是 `:core:fabric`。`core/common/` 也不是独立 Gradle 项目。

在 Windows PowerShell 中把 `./gradlew` 换成 `.\gradlew.bat`。构建使用 JDK 21；1.20.1 的 Java 编译输出仍为 Java 17。

## 迁移兼容性

- Java 包名、模组 ID、Mixin 名称和原有 JAR 文件名不变，没有迁移游戏内用户数据。
- 原 `common/`、`fabric/`、`fabric1201/`、`forge/` 和 `neoforge/` 移到 `core/`。
- 本体产物从 `<目标>/build/libs/` 移到 `core/<目标>/build/libs/`。自定义脚本和 IDE 中的硬编码文件路径需要相应更新。
- 开发游戏目录仍为根目录的 `dev/<目标>/run/`；附属使用 `dev/addons/<附属>/<目标>/run/`，互不覆盖。
- 本体测试仅由 `core-conventions.gradle` 引入。1.20.1 的共享回归任务保留现有跳过行为，不伪报为已执行。
- 附属只依赖对应加载器的本体项目，不把本体源码编译进自己的 JAR；根项目不再给所有 `subprojects` 强制注入版本或测试。
- CI 构建整个仓库，按本体和附属分开保存产物；`v*` 发布仍仅上传本体。历史发布修复继续识别旧目录结构。

此轮不拆出本体内部功能、不新增运行时插件框架，也不承诺对本体内部类的稳定二进制 API。新增附属请参考 [addons/README.md](../addons/README.md)。
