/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagNetworkSerialization;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(TagNetworkSerialization.NetworkPayload.class)
public interface NetworkTagSessionAccess {
    @Accessor("tags") Map<ResourceLocation, IntList> basalt$sessionsTags();
}
