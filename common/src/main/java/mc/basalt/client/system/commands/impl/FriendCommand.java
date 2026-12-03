package mc.basalt.client.system.commands.impl;

import mc.basalt.client.system.commands.Command;
import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.system.config.FriendManager;

public final class FriendCommand extends Command {
    public FriendCommand() {
        super("friend", "管理好友列表", ".friend <add|remove|list> [玩家名]");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("list")) {
            var friends = FriendManager.get().list();
            if (friends.isEmpty()) {
                CommandManager.addChatMessage("好友列表为空。");
            } else {
                CommandManager.addChatMessage("好友列表（" + friends.size() + "）:");
                friends.forEach(friend -> CommandManager.addChatMessage(friend.name()));
            }
            return;
        }
        if (args.length != 2) {
            CommandManager.addChatMessage("用法错误: " + getSyntax());
            return;
        }

        String name = args[1];
        if (args[0].equalsIgnoreCase("add")) {
            var player = FriendManager.findOnlinePlayer(name);
            if (player == null) {
                CommandManager.addChatMessage("当前世界未找到玩家: " + name);
            } else if (FriendManager.get().add(player)) {
                CommandManager.addChatMessage("已添加好友: " + player.getGameProfile().getName());
            } else {
                CommandManager.addChatMessage("该玩家已在好友列表中。");
            }
            return;
        }
        if (args[0].equalsIgnoreCase("remove")) {
            CommandManager.addChatMessage(FriendManager.get().removeByName(name)
                    ? "已移除好友: " + name : "未找到好友: " + name);
            return;
        }
        CommandManager.addChatMessage("用法错误: " + getSyntax());
    }
}
