package mc.basalt.client.system.modules.movement;

import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Wing eligibility and velocity planning; movement still goes through vanilla entity collisions. */
public final class ElytraFlightPolicy {
    private ElytraFlightPolicy() {
    }

    public static boolean usableWings(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.ELYTRA) && ElytraItem.isFlyEnabled(stack);
    }

    public static boolean screenAllowed(boolean noScreen, boolean inventoryScreen, boolean paused) {
        return !paused && (noScreen || inventoryScreen);
    }

    /** Forward/right input is normalized horizontally; vertical speed has its own independent limit. */
    public static Vec3 level(double forward, double right, double vertical, float yaw,
                             double speed, double verticalSpeed) {
        double length = Math.max(1.0, Math.hypot(forward, right));
        double angle = Math.toRadians(yaw);
        // Facing south (+Z), the player's right points west (-X).
        double x = (-right * Math.cos(angle) - forward * Math.sin(angle)) / length;
        double z = (forward * Math.cos(angle) - right * Math.sin(angle)) / length;
        return new Vec3(x * speed, Math.max(-1, Math.min(1, vertical)) * verticalSpeed, z * speed);
    }

    /** Limit the change in the entire velocity vector, keeping turns and braking gradual. */
    public static Vec3 glide(Vec3 current, float yaw, float pitch, double speed, double acceleration, boolean brake) {
        double heading = Math.toRadians(yaw);
        double tilt = Math.toRadians(Math.max(-90, Math.min(90, pitch)));
        Vec3 target = brake ? Vec3.ZERO : new Vec3(-Math.sin(heading) * Math.cos(tilt),
                -Math.sin(tilt), Math.cos(heading) * Math.cos(tilt)).scale(speed);
        Vec3 change = target.subtract(current);
        double distance = change.length();
        return distance <= acceleration ? target : current.add(change.scale(acceleration / distance));
    }
}
