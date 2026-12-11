package mc.basalt.client.system.modules.tweaks;

import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import net.minecraft.client.Minecraft;
import java.util.function.Consumer;

/** Integrated-server tweaks are deliberately scoped to the server owned by this client. */
public final class TweakWorld {
    private TweakWorld() { }

    public static boolean local(String name) {
        return TweakModule.enabled(name) && Minecraft.getInstance().getSingleplayerServer() != null;
    }

    public static void tick() {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && client.level != null && !(client.screen instanceof mc.basalt.client.gui.IndependentUiScreen)
                && TweakInput.pressed("CommandBlockExtraFields", "Open options") && client.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                && client.level.getBlockEntity(hit.getBlockPos()) instanceof net.minecraft.world.level.block.entity.CommandBlockEntity block)
            client.setScreen(mc.basalt.client.gui.IndependentUiScreen.commandBlockExtras(block, client.screen));
        if (!TweakRuntime.active() || !TweakInput.pressed("PetSit", "Action key")) return;
        double range = TweakModule.number("PetSit", "Range");
        boolean sit = TweakModule.bool("PetSit", "Sit");
        for (var pet : client.level.getEntitiesOfClass(net.minecraft.world.entity.TamableAnimal.class, client.player.getBoundingBox().inflate(range))) {
            if (pet.isOwnedBy(client.player) && pet.isAlive() && pet.isOrderedToSit() != sit && client.player.distanceToSqr(pet) <= Math.min(range * range, 12.25))
                client.gameMode.interact(client.player, pet, net.minecraft.world.InteractionHand.MAIN_HAND);
        }
    }

    public static void register(Consumer<Module> add) {
        add.accept(new TweakModule("FillCloneLimit", "单人填充克隆上限", "仅在本地单人世界提高 fill 与 clone 的方块数量上限。", "Raises the fill/clone volume limit in the integrated server only.", Category.World)
                .number("最大方块数 / Limit", 10000000, 1, 1000000000, 1));
        add.accept(new TweakModule("StructureBlockLimit", "单人结构方块上限", "提高本地结构方块的范围和界面数值上限。", "Raises local structure-block size and offset limits.", Category.World)
                .number("最大边长 / Size", 128, 48, 255, 1));
        add.accept(new TweakModule("ShulkerStacking", "单人空潜影盒堆叠", "仅单人世界允许空潜影盒堆叠，含物品的盒子保持单个。", "Allows empty shulker boxes to stack in singleplayer; filled boxes remain unstackable.", Category.Player)
                .number("最大堆叠 / Size", 64, 2, 99, 1));
        add.accept(new TweakModule("SculkPulseLength", "单人幽匿脉冲长度", "修改本地幽匿感测体的激活持续刻数。", "Changes the active pulse length of sculk sensors in singleplayer.", Category.World)
                .number("持续刻 / Ticks", 40, 1, 10000, 1));
        String[][] options = {
                {"DisableBatSpawning", "单人禁止蝙蝠生成", "Disables bat spawning in the integrated server."},
                {"DisableEntityTicking", "单人暂停实体更新", "Pauses non-player entities in the integrated server."},
                {"DisableBlockEntityTicking", "单人暂停方块实体更新", "Pauses block entity ticking in singleplayer."},
                {"DisableObserver", "单人禁用侦测器", "Disables observer pulses in singleplayer."},
                {"DisableVillagerTradeLocking", "单人禁用交易锁定", "Prevents villager offers from becoming exhausted in singleplayer."},
                {"DisableCreativeInfestedBlocks", "创造菜单隐藏虫蚀方块", "Hides infested blocks from creative tabs."},
                {"RavagerBlockBreakFix", "劫掠兽方块显示修复", "Avoids client-side ravager block destruction predictions."},
                {"SpectatorTeleport", "旁观快捷传送", "Use the spectator menu to teleport to a selected player."},
                {"TabCompleteCoordinate", "补全坐标", "Offers the pointed block coordinates when completing chat coordinates."},
                {"CommandBlockExtraFields", "命令方块额外字段", "Adds name and command feedback controls to the command-block screen."},
                {"PetSit", "宠物坐站切换", "Toggles owned nearby tame pets on the action key."}
        };
        for (String[] entry : options) {
            TweakModule module = new TweakModule(entry[0], entry[1], entry[1] + "；单人规则仅影响本地世界。", entry[2], Category.World);
            if (entry[0].equals("PetSit")) module.key("执行按键 / Action key", -1).bool("坐下 / Sit", true).number("范围 / Range", 5, 1, 6, 0.5);
            if (entry[0].equals("CommandBlockExtraFields")) module.key("打开额外选项 / Open options", org.lwjgl.glfw.GLFW.GLFW_KEY_F8);
            add.accept(module);
        }
    }
}
