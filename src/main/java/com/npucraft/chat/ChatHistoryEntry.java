package com.npucraft.chat;

public record ChatHistoryEntry(
    long timeMillis,
    String channelId,
    String playerName,
    String rawMessage,
    String serverName,
    long ping,
    String uuid,
    String replyToName
) {
}
