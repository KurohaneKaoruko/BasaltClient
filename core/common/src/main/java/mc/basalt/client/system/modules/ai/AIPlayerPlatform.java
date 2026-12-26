package mc.basalt.client.system.modules.ai;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;

/** Version-specific construction and recipe APIs; no socket or second account is opened. */
final class AIPlayerPlatform {
    private AIPlayerPlatform() { }

    static AIPlayerEntity create(MinecraftServer server, ServerLevel level, GameProfile profile, AIPlayerActor actor) {
        AIPlayerEntity player = new AIPlayerEntity(server, level, profile, actor);
        player.connection = new ServerGamePacketListenerImpl(server, player.localConnection, player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet, PacketSendListener listener) { }
            @Override public void tick() { }
        };
        return player;
    }

    static net.minecraft.nbt.CompoundTag load(MinecraftServer server, ServerPlayer player) {
        return server.getPlayerList().load(player).orElse(null);
    }

    static boolean canReach(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        return player.canInteractWithBlock(pos, player.blockInteractionRange());
    }

    static boolean craft(ServerPlayer player, ResourceLocation id) {
        var recipe = player.server.getRecipeManager().byKey(id).orElse(null);
        if (recipe == null || !(recipe.value() instanceof net.minecraft.world.item.crafting.CraftingRecipe crafting)
                || !crafting.canCraftInDimensions(2, 2) || !player.getRecipeBook().contains(recipe)) return false;
        player.inventoryMenu.handlePlacement(false, recipe, player);
        return true;
    }

    static boolean food(ItemStack stack) {
        var food = stack.get(net.minecraft.core.component.DataComponents.FOOD);
        return food != null && food.nutrition() > 0 && food.effects().isEmpty();
    }

    static com.google.gson.JsonArray recipes(ServerPlayer player) {
        var results = new com.google.gson.JsonArray();
        int scanned = 0;
        for (var holder : player.server.getRecipeManager().getRecipes()) {
            if (++scanned > 4096 || results.size() >= 64) break;
            if (!player.getRecipeBook().contains(holder)
                    || !(holder.value() instanceof net.minecraft.world.item.crafting.CraftingRecipe recipe)
                    || !recipe.canCraftInDimensions(2, 2)) continue;
            ItemStack output = recipe.getResultItem(player.registryAccess());
            if (output.isEmpty()) continue;
            var entry = new com.google.gson.JsonObject();
            entry.addProperty("recipeId", holder.id().toString());
            entry.addProperty("resultItem", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(output.getItem()).toString());
            entry.addProperty("resultCount", output.getCount());
            entry.addProperty("supports2x2", true);
            var ingredients = new com.google.gson.JsonArray();
            for (var ingredient : recipe.getIngredients()) {
                var options = new com.google.gson.JsonArray();
                java.util.Arrays.stream(ingredient.getItems()).limit(12).forEach(stack -> options.add(
                        net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
                ingredients.add(options);
            }
            entry.add("ingredients", ingredients);
            results.add(entry);
        }
        return results;
    }
}
