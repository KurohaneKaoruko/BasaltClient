package mc.basalt.client.system.modules.render;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * 26.3：名牌改为 Gizmo 文本（世界坐标、引擎公告板、透视可见），不再手写矩阵与 drawInBatch。
 */
public class Nametags extends Module {
    private final DoubleSetting scale = new DoubleSetting("缩放", 1.0, 0.5, 3.0, 0.1);
    private final BooleanSetting showHealth = new BooleanSetting("显示血量", true);
    private final BooleanSetting showDistance = new BooleanSetting("显示距离", false);
    private final BooleanSetting showMobs = new BooleanSetting("显示怪物", false);

    public Nametags() {
        super("Nametags", "名牌显示", "放大并透过墙壁显示实体名牌与血量。", Category.Render);
        addSetting(scale);
        addSetting(showHealth);
        addSetting(showDistance);
        addSetting(showMobs);
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == mc.player || !entity.isAlive()) {
                continue;
            }

            boolean isPlayer = entity instanceof Player;
            if (!isPlayer && !(showMobs.get() && entity instanceof Monster)) {
                continue;
            }

            Vec3 pos = entity.position();
            float textScale = 0.02f * scale.get().floatValue();
            Vec3 base = new Vec3(pos.x, pos.y + entity.getBbHeight() + 0.4, pos.z);

            String name = entity.getDisplayName().getString();
            TextGizmo.Style style = TextGizmo.Style.forColorAndCentered(0xFFFFFFFF).withScale(textScale);
            Gizmos.billboardText(name, base, style).setAlwaysOnTop();

            Vec3 linePos = base.add(0, 0.25 * textScale * 20, 0);

            if (showHealth.get() && entity instanceof LivingEntity living) {
                float health = living.getHealth();
                float max = Math.max(1.0f, living.getMaxHealth());
                String hp = String.format("%.0f / %.0f HP", health, max);
                Gizmos.billboardText(hp, linePos, TextGizmo.Style.forColorAndCentered(healthColor(health / max)).withScale(textScale)).setAlwaysOnTop();
                linePos = linePos.add(0, 0.25 * textScale * 20, 0);
            }

            if (showDistance.get()) {
                String dist = String.format("%.1fm", mc.player.distanceTo(entity));
                Gizmos.billboardText(dist, linePos, TextGizmo.Style.forColorAndCentered(0xFFB0B0B0).withScale(textScale)).setAlwaysOnTop();
            }
        }
    }

    private int healthColor(float fraction) {
        fraction = Math.max(0.0f, Math.min(1.0f, fraction));
        if (fraction > 0.5f) {
            // 绿 → 黄
            float t = (fraction - 0.5f) * 2.0f;
            int r = (int) (0xE0 * (1.0f - t));
            return 0xFF000000 | (r << 16) | (0xCC << 8) | 0x44;
        }
        // 黄 → 红
        float t = fraction * 2.0f;
        int g = (int) (0xCC * t);
        return 0xFF000000 | (0xE0 << 16) | (g << 8) | 0x44;
    }
}
