package mc.basalt.client.system.commands.impl;

import mc.basalt.client.system.commands.Command;
import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.system.config.WaypointManager;
import net.minecraft.core.BlockPos;

import java.util.List;

public final class WaypointCommand extends Command {
    public WaypointCommand() {
        super("waypoint", "管理按世界和维度保存的航点", ".waypoint <add 名称 [x y z]|remove 名称|list [all]>");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            usage();
            return;
        }
        switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "add" -> add(args);
            case "remove", "delete" -> remove(args);
            case "list" -> list(args);
            default -> usage();
        }
    }

    private void add(String[] args) {
        if ((args.length != 2 && args.length != 5) || mc.level == null || mc.player == null) {
            usage();
            return;
        }
        BlockPos position = mc.player.blockPosition();
        if (args.length == 5) {
            try {
                position = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]),
                        Integer.parseInt(args[4]));
            } catch (NumberFormatException exception) {
                CommandManager.addChatMessage("坐标必须是整数。用法: " + getSyntax());
                return;
            }
        }
        String dimension = mc.level.dimension().location().toString();
        String world = WaypointManager.currentWorld();
        if (world == null) {
            CommandManager.addChatMessage("当前世界尚未就绪，暂时无法保存航点。");
            return;
        }
        if (!WaypointManager.isValidName(args[1])) {
            CommandManager.addChatMessage("名称须为 1–32 个字母、数字、下划线或连字符。");
            return;
        }
        if (WaypointManager.get().list(world, dimension).stream()
                .anyMatch(waypoint -> waypoint.name().equalsIgnoreCase(args[1]))) {
            CommandManager.addChatMessage("当前世界和维度中已存在同名航点: " + args[1]);
            return;
        }
        if (WaypointManager.get().add(args[1], world, dimension, position.getX(), position.getY(), position.getZ())) {
            CommandManager.addChatMessage("已保存航点 " + args[1] + "（" + position.getX() + ", "
                    + position.getY() + ", " + position.getZ() + "）");
        } else {
            CommandManager.addChatMessage("保存航点失败，请检查客户端日志。");
        }
    }

    private void remove(String[] args) {
        if (args.length != 2 || mc.level == null) {
            usage();
            return;
        }
        String dimension = mc.level.dimension().location().toString();
        String world = WaypointManager.currentWorld();
        if (world == null) {
            CommandManager.addChatMessage("当前世界尚未就绪，暂时无法删除航点。");
            return;
        }
        if (WaypointManager.get().list(world, dimension).stream()
                .noneMatch(waypoint -> waypoint.name().equalsIgnoreCase(args[1]))) {
            CommandManager.addChatMessage("当前世界和维度未找到航点: " + args[1]);
            return;
        }
        CommandManager.addChatMessage(WaypointManager.get().remove(args[1], world, dimension)
                ? "已移除航点: " + args[1] : "删除航点失败，请检查客户端日志。");
    }

    private void list(String[] args) {
        if (args.length > 2 || args.length == 2 && !args[1].equalsIgnoreCase("all")) {
            usage();
            return;
        }
        if (args.length == 1 && mc.level == null) {
            CommandManager.addChatMessage("当前没有可用维度；可使用 .waypoint list all 查看全部航点。");
            return;
        }
        String world = mc.level == null ? null : WaypointManager.currentWorld();
        String currentDimension = mc.level == null ? null : mc.level.dimension().location().toString();
        List<WaypointManager.Waypoint> waypoints = args.length == 2
                ? WaypointManager.get().list()
                : WaypointManager.get().list(world, currentDimension);
        if (waypoints.isEmpty()) {
            CommandManager.addChatMessage("没有已保存的航点。");
            return;
        }
        CommandManager.addChatMessage("航点（" + waypoints.size() + "）:");
        for (WaypointManager.Waypoint waypoint : waypoints) {
            String scope = args.length == 2 ? " [" + waypoint.world() + " / " + waypoint.dimension() + "]" : "";
            CommandManager.addChatMessage(waypoint.name() + scope + " — "
                    + waypoint.x() + ", " + waypoint.y() + ", " + waypoint.z());
        }
    }

    private void usage() {
        CommandManager.addChatMessage("用法: " + getSyntax());
    }
}
