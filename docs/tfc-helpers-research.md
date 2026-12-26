# 群峦辅助功能调研

调研日期：2026-12-23。本文主要记录候选功能与实现边界；削制助手已进入 0.2.0 实现，验收结果以发行包验证记录为准，其他候选尚未实现。

目标是减少群峦游玩中的反复计算、记忆步骤、精细点击和误操作，而不是添加通用战斗模块，或改变服务端产量、温度、等待时间和科技进度。

## 范围与证据

- 附属目标：Forge 1.20.1 / TFC 3.2.28 起，以及 NeoForge 1.21.1 / TFC 4.2.16 起。
- 主要依据为 TFC 官方 Field Guide、配方文档，以及对应版本的 Knapping、Scraping、Anvil 等源码。
- 官方网页当前显示的指南版本不总是与目标补丁号一致；网页用来确认玩法，具体配比、产量、工具、时长及操作判定必须以当前游戏数据为准。
- 用户提供的崩溃报告显示，实际实例是 TerraFirmaGreg，TFC 内嵌在 Core 0.9.38 中，并安装了 KubeJS TFC。不能假设它等同于默认群峦配方，更不能硬编码每锭金属量或默认合金比例。
- 附属现有自动打铁，0.2.0 新增削制助手；未添加新的运行时依赖，也没有操作用户整合包或存档。

## 优先候选

| 优先级 | 功能 | 解决的复杂操作 | 建议的第一版 | 边界与成本 |
| --- | --- | --- | --- | --- |
| 第一批 | 削制助手 | 石器、黏土器皿、耐火黏土和皮革制品需要反复对照 5×5 图形，误点不能恢复 | 在已打开的削制界面选择当前材料可制作的目标；显示保留格和待去除格，提供明确启动的一次削制操作；成功后确认产物再结束 | 读取当前配方和削制类型，不自行假设镜像、旋转一定有效；检测到手动误削、材料变化、关闭界面或产物不符就停止。中等成本 |
| 第一批 | 背包感知合金配料器 | 贫矿、普通矿、富矿、小矿、粉和金属件含量不同，还需要满足合金比例、容器槽位与整锭产量 | 选择目标合金和数量，依据当前背包、当前容器余液和真实熔炼产量，给出具体材料数量、预计产量、剩余金属与缺料；先预览，后确认填入当前已打开容器 | 不能只再做一个合金百分比 Tooltip；应比现有工具多出“如何配”和“怎样修正余液”。预算受限求解，无法满足时明确说明，不声称任意背包都能零浪费。中高成本 |
| 第一批 | 木桶配方与制革流程助手 | 不同皮张和工序需要不同液量；比例不对会损失材料，提前开封会打断计时；容易忘记下一步 | 针对当前已打开木桶显示可执行配方、可处理数量、缺多少材料或液体、潜在损失、封存进度；将浸灰、刮削、水洗、鞣制串成清单 | 即时、封存、双液体配方分开处理；第一版只提示和确认式配料，不擅自开封、倒空或换液。游戏历法计时；未加载状态标为未知或估计。中等成本 |
| 第二批 | 玻璃加工向导 | 不同产品的吹、拉、压、夹、锯、滚、加粉顺序不同，还要同时管理温度、副手和朝向 | 选择目标，显示完整步骤、当前匹配进度、下一步工具、温度和朝向；先做提示，后考虑按住辅助键逐步操作 | 保留原有使用时长；过冷、缺工具、意外步骤或玩家手动接管时停止。浇筑还涉及世界结构，不能用同一套物品按钮宏包办。中高成本 |
| 第二批 | 加热与浇铸工作台提示 | 打铁和焊接温区容易错过，模具容量及坩埚余液需要反复查看 | 在当前热源、砧和坩埚界面显示可加工、可焊接、可浇铸状态，临近危险温度或模具填满时提醒；可选地为当前界面规划取放 | 默认不自动取走玩家物品；温度阈值和容器容量来自当前数据。TFC 坩埚本来就会向输出槽缓慢灌模，不能把已有行为当新增自动化。中等成本 |
| 第二批 | 炼铁装料规划器 | 铁矿品位、燃料、助熔剂、炉容量及完整产量需要一起计算 | 先针对块炼炉给出本次应准备的材料数量、完整产量和可能损失；高炉显示燃料、风口和温度条件提示 | 两种炉子不是同一套规则；已有改炉附属时需重新取真实配方和容量。第一版不向世界自动丢物品，不盲目点火。中高成本 |
| 后续 | 缝纫与纺织操作队列 | 布格、线迹、不同布料和加工链的重复点击 | 基于玩家明确选中的现有配方显示缺料和剩余操作，再考虑有界的逐步执行 | TFC 缝纫台已经自带配方书和图形提示，不能把基础投影当新功能；TFG 还内嵌 Textile，需要额外调研。中高成本 |

## 结合当前实例，应避免重复开发

报告中的模组列表已经包含以下辅助。这里只确认它们被安装，不代表已验收其当前配置和实际启用状态：

- **TFC Vessel Tooltip**：已有容器金属含量、百分比和预测合金提示。新功能应主攻背包配料、余液修正及确认式填料，而不是复制提示框。
- **TFC Scraping Knives**：已有按工具等级扩大刮削面积的玩法。普通的“一键刮整张皮”不应优先重复；若后续仍需要客户端辅助，应保留当前工具的面积、耐久和原有点击判定。
- **TFC Casting with Channels**：已有流槽与模具台的浇铸自动化。应先补状态、温度和任务提示，不重复造一套服务端浇铸机械。
- **TFC Weld Button**：已有焊接按钮；可补缺料、温度和配方诊断，不必再加同一按钮。
- **TFC Support Indicator**：已有支撑范围辅助；支撑梁显示不是当前优先缺口。
- **TFC Better Blast Furnace**：高炉已被附属扩展，不能直接套默认群峦容量或装料规则。

因此，对这个实例最值得先做的是：**削制助手 → 背包合金配料器 → 木桶与制革助手**。玻璃加工向导适合作为下一批重点。

## 实现原则

1. 全部放在现有「群峦传说」分区，默认关闭，使用现有 Basalt 设置与配置；不为了界面再加通用辅助库。
2. 优先读取客户端已经同步的配方、物品数据和当前容器状态。没有同步的数据不要编造成准确结果。
3. 首版不强依赖 JEI / EMI：附属自己提供最小目标选择；之后可作为可选整合入口，不让缺少配方浏览器阻止游戏启动。
4. 玩家必须明确选定目标、预览消耗并启动。涉及不可逆物品消耗、倒空、开封或丢物品的操作应单独确认，默认不做。
5. 自动操作仅使用正常界面或交互路径，保留服务端距离、配方、消耗、耐久与时间判定。关闭界面、切换物品、断线或手动接管后停止。
6. 不复用固定时序宏来假装兼容所有系统。比如打铁有可观测进度确认；削制按钮未必提供逐格服务端确认，必须单独设计结果确认与失败停止。
7. 刮削源码还使用玩家视线计算具体格子；只发送不同点击坐标并不能当然替代真实瞄准。若做视角辅助，应明确启用、限制范围并让手动操作优先。
8. 用独立测试目录验证两个加载器，再对已识别的整合包差异做额外检查。不要通过修改用户整合包来掩盖兼容问题，也不要把整个同版本分支当成已经实测。

### 削制匹配规则的源码核对

官方配方网页对镜像的文字说明与实际代码有差异。已核对 TFC 3.2.28、4.2.16 以及 TFG Core 0.9.38 的 `KnappingPattern.matches()`：实际匹配会尝试图案位移及**水平镜像**，不会自动旋转或上下翻转。小于 5×5 的配方还要求外圈格子符合其默认保留状态，不能一律清空。削制助手应遵循这些实际规则，而不是仅照网页示意图逐格硬编码。

此外，`ItemStackContainer.getTargetStack()` 必须重新读取：客户端同步可能替换物品栈对象。首次削格消耗原料与完成后消耗原料是不同策略，正常扣料不应误判成换料；反过来也不能只检查开界面时保留的原料副本而忽视当前物品。

## 建议验收场景

- 削制：当前材料过滤、非对称图案、非满 5×5 图案、已经误削、操作中换目标、背包已满、断线和关界面。
- 合金：混合品位、不同熔炼单位、已有余液、容器槽位限制、整数边界、不可行目标、自定义配方及计算预算。
- 木桶：即时与封存配方、双液体比例、皮张大小、余量损失、无限期保存配方、开封中断、历法变化及区块卸载。
- 玻璃：副手工具优先级、温度不足、朝向边界、中间步骤不匹配、浇筑结构，以及物品冷却或替换后停止。

## 资料来源

### 官方玩法和接口

- [TFC 1.20.x 配方文档](https://terrafirmacraft.github.io/Documentation/1.20.x/recipes/)
- [TFC 1.21.x 配方文档：合金、削制、木桶、玻璃、刮削、缝纫](https://terrafirmacraft.github.io/Documentation/1.21.x/recipes/)
- [1.20.1 木桶](https://terrafirmacraft.github.io/Field-Guide/20/en_us/mechanics/barrels.html)
- [1.21.1 木桶](https://terrafirmacraft.github.io/Field-Guide/en_us/crafting/barrels.html)
- [制革流程](https://terrafirmacraft.github.io/Field-Guide/en_us/crafting/leather_making.html)
- [玻璃加工步骤与工具](https://terrafirmacraft.github.io/Field-Guide/en_us/crafting/glassworking.html)
- [坩埚已有功能](https://terrafirmacraft.github.io/Field-Guide/en_us/metalworking/crucible.html)
- [块炼炉](https://terrafirmacraft.github.io/Field-Guide/en_us/metalworking/bloomery.html)
- [高炉](https://terrafirmacraft.github.io/Field-Guide/en_us/metalworking/blast_furnace.html)
- [缝纫台已有配方书与图形引导](https://terrafirmacraft.github.io/Field-Guide/en_us/crafting/sewing_table.html)
- [TFC 3.2.28 削制界面](https://github.com/TerraFirmaCraft/TerraFirmaCraft/blob/v3.2.28/src/main/java/net/dries007/tfc/client/screen/KnappingScreen.java)
- [TFC 3.2.28 削制容器与消耗判定](https://github.com/TerraFirmaCraft/TerraFirmaCraft/blob/v3.2.28/src/main/java/net/dries007/tfc/common/container/KnappingContainer.java)
- [TFC 3.2.28 实际图案匹配规则](https://github.com/TerraFirmaCraft/TerraFirmaCraft/blob/v3.2.28/src/main/java/net/dries007/tfc/util/KnappingPattern.java)
- [TFC 4.2.16 实际图案匹配规则](https://github.com/TerraFirmaCraft/TerraFirmaCraft/blob/v4.2.16/src/main/java/net/dries007/tfc/util/data/KnappingPattern.java)
- [TFC 3.2.28 刮削交互判定](https://github.com/TerraFirmaCraft/TerraFirmaCraft/blob/v3.2.28/src/main/java/net/dries007/tfc/common/blocks/devices/ScrapingBlock.java)
- [TFG Core 0.9.38 源码](https://github.com/TerraFirmaGreg-Team/Core-Modern/tree/0.9.38)

### 现有工具与玩家反馈

- [TFC Vessel Tooltip：客户端合金含量提示](https://www.curseforge.com/minecraft/mc-mods/tfc-vessel-tooltip)
- [TFC Scraping Knives：按工具等级扩大刮削面积](https://www.curseforge.com/minecraft/mc-mods/tfc-scraping-knives)
- [TFC Casting with Channels：流槽与模具台自动化](https://www.curseforge.com/minecraft/mc-mods/tfc-casting-with-channels)
- [已有的库存感知 TFC 金属配料计算器](https://github.com/Supermarcel10/TFCCalculator)
- [玩家讨论：合金计算器及整合包比例差异](https://www.reddit.com/r/TerraFirmaCraft/comments/1koomju/tfc_alloy_calculator/)
- [玩家讨论：刮削存在遗漏格的问题](https://www.reddit.com/r/TerraFirmaCraft/comments/1fx1k9b/cant_scrape_leather_tfg/)

玩家讨论和第三方工具仅用于判断痛点与避免重复开发，不作为配方数值或接口兼容性的权威依据。
