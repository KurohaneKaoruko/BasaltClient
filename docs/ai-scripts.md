# Local AI script directory / 本地 AI 脚本目录

Scripts are deterministic built-in routines, not prompts, JavaScript, commands, or user-provided code. They do not need an API key and never request a model. The executing character is the **account selected in the upper-left account selector**; foreground/background status must not change task ownership or feature availability.

脚本是内置的确定性任务，不是提示词、命令或任意代码，无需 API Key，也不会请求模型。**左上角选中的账号就是执行账号**；切换前台/后台不应改变任务归属或可用功能。

## Available routines

| Kind | Task / 任务 | Radius | Quantity/waypoints | Time | Defaults |
| --- | --- | --- | --- | --- | --- |
| `mine_selected` | Mine & store / 自动搜矿与存储 | 8–256 blocks from the configured base | 1–4096 confirmed ores | 30–86400 seconds, plus the existing bounded return grace | 64 / 256 / 3600 |
| `chop_trees` | Chop trees / 自动砍树 | 4–12 blocks from the start | 1–128 confirmed logs | 30–3600 seconds | 8 / 16 / 600 |
| `collect_items` | Collect dropped items / 拾取附近掉落物 | 4–12 blocks from the start | 1–4096 inventory gains | 30–1800 seconds | 8 / 16 / 300 |
| `survey_area` | Survey area & return / 周边巡查与返程 | 4–12 blocks from the start | 1–8 waypoints | 30–1800 seconds, including return | 8 / 4 / 300 |
| `defend_area` | Defend area / 区域防守与清怪 | 6–32 blocks from the start | 1–64 confirmed hostile mobs | 30–3600 seconds | 12 / 8 / 600 |
| `farm_crops` | Harvest and replant crops / 农田收获与补种 | 4–32 blocks from the start | 1–256 crops harvested and replanted | 30–3600 seconds | 16 / 32 / 600 |
| `plant_crops` | Sow empty farmland / 空地播种与补苗 | 4–32 blocks | 1–256 seedlings | 30–3600 seconds | 12 / 16 / 600 |
| `watch_drops` | Watch drops & return / 定点守候与拾取 | 4–12 blocks | 1–4096 inventory gains | 30–3600 seconds | 8 / 64 / 600 |
| `tfc_quern` | TFC · Grind ore / 群峦 · 自动磨矿 | 2–4 blocks | 1–64 inputs | 30–3600 seconds | 4 / 16 / 600 |
| `tfc_smelt` | TFC · Smelt metal / 群峦 · 坩埚冶炼 | 2–4 blocks | 1–64 inputs | 30–3600 seconds | 4 / 8 / 600 |
| `tfc_cast` | TFC · Fill molds / 群峦 · 自动灌模 | 2–4 blocks | 1–9 molds | 30–3600 seconds | 4 / 1 / 600 |

The last three entries require the optional TFC addon. Defaults are distance in blocks, quantity and seconds. 最后三项由群峦附属注册，默认值依次为距离、数量和秒数。

### Mine & store / 自动搜矿与存储

Requires explicitly selected ores and base/storage settings. Uses the existing bounded exploration, safe excavation, collection, and storage policy. The new directory does **not** expand which terrain may be mined, which chests may be used, or which inventory items may be moved. Use only in permitted areas.

需要明确多选矿物、设置基地和存储范围。沿用既有的探索、挖路、采矿、收集与存储权限，不扩大可挖方块、可用箱子或可搬动物品的范围。只在获准区域使用。

### Chop trees / 自动砍树

Put an axe with more than five durability left in the selected character's hotbar. The character walks to visible upright trunks with a natural canopy, chops reachable logs from the bottom up and checks for nearby drops. Each confirmed target counts once, even if a mod fells a whole tree. High logs can remain. Avoid buildings surrounded by foliage. The separate player module can stay disabled.

给选中的 AI 角色在快捷栏备好剩余耐久大于 5 的斧头。脚本就近寻找可见且有天然树叶的直立原木，安全靠近后由下往上砍伐，检查可达掉落物。只计确认消失的直接目标，整树倒下也计一次。过高的原木会保留。请远离有树叶的建筑。玩家自动砍树模块可保持关闭。

### Collect dropped items / 拾取附近掉落物

Visits visible drops with a verified safe route. Counts inventory increases, not disappeared entities. Stops when the target amount is reached or no safe reachable drops remain. Other players can still collect the items first.

只接近视线内、有安全路线的掉落物。进度按背包实际新增件数计算，不把实体消失当作拾取成功。达到目标或没有可安全拾取的物品后结束；其他玩家仍可能先捡走。

### Survey area & return / 周边巡查与返程

Walks a finite, deterministic compass route around the starting position. Four waypoints use north/east/south/west; eight include diagonals. Waypoints stay inside the configured radius. Each reachable point is visited once, followed by a short observation wait and a fresh local line-of-sight scan. Reports deduplicated visible ore positions and dropped-stack identities as **counts**, then walks back near the start. This is not an underground or hidden-ore scan.

围绕启动位置，按固定方向顺序走访有限个巡查点。四个点对应北/东/南/西，八个点加入斜向；巡查点保留在活动边界以内。每个可达点只巡查一次，短暂停留后重新观察附近视线内的矿石和掉落物，按不同矿石位置/掉落实体去重统计数量，最后返回起点附近。不读取隐藏矿物或未加载区块。

- Uses only the existing `navigate` and `wait` actions. No excavation, attack, active pickup, chest access, or inventory manipulation.
- Walking over a drop can still trigger normal Minecraft automatic pickup.
- An initially unreachable waypoint is skipped once. A route that becomes unsafe after selection stops the task instead of retrying indefinitely.
- Records at most 64 ore sightings and 64 dropped stacks per point. Progress is visited points; skipped points are reported separately.
- Danger, blocked return routes, time limits, or action budgets stop the character **where it is**. A return is not guaranteed after a stop or cancellation. Pause/resume preserves the current point but never counts an interrupted observation as completed work.

仅使用现有的行走和等待动作；不挖掘、不攻击、不主动拾取、不打开箱子、不整理背包。走过掉落物时仍可能发生游戏自带的自动拾取。开始即不可达的点会跳过一次，途中路线变化则停止；危险、返程受阻、时间或动作预算用尽都会**原地停止**，并不保证急停后返程。

### Defend area / 区域防守与清怪

Finds ordinary hostile mobs in the selected account's bounded area and handles them one at a time. The observer keeps the target tied to its entity UUID, rechecks the route and line of sight before every action, and counts a defeat only when the same mob is observed dead after an attack. Losing sight of it or leaving the area does not count. Creepers, ghasts, wardens, ravagers, withers and the ender dragon are excluded because a deterministic local routine cannot safely estimate their combat risk. The routine never targets players.

在所选账号的活动范围内逐个处理普通敌对生物。每次动作前都会重新核对实体 UUID、路径和视线，只有攻击后确认同一目标死亡才计数。目标消失或越界都不加进度。请在快捷栏备好耐久充足的武器，并让旁人远离战斗区域。苦力怕、恶魂、监守者、劫兽、凋灵和末影龙会被排除，因为固定本地任务无法可靠估算这些目标的战斗风险。任务不会攻击玩家。

### Harvest and replant crops / 农田收获与补种

Handles mature wheat, carrots, potatoes and beetroot planted on farmland. Every crop must pass the reachability and line of sight checks, then be harvested and replanted from a matching seed in the selected character's hotbar before it counts toward the target. Plots without matching seeds are skipped during selection. An unsafe change during a harvest stops the task. Check the plot if interrupted between harvest and replanting.

处理耕地上的成熟小麦、胡萝卜、马铃薯和甜菜。每株作物都必须通过可达性和视线检查，随后收获并从所选角色的快捷栏使用对应种子补种，完成两步后才计入目标。选地时跳过缺种的作物。收获过程中耕地变化或出现新危险时停止，若已收获但尚未补种，请检查原地块。

### Sow empty farmland / 空地播种与补苗

Plants the same four crops on existing empty farmland. The script follows adjacent rows, skips mixed boundaries or missing seeds, and prefers the held seed, then hotbar order, for isolated plots. It verifies the seedling before counting it.

只给空耕地播种，不锄地、不收获。优先沿相邻作物补苗，混种边界或缺少对应种子时跳过。周围没有作物时优先手持种子，再按快捷栏顺序选择。原位出现对应幼苗才计数。

### Watch drops & return / 定点守候与拾取

Waits at the start for visible drops and returns between batches. Progress tracks positive inventory changes outside pauses, including normal pickup along the way. Danger or a blocked route can interrupt the return.

在起点等候多批掉落物，附近清空或达到目标后返回。进度统计非暂停期间背包件数的正增量，包含沿途自动拾取。整组拾取可能超过设定目标。遇险、返程受阻或超时会原地停止。

### TFC workstations / 群峦设备

Install the matching core and TFC addon together. Aim the selected client account at one stationary device. The quern requires a handstone and a valid grinding recipe. Supply heat to the crucible, clear the item slots and provide a single metal source or individual empty hotbar molds. These tasks neither find stations nor fuel them.

请让左上角选中的真实客户端账号站稳并对准设备。手磨需要磨石和可研磨原料。坩埚须自行供热，清空物品槽并准备可熔炼的单金属原料或单个空模具。任务锁定首次选中的设备，停止后请检查设备中已投入的材料。单人额外生成的服务端角色没有客户端菜单，无法操作设备。详见[安装与操作说明](../addons/tfc/README.md)。

`mine_ores` remains accepted for legacy callers with its original radius 4–12, ore limit 1–64, and time 30–1800 bounds. It is compatibility-only and is not duplicated in the new GUI directory.

## Native UI integration

The directory and numeric validation share `AIScriptCatalog`:

- `AIScriptCatalog.all()` returns the ordered, selectable definitions. Generate selection controls by iterating this list, not by naming task kinds in GUI buttons.
- `AIScriptCatalog.require(kind)` also recognizes the compatibility-only `mine_ores` entry.
- A definition exposes `kind()`, bilingual `name()/help()/safety()`, `parameters()`, `defaults()`, `parse(Map<String,String>)`, and `requiresMiningSettings()`.
- Each numeric parameter exposes its stable `key()` (`radius`, `limit`, `seconds`), `minimum()/maximum()/defaultValue()`, bilingual `label(chinese)/hint(chinese)`, and validation/parsing.
- `AIScriptTask.Config` validates using this same catalog. Existing four/five-argument constructors are preserved. Only the existing mine-and-store routine accepts `AIMiningSettings`.

`AIScriptTaskPanel` is an optional standalone **component**, not a `Screen`. Its small `Renderer` adapter uses the owning screen's normal paragraph, button, numeric-field, and tooltip methods:

1. Keep a component instance per account/session draft, not one mutable instance shared between selected accounts.
2. Call `directory(renderer, x, y, width, accountName, accountSelected, chinese, draw)`. It renders the explicit account warning, all catalog entries, task help, and safety text. The return value is the next Y.
3. Call `parameters(renderer, x, y, width, chinese, draw)`. Three common fields occupy one row on a wide panel. `draw=false` measures without registering invisible controls.
4. Show the caller-owned ore multiselect and base/storage/height controls only when `selected().requiresMiningSettings()` is true. Avoid duplicating the common radius/limit/time fields there.
5. On selection, have the renderer's button callback clear the owning screen's text focus and reset the relevant scroll offset before invoking the supplied callback.
6. Read `panel.selected().kind()` and `panel.parsed()` at launch; pass the parsed `radius()/limit()/seconds()` and the existing mining settings, if required, to the selected account's script entrypoint. Catch `IllegalArgumentException` and display its parameter-specific error.
7. Keep launch, pause, stop, selected-account identity, and validation feedback in a **fixed footer/header**, outside long ore/base option scrolling. The component intentionally does not launch tasks or decide permissions.

`value(key)/value(key, text)/values()/reset()` support parent-owned drafts and reset controls. Switching task kinds preserves each task's separate values. Numeric-field callbacks are bound to the original task draft, so late input cannot overwrite a newly selected task's parameters.

### Survey progress fields

`script.quantity` and `script.surveyed` are the number of completed inspections; `script.limit` is requested waypoints. Additional fields are `skipped`, `visibleOres`, `visibleDrops`, `phase`, `phaseLabel`, and the current `target`, if any. Do not render expedition-only `deposited` or `trips` labels merely because a non-expedition routine has a `phaseLabel`.

`AIScriptTask.Request`/`Sample` add an immutable survey view/report while preserving their previous constructors. Existing observers already call `AIScriptWorld.observe`, which dispatches the new routine automatically. Farm interactions use dedicated harvest and planting actions. Station controllers are registered by installed addons through `AIScriptCatalog.registerStation` and created separately per task. These actions are restricted to matching local scripts and are unavailable to model plans.

For `farm_crops`, display `harvested` and `replanted` separately. For `watch_drops`, `returns` counts completed returns. Station tasks report their current stage in `phaseLabel` and completed inputs or molds in `quantity`.

## Checks

`AIScriptTests` includes the existing mining/collection/controller checks plus `AIScriptCatalogTests` and `AISurveyTests`. The latter two also have independent `main` entrypoints for lightweight checks without starting Gradle, a Minecraft client, or an external service. Tests cover uniqueness/translations/defaults/ranges, compact form drafts, deterministic bounded routes, actual navigation/inspection/return steps, skipped points, deduplication, pause handling, cancellation, action budgets, and controller time limits.
