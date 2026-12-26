package mc.basalt.client.system.modules.ai;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

final class AIPlayerPlatform {
    private AIPlayerPlatform() { }

    static AIPlayerEntity create(MinecraftServer server, ServerLevel level, GameProfile profile, AIPlayerActor actor) {
        AIPlayerEntity player = new AIPlayerEntity(server, level, profile, actor);
        player.connection = new ServerGamePacketListenerImpl(server, player.localConnection, player) {
            @Override public void send(Packet<?> packet) { }
            @Override public void send(Packet<?> packet, PacketSendListener listener) { }
            @Override public void tick() { }
        };
        return player;
    }

    static net.minecraft.nbt.CompoundTag load(MinecraftServer server, ServerPlayer player) {
        return server.getPlayerList().load(player);
    }

    static boolean canReach(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        double reach = player.getAbilities().instabuild ? 5.0 : 4.5;
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= reach * reach;
    }

    static boolean craft(ServerPlayer player, ResourceLocation id) {
        var recipe = player.server.getRecipeManager().byKey(id).orElse(null);
        if (!(recipe instanceof net.minecraft.world.item.crafting.CraftingRecipe crafting)
                || !crafting.canCraftInDimensions(2, 2) || !player.getRecipeBook().contains(recipe)) return false;
        player.inventoryMenu.handlePlacement(false, recipe, player);
        return true;
    }

    static boolean food(ItemStack stack) {
        var food = stack.getItem().getFoodProperties();
        return food != null && food.getNutrition() > 0 && food.getEffects().isEmpty();
    }

    static com.google.gson.JsonArray recipes(ServerPlayer player) {
        var results = new com.google.gson.JsonArray();
        int scanned = 0;
        for (var id : player.server.getRecipeManager().getRecipeIds().toList()) {
            if (++scanned > 4096 || results.size() >= 64) break;
            var candidate = player.server.getRecipeManager().byKey(id).orElse(null);
            if (!(candidate instanceof net.minecraft.world.item.crafting.CraftingRecipe recipe)
                    || !player.getRecipeBook().contains(recipe) || !recipe.canCraftInDimensions(2, 2)) continue;
            ItemStack output = recipe.getResultItem(player.serverLevel().registryAccess());
            if (output.isEmpty()) continue;
            var entry = new com.google.gson.JsonObject();
            entry.addProperty("recipeId", id.toString());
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
