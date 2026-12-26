package mc.basalt.addons.tfc.platform;

import java.util.Arrays;
import java.util.List;
import mc.basalt.addons.tfc.AnvilAccess;
import mc.basalt.addons.tfc.forge.ForgeAction;
import mc.basalt.addons.tfc.forge.ForgeRule;
import mc.basalt.addons.tfc.forge.ForgeSnapshot;
import net.dries007.tfc.client.screen.AnvilScreen;
import net.dries007.tfc.common.TFCTags;
import net.dries007.tfc.common.blockentities.AnvilBlockEntity;
import net.dries007.tfc.common.capabilities.forge.ForgingCapability;
import net.dries007.tfc.common.capabilities.heat.HeatCapability;
import net.dries007.tfc.common.container.AnvilContainer;
import net.dries007.tfc.config.TFCConfig;
import net.dries007.tfc.network.PacketHandler;
import net.dries007.tfc.network.ScreenButtonPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.PacketDistributor;

public final class ForgeAnvilAccess implements AnvilAccess {
    @Override public Observation observe(Minecraft client) {
        if (client.player == null || client.level == null || !(client.screen instanceof AnvilScreen screen)
                || !(client.player.containerMenu instanceof AnvilContainer menu) || screen.getMenu() != menu || !menu.stillValid(client.player))
            return new Observation(null, "等待打开群峦砧界面");
        AnvilBlockEntity anvil = menu.getBlockEntity();
        ItemStack input = menu.getSlot(AnvilBlockEntity.SLOT_INPUT_MAIN).getItem();
        if (input.isEmpty()) return new Observation(null, "等待放入原材料");
        var forging = ForgingCapability.get(input);
        var recipe = forging == null ? null : forging.getRecipe(client.level);
        if (recipe == null) return new Observation(null, "等待选择加工目标");
        if (!recipe.getInput().test(input) || !recipe.isCorrectTier(anvil.getTier())) return new Observation(null, "材料不匹配或砧等级不足");
        var heat = HeatCapability.get(input);
        if (heat != null && !heat.canWork()) return new Observation(null, "原材料温度不足，等待重新加热");
        ItemStack hammer = menu.getSlot(AnvilBlockEntity.SLOT_HAMMER).getItem();
        if (hammer.isEmpty()) hammer = client.player.getMainHandItem();
        if (hammer.isEmpty()) hammer = client.player.getOffhandItem();
        if (!hammer.is(TFCTags.Items.HAMMERS)) return new Observation(null, "需要在砧内或手中放置锤子");
        var steps = forging.getSteps();
        int history = encoded(steps.last()) + 9 * encoded(steps.secondLast()) + 81 * encoded(steps.thirdLast());
        return new Observation(new ForgeSnapshot(List.of(client.level, client.player, menu, input.getItem(), recipe),
                forging.getWork(), forging.getWorkTarget(), history, steps.total(), 150,
                TFCConfig.SERVER.anvilAcceptableWorkRange.get(), Arrays.stream(recipe.getRules()).map(rule -> ForgeRule.parse(rule.name())).toList()), "");
    }

    private static int encoded(Enum<?> step) { return step == null ? 0 : step.ordinal() + 1; }
    @Override public void send(ForgeAction action) {
        PacketHandler.send(PacketDistributor.SERVER.noArg(), new ScreenButtonPacket(action.ordinal(), null));
    }
}
