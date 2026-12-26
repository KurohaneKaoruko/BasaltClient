package mc.basalt.addons.tfc.platform;

import java.util.List;
import mc.basalt.addons.tfc.AnvilAccess;
import mc.basalt.addons.tfc.forge.ForgeAction;
import mc.basalt.addons.tfc.forge.ForgeRule;
import mc.basalt.addons.tfc.forge.ForgeSnapshot;
import net.dries007.tfc.client.screen.AnvilScreen;
import net.dries007.tfc.common.TFCTags;
import net.dries007.tfc.common.blockentities.AnvilBlockEntity;
import net.dries007.tfc.common.component.forge.ForgingCapability;
import net.dries007.tfc.common.component.heat.HeatCapability;
import net.dries007.tfc.common.container.AnvilContainer;
import net.dries007.tfc.config.TFCConfig;
import net.dries007.tfc.network.ScreenButtonPacket;
import net.minecraft.client.Minecraft;

public final class NeoForgeAnvilAccess implements AnvilAccess {
    @Override public Observation observe(Minecraft client) {
        if (client.player == null || client.level == null || !(client.screen instanceof AnvilScreen screen)
                || !(client.player.containerMenu instanceof AnvilContainer menu) || screen.getMenu() != menu || !menu.stillValid(client.player))
            return new Observation(null, "等待打开群峦砧界面");
        AnvilBlockEntity anvil = menu.getBlockEntity();
        var input = menu.getSlot(AnvilBlockEntity.SLOT_INPUT_MAIN).getItem();
        if (input.isEmpty()) return new Observation(null, "等待放入原材料");
        var forging = ForgingCapability.get(input);
        var recipe = forging.getRecipe();
        if (recipe == null) return new Observation(null, "等待选择加工目标");
        if (!recipe.getInput().test(input) || !recipe.isCorrectTier(anvil.getTier())) return new Observation(null, "材料不匹配或砧等级不足");
        var heat = HeatCapability.get(input);
        if (heat != null && !heat.canWork()) return new Observation(null, "原材料温度不足，等待重新加热");
        if (!menu.getSlot(AnvilBlockEntity.SLOT_HAMMER).getItem().is(TFCTags.Items.TOOLS_HAMMER)
                && !client.player.getMainHandItem().is(TFCTags.Items.TOOLS_HAMMER)
                && !client.player.getOffhandItem().is(TFCTags.Items.TOOLS_HAMMER))
            return new Observation(null, "需要在砧内或手中放置锤子");
        int history = 0;
        for (var step : forging.lastSteps()) history = ForgeSnapshot.append(history, ForgeAction.valueOf(step.name()));
        return new Observation(new ForgeSnapshot(List.of(client.level, client.player, menu, input.getItem(), recipe),
                forging.work(), forging.target(), history, forging.totalWorked(), 150,
                TFCConfig.SERVER.anvilAcceptableWorkRange.get(), recipe.getRules().stream().map(rule -> ForgeRule.parse(rule.name())).toList()), "");
    }

    @Override public void send(ForgeAction action) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new ScreenButtonPacket(action.ordinal()));
    }
}
