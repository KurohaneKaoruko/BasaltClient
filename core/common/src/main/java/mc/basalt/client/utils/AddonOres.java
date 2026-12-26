package mc.basalt.client.utils;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Resolve addon identifiers once after block registration, never in a chunk render or mining loop. */
public final class AddonOres {
    private static volatile Set<Block> ores = Set.of();

    private AddonOres() { }

    public static synchronized void register(Predicate<ResourceLocation> matches) {
        Set<Block> result = new HashSet<>(ores);
        for (Block block : BuiltInRegistries.BLOCK) {
            if (matches.test(BuiltInRegistries.BLOCK.getKey(block))) result.add(block);
        }
        ores = Set.copyOf(result);
    }

    public static boolean contains(Block block) { return ores.contains(block); }
}
