package mc.basalt.client.system.modules.tweaks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Geometry shared by placement and breaking; coordinates stay relative to a burst's first action. */
public final class PlacementPolicy {
    private PlacementPolicy() { }

    public static boolean allows(BlockPos pos, Direction face, BlockPos origin, Direction firstFace,
                                 String mode, int grid, int height) {
        if (origin == null || firstFace == null) return true;
        long x = (long) pos.getX() - origin.getX(), y = (long) pos.getY() - origin.getY(), z = (long) pos.getZ() - origin.getZ();
        if (grid > 1 && (x % grid != 0 || y % grid != 0 || z % grid != 0)) return false;
        long normal = firstFace.getAxis() == Direction.Axis.X ? x : firstFace.getAxis() == Direction.Axis.Y ? y : z;
        long a = firstFace.getAxis() == Direction.Axis.X ? y : x;
        long b = firstFace.getAxis() == Direction.Axis.Z ? y : z;
        return switch (mode) {
            case "Face" -> face == firstFace;
            case "Plane" -> normal == 0;
            case "Column" -> a == 0 && b == 0;
            case "Line" -> normal == 0 && (a == 0 || b == 0);
            case "Diagonal" -> normal == 0 && Math.abs(a) == Math.abs(b);
            case "Layer" -> height == 0 || height > 0 && y >= 0 && y < height || height < 0 && y <= 0 && y > height;
            default -> true;
        };
    }

    public static BlockPos[] selection(String value) {
        try {
            String[] corners = value.trim().split(";");
            if (corners.length != 2) return null;
            return new BlockPos[]{point(corners[0]), point(corners[1])};
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static BlockPos point(String value) {
        String[] parts = value.trim().split("[,\\s]+");
        if (parts.length != 3) throw new IllegalArgumentException("Three coordinates required");
        return new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
    }

    public static boolean inside(BlockPos pos, BlockPos[] box) {
        return box != null && pos.getX() >= Math.min(box[0].getX(), box[1].getX()) && pos.getX() <= Math.max(box[0].getX(), box[1].getX())
                && pos.getY() >= Math.min(box[0].getY(), box[1].getY()) && pos.getY() <= Math.max(box[0].getY(), box[1].getY())
                && pos.getZ() >= Math.min(box[0].getZ(), box[1].getZ()) && pos.getZ() <= Math.max(box[0].getZ(), box[1].getZ());
    }
}
