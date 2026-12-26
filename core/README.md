# Basalt Client 本体

此目录仅包含本体源码、资源和加载器适配。`common/` 是共享源码树，不单独打包；两个 1.20.1 目标继续通过各自的 `compatibility.gradle` 生成兼容源码。

| 源码目录 | Gradle 目标（保留原路径） | Minecraft | Java |
| --- | --- | --- | --- |
| `fabric/` | `:fabric` | 1.21.1 | 21 |
| `fabric1201/` | `:fabric1201` | 1.20.1 | 17 |
| `neoforge/` | `:neoforge` | 1.21.1 | 21 |
| `forge/` | `:forge` | 1.20.1 | 17 |

在仓库根目录执行 `./gradlew :core:build` 构建所有本体目标，或执行 `./gradlew :fabric:build` 等单目标命令。产物位于本目录下各目标的 `build/libs/`。开发游戏数据仍在根目录的 `dev/<目标>/run/`，不会因源码迁移而更换用户配置位置。

本体版本由根目录 `gradle.properties` 的 `mod_version` 管理。本体构建不依赖 `addons/`，也不打包附属源码或资源；附属通过 Gradle 项目依赖及加载器元数据声明对本体的依赖。
