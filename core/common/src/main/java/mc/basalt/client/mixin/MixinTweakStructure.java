package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.state.properties.StructureMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.ArrayList;
import java.util.Objects;
import java.util.stream.Stream;

@Mixin(StructureBlockEntity.class)
public class MixinTweakStructure {
    @ModifyConstant(method = "loadAdditional", constant = {@Constant(intValue = -48), @Constant(intValue = 48)})
    private int basalt$structureBounds(int original) {
        if (!TweakWorld.local("StructureBlockLimit")) return original;
        int size = TweakModule.integer("StructureBlockLimit", "Size");
        return original < 0 ? -size : size;
    }

    @Inject(method = "getRelatedCorners", at = @At("HEAD"), cancellable = true)
    private void basalt$findLoadedCorners(BlockPos start, BlockPos end, CallbackInfoReturnable<Stream<BlockPos>> cir) {
        if (!TweakWorld.local("StructureBlockLimit")) return;
        StructureBlockEntity self = (StructureBlockEntity) (Object) this;
        var level = self.getLevel();
        if (level == null) return;
        BlockPos center = self.getBlockPos();
        int range = TweakModule.integer("StructureBlockLimit", "Size") + 48;
        var corners = new ArrayList<BlockPos>();
        for (int cx = (center.getX() - range) >> 4; cx <= (center.getX() + range) >> 4; cx++) {
            for (int cz = (center.getZ() - range) >> 4; cz <= (center.getZ() + range) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                for (var block : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (!(block instanceof StructureBlockEntity other) || other.getMode() != StructureMode.CORNER
                            || !Objects.equals(self.getStructureName(), other.getStructureName())) continue;
                    BlockPos pos = other.getBlockPos();
                    if (Math.abs((long) pos.getX() - center.getX()) <= range && Math.abs((long) pos.getZ() - center.getZ()) <= range)
                        corners.add(pos.immutable());
                }
            }
        }
        cir.setReturnValue(corners.stream());
    }
}
