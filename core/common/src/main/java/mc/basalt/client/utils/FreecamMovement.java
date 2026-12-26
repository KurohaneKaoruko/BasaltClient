package mc.basalt.client.utils;

import net.minecraft.world.phys.Vec3;

/** Pure camera movement math shared by Freecam and its regression checks. */
public final class FreecamMovement {
    private FreecamMovement() {
    }

    public static int leftImpulse(boolean left, boolean right) {
        return (left ? 1 : 0) - (right ? 1 : 0);
    }

    public static Vec3 offset(double forward, double strafe, double vertical,
                              float yaw, float pitch, boolean followView, double speed) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = followView ? Math.toRadians(pitch) : 0.0;
        double forwardX = -Math.sin(yawRadians) * Math.cos(pitchRadians);
        double forwardY = -Math.sin(pitchRadians);
        double forwardZ = Math.cos(yawRadians) * Math.cos(pitchRadians);
        double x = forward * forwardX + strafe * Math.cos(yawRadians);
        double y = forward * forwardY + vertical;
        double z = forward * forwardZ + strafe * Math.sin(yawRadians);
        double length = Math.sqrt(x * x + y * y + z * z);
        if (length > 1.0) {
            x /= length;
            y /= length;
            z /= length;
        }
        return new Vec3(x * speed, y * speed, z * speed);
    }

    public static double interpolate(double previous, double current, float tickDelta) {
        return previous + (current - previous) * tickDelta;
    }
}
