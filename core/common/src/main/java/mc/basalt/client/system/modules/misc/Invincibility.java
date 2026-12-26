package mc.basalt.client.system.modules.misc;

import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static mc.basalt.client.system.modules.misc.InvincibilityPolicy.DISABLED;

public final class Invincibility extends Module {
    private static final ResourceLocation MAX_HEALTH_ID = ResourceLocation.fromNamespaceAndPath("basalt", "invincibility_health");
    private static volatile InvincibilityPolicy current = DISABLED;
    private long healthRequest;

    private final BooleanSetting customHealth = new BooleanSetting(
            "修改当前生命 / Set health", false, null, ignored -> requestHealth());
    private final DoubleSetting targetHealth = new DoubleSetting(
            "目标生命值 / Target health", 20, 0.5, 1024, 0.5, customHealth::get, ignored -> requestHealth());
    private final BooleanSetting lockHealth = new BooleanSetting(
            "持续锁定生命 / Lock health", false, customHealth::get, ignored -> publish());
    private final BooleanSetting customMaxHealth = new BooleanSetting(
            "自定义生命上限 / Custom max health", false, null, ignored -> publish());
    private final DoubleSetting maxHealth = new DoubleSetting(
            "基础生命上限 / Base max health", 40, 1, 1024, 1, customMaxHealth::get, ignored -> publish());
    private final BooleanSetting invulnerable = new BooleanSetting(
            "完全免伤 / No damage", false, null, ignored -> publish());
    private final BooleanSetting infiniteTotem = new BooleanSetting(
            "无限图腾 / Infinite totems", false, null, ignored -> publish());
    private final BooleanSetting requireTotem = new BooleanSetting(
            "需要手持图腾 / Require held totem", false, infiniteTotem::get, ignored -> publish());
    private final BooleanSetting multiplyDamage = new BooleanSetting(
            "攻击增强 / Boost attacks", false, null, ignored -> publish());
    private final DoubleSetting damageMultiplier = new DoubleSetting(
            "攻击伤害倍率 / Damage multiplier", 2, 1, 10, 0.1, multiplyDamage::get, ignored -> publish());

    public Invincibility() {
        super("Invincibility", "无敌模式", "仅限未开放局域网的单人房主。右键选择生命值、完全免伤、无限图腾或攻击增强。", Category.Misc);
        addSetting(invulnerable);
        addSetting(infiniteTotem);
        addSetting(requireTotem);
        addSetting(customMaxHealth);
        addSetting(maxHealth);
        addSetting(customHealth);
        addSetting(targetHealth);
        addSetting(lockHealth);
        addSetting(multiplyDamage);
        addSetting(damageMultiplier);
    }

    @Override
    public void onEnable() {
        requestHealth();
    }

    @Override
    public void onDisable() {
        current = DISABLED;
    }

    private void requestHealth() {
        // A toggle while paused must reapply the value, but changing attack settings must not heal the player.
        healthRequest++;
        publish();
    }

    private void publish() {
        if (!isEnabled()) return;
        current = new InvincibilityPolicy(customHealth.get() ? healthRequest : 0, targetHealth.get(), lockHealth.get(),
                customMaxHealth.get() ? maxHealth.get() : 0, invulnerable.get(), infiniteTotem.get(), requireTotem.get(),
                multiplyDamage.get() ? damageMultiplier.get() : 1);
    }

    private static InvincibilityPolicy forPlayer(ServerPlayer player, InvincibilityPolicy state) {
        if (state == DISABLED || !(player.level().getServer() instanceof IntegratedServer server)) return DISABLED;
        var profile = server.getSingleplayerProfile();
        return state.forOwner(server.isPublished(), server.isSingleplayerOwner(player.getGameProfile()),
                profile != null && player.getUUID().equals(profile.getId()) && server.getPlayerList().getPlayer(player.getUUID()) == player);
    }

    public static boolean preventsDamage(ServerPlayer player) {
        InvincibilityPolicy state = current;
        return state.invulnerable() && forPlayer(player, state).invulnerable();
    }

    public static float scaleDamage(LivingEntity victim, DamageSource source, float amount) {
        InvincibilityPolicy state = current;
        if (state.damageMultiplier() == 1 || !(source.getEntity() instanceof ServerPlayer attacker)
                || attacker == victim || source.is(DamageTypes.THORNS)) return amount;
        if (source.getDirectEntity() != attacker && !(source.getDirectEntity() instanceof Projectile)
                && !source.is(DamageTypeTags.IS_PROJECTILE)) return amount;
        return forPlayer(attacker, state).scaleDamage(amount);
    }

    public static ItemStack totemForCheck(ServerPlayer player, ItemStack held) {
        InvincibilityPolicy state = current;
        if (!state.infiniteTotem()) return held;
        boolean totem = held.is(Items.TOTEM_OF_UNDYING);
        if (!forPlayer(player, state).protectsWithTotem(totem)) return held;
        // Let vanilla run its death-protection logic and consume only a temporary stack.
        return totem ? held.copy() : new ItemStack(Items.TOTEM_OF_UNDYING);
    }

    public static InvincibilityPolicy syncHealth(ServerPlayer player, InvincibilityPolicy previous) {
        InvincibilityPolicy state = current;
        if (state.healthRequest() == 0 && state.maxHealth() == 0 && previous.maxHealth() == 0) return DISABLED;
        state = player.isDeadOrDying() ? DISABLED : forPlayer(player, state);
        if (state.maxHealth() > 0 || previous.maxHealth() > 0) {
            AttributeInstance maximum = player.getAttribute(Attributes.MAX_HEALTH);
            if (maximum != null) updateMaximum(maximum, state.maxHealth());
            if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
        }
        if (state.shouldSetHealth(previous.healthRequest())) {
            float target = state.cappedHealth(player.getMaxHealth());
            if (player.getHealth() != target) player.setHealth(target);
        }
        return state;
    }

    static void updateMaximum(AttributeInstance maximum, double target) {
        // Keep the saved base value and other mods' modifiers intact, including changes while enabled.
        AttributeModifier existing = maximum.getModifier(MAX_HEALTH_ID);
        double offset = target > 0 ? target - maximum.getBaseValue() : 0;
        if (existing != null && existing.amount() != offset) {
            maximum.removeModifier(MAX_HEALTH_ID);
            existing = null;
        }
        if (existing == null && offset != 0) {
            maximum.addTransientModifier(new AttributeModifier(MAX_HEALTH_ID, offset, AttributeModifier.Operation.ADD_VALUE));
        }
    }
}
