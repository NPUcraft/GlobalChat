package com.npucraft.chat;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ChannelStateService {
    private final Map<UUID, String> activeChannelByPlayer = new ConcurrentHashMap<>();
    /** Players waiting for a backend connection before {@code auto-on-join} can be applied (allowed-servers gate). */
    private final Set<UUID> autoJoinPending = ConcurrentHashMap.newKeySet();

    public String activeChannelId(UUID playerId) {
        return activeChannelByPlayer.get(playerId);
    }

    public boolean isEnabled(UUID playerId) {
        return activeChannelByPlayer.containsKey(playerId);
    }

    public boolean toggle(UUID playerId, String channelIdWhenEnabling) {
        if (activeChannelByPlayer.remove(playerId) != null) {
            autoJoinPending.remove(playerId);
            return false;
        }
        autoJoinPending.remove(playerId);
        activeChannelByPlayer.put(playerId, channelIdWhenEnabling);
        return true;
    }

    public void markAutoJoinPending(UUID playerId) {
        if (playerId != null) {
            autoJoinPending.add(playerId);
        }
    }

    public void clearAutoJoinPending(UUID playerId) {
        if (playerId != null) {
            autoJoinPending.remove(playerId);
        }
    }

    public boolean isAutoJoinPending(UUID playerId) {
        return playerId != null && autoJoinPending.contains(playerId);
    }

    public void enable(UUID playerId, String channelId) {
        if (playerId != null) {
            autoJoinPending.remove(playerId);
        }
        activeChannelByPlayer.put(playerId, channelId);
    }

    public void disable(UUID playerId) {
        if (playerId != null) {
            autoJoinPending.remove(playerId);
        }
        activeChannelByPlayer.remove(playerId);
    }

    public void remove(UUID playerId) {
        if (playerId != null) {
            autoJoinPending.remove(playerId);
        }
        activeChannelByPlayer.remove(playerId);
    }
}
