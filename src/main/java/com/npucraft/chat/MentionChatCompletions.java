package com.npucraft.chat;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;

/**
 * Registers chat tab-completion entries for mentioning online players.
 * <p>
 * Uses {@link Player#setCustomChatCompletions} so the list can be restored after backends send
 * their own completion packets (which would otherwise wipe prior {@code addCustomChatCompletions} data).
 */
public final class MentionChatCompletions {
    private MentionChatCompletions() {
    }

    /** Full resync for every connected player (e.g. plugin load, player join). */
    public static void syncAllViewers(ProxyServer server, Logger logger) {
        if (server == null) {
            return;
        }
        for (Player viewer : server.getAllPlayers()) {
            syncViewer(viewer, server, logger);
        }
    }

    public static void onPlayerJoin(Player joined, ProxyServer server, Logger logger) {
        if (joined == null || server == null) {
            return;
        }
        syncAllViewers(server, logger);
    }

    public static void onPlayerQuit(Player left, ProxyServer server, Logger logger) {
        if (left == null || server == null) {
            return;
        }
        UUID leftId = left.getUniqueId();
        for (Player viewer : server.getAllPlayers()) {
            if (viewer.getUniqueId().equals(leftId)) {
                continue;
            }
            syncViewer(viewer, server, logger);
        }
    }

    public static void syncViewer(Player viewer, ProxyServer server, Logger logger) {
        if (viewer == null || server == null) {
            return;
        }
        List<String> completions = buildCompletionList(server, viewer.getUniqueId());
        safeSet(viewer, completions, logger);
    }

    private static List<String> buildCompletionList(ProxyServer server, UUID viewerId) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (Player p : server.getAllPlayers()) {
            if (p.getUniqueId().equals(viewerId)) {
                continue;
            }
            String name = p.getUsername();
            if (name == null || name.isBlank()) {
                continue;
            }
            set.add("@" + name);
            set.add(name);
        }
        return List.copyOf(set);
    }

    private static void safeSet(Player player, List<String> completions, Logger logger) {
        try {
            player.setCustomChatCompletions(completions);
        } catch (Throwable t) {
            if (logger != null) {
                logger.debug(
                    "[GlobalChat] setCustomChatCompletions failed for {}: {}",
                    player.getUsername(),
                    t.toString()
                );
            }
        }
    }
}
