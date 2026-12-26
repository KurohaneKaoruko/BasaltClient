# Basalt 附属开发

每个 `addons/<名称>/` 是独立产品，有自己的版本、包名、模组 ID 和加载器目标。附属是普通客户端扩展模组，安装到游戏实例的 `mods/`，不是服务端插件，也不是动态加载到 `plugins/` 的文件。

当前提供仓库、构建、加载器入口和模块面板分区约定，**没有新增稳定插件 API、自动发现协议或热加载机制**。示例仅在启动时调用本体并打印日志，不更改现有功能。对本体内部类的依赖需要随本体更新验证。

已有附属：[群峦传说自动打铁](tfc/README.md)（Forge 1.20.1、NeoForge 1.21.1）。示例则覆盖本体的四个加载器目标。

## 构建与运行

在仓库根目录运行：

```bash
./gradlew :addons:build
./gradlew :addons:example:build
./gradlew :addons:example:fabric:build
./gradlew :addons:example:fabric:runClient
```

示例的四个目标分别是 `fabric`（1.21.1）、`fabric1201`（1.20.1）、`neoforge`（1.21.1）、`forge`（1.20.1）。可将上述示例命令中的 `fabric` 替换为其他目标；其他附属只支持其显式登记的目标。构建依赖对应的本体编译输出，但不会将本体嵌入附属 JAR，也不会触发本体的整套回归测试。

产物在 `addons/<名称>/<目标>/build/libs/`。用于安装的文件没有 `-dev` 或 `-sources` 后缀。附属的开发客户端同时装载本体和该附属，游戏目录独立放在 `dev/addons/<名称>/<目标>/run/`。本体的 `:fabric:runClient` 等开发入口不会加载示例。

## 新建附属

1. 复制 `example/` 到新的目录，如 `addons/my-addon/`。
2. 修改附属根 `build.gradle` 中的 `group`、`version`、`addonId`、`addonName` 和 `addonArchiveName`。版本不使用本体的 `mod_version`。
3. 修改 Java 包名、加载器入口类、Fabric 元数据中的入口类，以及 Forge/NeoForge 的 `@Mod` 注解和开发运行配置中的模组 ID。`addonId` 建议使用所有加载器都支持的小写字母、数字和下划线。
4. 在根 `settings.gradle` 中显式登记附属及其支持的目标。例如：

   ```groovy
   include 'addons:my-addon'
   include 'addons:my-addon:fabric', 'addons:my-addon:fabric1201'
   include 'addons:my-addon:forge', 'addons:my-addon:neoforge'
   ```

5. 只登记实际支持的目标；不支持的目标目录可以不复制。`addons` 和单个附属的聚合任务按已登记的子项目工作。
6. 在 `common/src/main/` 放附属自己的跨加载器代码和资源，在各目标的 `src/main/` 放加载器适配。不要把 `core/common` 作为附属源码目录，也不要使用 `include`、Shadow 或解压本体 JAR 的方式打包本体。
7. 运行新附属的 `build` 和 `runClient`，确认启动日志、元数据依赖和实际游戏行为。

加载器工具链版本集中在根 `gradle.properties`；`gradle/addon-conventions.gradle` 只配置附属自己的共享源码、元数据、许可证和打包检查，不导入本体测试。Fabric 目标使用本体的 `namedElements` 编译产物；Forge/NeoForge 使用对应项目依赖和原生开发运行配置。

## 注册模块分区

本体初始化完成后，在加载器的客户端设置线程调用 `Modules.get().addAddon(id, 中文分区名, 英文分区名, 模块列表)`。分区 ID 与模块内部名必须唯一；分区按注册顺序排在本体六分类之后，自动参与左右分页和全局搜索。

附属模块仍使用普通 `Module`、`Category` 和设置类型。分区只决定面板归属，不改变模块的持久化键、绑定或开关逻辑。晚注册时仅恢复新模块的配置，不重新载入 AI 会话、HUD 或已有模块。直接调用 `add(Module)` 不会创建附属分区。

此入口随本轮本体新增，旧的同版本 JAR 不具备该方法；交付附属时应配套提供已验证的本体构建。它不是稳定的跨版本插件 ABI。

## 依赖与发布

- Fabric 依赖本体 ID `basalt-client`；Forge/NeoForge 依赖 `basaltclient`。元数据中的最低本体版本从对应本体项目读取。
- 本体先初始化，附属再通过加载器的客户端初始化入口执行自己的逻辑。Forge/NeoForge 示例把逻辑排到客户端设置事件，避免与本体构造并发。
- 版本号为 `<附属版本>+<Minecraft 版本>`，例如 `0.1.0+1.20.1`；归档文件名另带加载器和 Minecraft 版本。
- 正常安装时同时放入对应的本体 JAR 和附属 JAR。不要把 Fabric 与 Forge/NeoForge 的产物混用。
- 当前 CI 检查并构建所有已登记附属。本体 `v*` 标签发布流程只构建和上传本体，附属需采用各自的发布流程，当前未配置附属自动发布。
