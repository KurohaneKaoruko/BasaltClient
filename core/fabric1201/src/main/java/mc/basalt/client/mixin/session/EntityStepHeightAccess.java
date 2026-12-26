/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Entity.class)
public interface EntityStepHeightAccess {
    @Accessor("maxUpStep")
    float basalt$stepHeight();

    @Accessor("maxUpStep")
    void basalt$stepHeight(float value);
}
