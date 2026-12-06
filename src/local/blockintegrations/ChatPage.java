package local.blockintegrations;

import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

record ChatPage(int number, int total, int from, int to) {
    static ChatPage of(int requested, int count, int limit) {
        int total = Math.max(1, Math.ceilDiv(count, limit));
        int number = Math.clamp(requested, 1, total);
        int from = (number - 1) * limit;
        return new ChatPage(number, total, from, from + Math.min(limit, count - from));
    }

    void links(BlockIntegrations plugin, CommandSender sender, String command) {
        if (total == 1) return;
        Component line = Component.text(number + "/" + total);
        if (number > 1) line = line.append(Component.space()).append(link(plugin, sender, command, number - 1, "dashboard.previous"));
        if (number < total) line = line.append(Component.space()).append(link(plugin, sender, command, number + 1, "dashboard.next"));
        plugin.core().compat().platform().sendMessage(sender, line);
    }

    private Component link(BlockIntegrations plugin, CommandSender sender, String command, int page, String key) {
        String target = command + " " + page;
        return sender instanceof Player ? plugin.core().message().chat().command(plugin.lang().plain(sender, key), target, target)
                : Component.text(target);
    }
}
