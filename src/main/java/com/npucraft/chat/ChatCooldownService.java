package com.npucraft.chat;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ChatCooldownService {
    private final ConcurrentHashMap<UUID, Long> lastSendMillis = new ConcurrentHashMap<>();

    public void clear(UUID playerId) {
        if (playerId != null) {
            lastSendMillis.remove(playerId);
        }
    }

    /**
     * @return milliseconds until the player may send again, or 0 if the cooldown has passed or never sent.
     */
    public long millisRemaining(UUID playerId, int cooldownSeconds) {
        if (cooldownSeconds <= 0 || playerId == null) {
            return 0;
        }
        long cooldownMillis = cooldownSeconds * 1000L;
        Long last = lastSendMillis.get(playerId);
        if (last == null) {
            return 0;
        }
        long elapsed = System.currentTimeMillis() - last;
        if (elapsed >= cooldownMillis) {
            return 0;
        }
        return cooldownMillis - elapsed;
    }

    public void markSent(UUID playerId) {
        if (playerId != null) {
            lastSendMillis.put(playerId, System.currentTimeMillis());
        }
    }
}
