package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakInput;
import net.minecraftforge.common.ForgeMod;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Player.class)
public abstract class MixinTweakReach {
    public double getBlockReach() {
        Player player = (Player) (Object) this;
        double vanilla = player.getAttributeValue(ForgeMod.BLOCK_REACH.get());
        if (vanilla != 0 && player.isCreative()) vanilla += 0.5;
        return TweakInput.reach("BlockReachOverride", vanilla);
    }

    public double getEntityReach() {
        Player player = (Player) (Object) this;
        double vanilla = player.getAttributeValue(ForgeMod.ENTITY_REACH.get());
        if (vanilla != 0 && player.isCreative()) vanilla += 3.0;
        return TweakInput.reach("EntityReachOverride", vanilla);
    }
}
