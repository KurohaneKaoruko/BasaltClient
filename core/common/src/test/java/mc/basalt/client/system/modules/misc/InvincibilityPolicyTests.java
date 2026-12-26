package mc.basalt.client.system.modules.misc;

import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.Setting;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import static mc.basalt.client.system.modules.misc.InvincibilityPolicy.DISABLED;

public final class InvincibilityPolicyTests {
    private static int checks;

    public static void main(String[] args) {
        var all = new InvincibilityPolicy(3, 32.5, false, 40, true, true, false, 2);
        check(all.forOwner(false, true, true) == all && all.invulnerable(), "Private integrated owner is eligible");
        check(all.forOwner(true, true, true) == DISABLED, "Publishing to LAN deactivates every feature");
        check(all.forOwner(false, false, true) == DISABLED, "Non-owner players are ineligible");
        check(all.forOwner(false, true, false) == DISABLED, "Name alone cannot grant owner privileges");
        check(!DISABLED.invulnerable() && !DISABLED.shouldSetHealth(3) && DISABLED.maxHealth() == 0
                && !DISABLED.protectsWithTotem(true) && DISABLED.scaleDamage(3) == 3, "No effects by default");
        check(all.shouldSetHealth(0) && all.shouldSetHealth(2) && !all.shouldSetHealth(3),
                "One-shot health applies on spawn and edits, without continuous healing");
        check(all.cappedHealth(20) == 20 && all.cappedHealth(40) == 32.5f, "Target respects the effective cap");
        var locked = new InvincibilityPolicy(3, 4, true, 0, false, true, true, 1);
        check(locked.shouldSetHealth(3) && !locked.invulnerable(), "Health lock is independent of immunity");
        check(locked.protectsWithTotem(true) && !locked.protectsWithTotem(false), "Optional hand requirement");
        check(all.protectsWithTotem(false) && all.protectsWithTotem(true), "Virtual and held totems both work");
        check(all.scaleDamage(3) == 6 && all.scaleDamage(0.25f) == 0.5f, "Attack multiplier preserves fractions");
        check(all.scaleDamage(Float.MAX_VALUE) == Float.MAX_VALUE && all.scaleDamage(-1) == -1
                && Float.isNaN(all.scaleDamage(Float.NaN)), "Damage does not overflow or convert invalid inputs");
        settings();
        attributes();
        System.out.println("Invincibility policy checks passed: " + checks);
    }

    private static void settings() {
        Invincibility module = new Invincibility();
        check(module.getCategory() == Category.Misc && !module.isEnabled(), "Opt-in Misc module");
        check(module.getSettings().stream().filter(s -> s instanceof BooleanSetting).noneMatch(s -> (boolean) s.get()),
                "Every feature starts off");
        for (String[] pair : new String[][]{{"修改当前生命", "目标生命值"}, {"修改当前生命", "持续锁定生命"},
                {"自定义生命上限", "基础生命上限"}, {"攻击增强", "攻击伤害倍率"}, {"无限图腾", "需要手持图腾"}}) {
            BooleanSetting parent = (BooleanSetting) setting(module, pair[0]);
            Setting<?> child = setting(module, pair[1]);
            check(!child.isVisible(), "Hidden until enabled: " + pair[1]);
            parent.set(true);
            check(child.isVisible(), "Visible when enabled: " + pair[1]);
            parent.reset();
        }
        DoubleSetting boost = (DoubleSetting) setting(module, "攻击伤害倍率");
        check(boost.get() == 2 && boost.getMin() == 1 && boost.getMax() == 10, "Default double damage, bounded slider");
    }

    private static Setting<?> setting(Invincibility module, String label) {
        return module.getSettings().stream().filter(s -> s.getName().startsWith(label + " / ")).findFirst().orElseThrow();
    }

    private static void attributes() {
        AttributeInstance maximum = new AttributeInstance(Attributes.MAX_HEALTH, ignored -> { });
        maximum.setBaseValue(20);
        maximum.addPermanentModifier(new AttributeModifier(ResourceLocation.fromNamespaceAndPath("test", "bonus"),
                4, AttributeModifier.Operation.ADD_VALUE));
        var saved = maximum.save();
        Invincibility.updateMaximum(maximum, 40);
        Invincibility.updateMaximum(maximum, 40);
        check(maximum.getValue() == 44 && maximum.getBaseValue() == 20 && maximum.save().equals(saved),
                "Temporary health does not stack or alter saved attributes");
        maximum.setBaseValue(26);
        Invincibility.updateMaximum(maximum, 40);
        check(maximum.getValue() == 44, "Changes to the underlying base are accounted for");
        Invincibility.updateMaximum(maximum, 10);
        check(maximum.getValue() == 14, "Supports lowering the base without cancelling other modifiers");
        Invincibility.updateMaximum(maximum, 0);
        check(maximum.getValue() == 30 && maximum.getModifiers().size() == 1, "Only Basalt's own modifier is removed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
