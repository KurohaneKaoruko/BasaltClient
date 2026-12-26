# Example

最小、无游戏行为的附属示例，支持本体的四个加载器目标。启动成功后会输出 `Basalt Example addon loaded with Basalt ...`。

- 独立版本：本目录 `build.gradle` 中的 `version`（初始为 `0.1.0`）。
- 独立模组 ID：`basaltexample`。
- Java 包：`mc.basalt.addons.example`，不与本体的 `mc.basalt.client` 混用。
- `common/`：调用本体的共享入口。
- `fabric/`：Fabric 元数据和入口，`fabric1201/` 复用这两者并使用独立工具链配置。
- `forge/`、`neoforge/`：各自的原生入口和本体依赖声明。

```bash
./gradlew :addons:example:build
./gradlew :addons:example:forge:runClient
```

以上命令都从仓库根目录执行。安装时使用对应目标 `build/libs/` 中不带 `-dev` 后缀的 JAR，同时安装对应的 Basalt 本体。示例用于验证项目依赖和独立打包，不是新增的游戏功能，也不是本体默认组件。
