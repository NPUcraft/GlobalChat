package com.npucraft.config;

import java.util.List;
import java.util.Locale;

public record ChatChannelDefinition(
    String id,
    String format,
    List<String> allowedServers,
    boolean deliverToOptedOutPlayers
) {
    public ChatChannelDefinition {
        allowedServers = allowedServers != null ? List.copyOf(allowedServers) : List.of();
    }

    /**
     * Channel-level allow list (lowercase server names). When empty, any backend may use this channel;
     * when non-empty, the player must be on one of these servers.
     */
    public boolean allowsServer(String serverName) {
        if (allowedServers.isEmpty()) {
            return true;
        }
        if (serverName == null || serverName.isBlank()) {
            return false;
        }
        return allowedServers.contains(serverName.trim().toLowerCase(Locale.ROOT));
    }
}
