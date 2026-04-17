package com.npucraft.chat;

import com.npucraft.GlobalChatServices;
import com.npucraft.PermissionKeys;
import com.npucraft.config.ChatChannelDefinition;
import com.npucraft.config.ConfigManager.PluginConfig;
import com.npucraft.i18n.LanguageService;
import com.npucraft.util.PermissionUtil;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

public final class GlobalChatDispatchService {
    private final ProxyServer proxyServer;
    private final GlobalChatServices services;
    private final Logger logger;

    public GlobalChatDispatchService(ProxyServer proxyServer, GlobalChatServices services, Logger logger) {
        this.proxyServer = proxyServer;
        this.services = services;
        this.logger = logger;
    }

    public enum Result {
        SKIPPED_NOT_IN_CHANNEL,
        SKIPPED_NOT_READY,
        SKIPPED_SERVER_NOT_ALLOWED,
        FAILED_EMPTY,
        FAILED_TOO_LONG,
        FAILED_NO_PERMISSION,
        FAILED_COOLDOWN,
        SUCCESS
    }

    /**
     * @param replyToName optional display name for {@code {reply_to}} in templates.
     */
    public Result send(Player player, String rawMessage, String replyToName) {
        return send(player, rawMessage, replyToName, false);
    }

    /**
     * @param replyToName optional display name for {@code {reply_to}} in templates.
     * @param skipSenderServerRecipients when true, do not deliver to players on sender's backend server.
     *                                   Useful when forwarded backend chat cannot be suppressed.
     */
    public Result send(Player player, String rawMessage, String replyToName, boolean skipSenderServerRecipients) {
        PluginConfig config = services.config();
        LanguageService language = services.language();
        MessageFormatter formatter = services.formatter();
        if (config == null || language == null || formatter == null) {
            return Result.SKIPPED_NOT_READY;
        }

        ChannelStateService channelState = services.channelState();
        UUID playerId = player.getUniqueId();
        String activeChannelId = channelState.activeChannelId(playerId);
        if (activeChannelId == null) {
            return Result.SKIPPED_NOT_IN_CHANNEL;
        }

        ChatChannelDefinition channelDef = config.channelById(activeChannelId);
        if (channelDef == null) {
            channelState.disable(playerId);
            return Result.SKIPPED_NOT_IN_CHANNEL;
        }

        String message = rawMessage;
        if (message == null || message.isBlank()) {
            return Result.FAILED_EMPTY;
        }

        int maxLen = config.chat().maxMessageLength();
        if (message.codePointCount(0, message.length()) > maxLen) {
            player.sendMessage(formatter.deserialize(language.get("chat.message-too-long")));
            return Result.FAILED_TOO_LONG;
        }

        String sendPerm = PermissionKeys.sendPermissionForChannel(channelDef.id());
        if (!PermissionUtil.has(player, sendPerm)) {
            player.sendMessage(formatter.deserialize(language.get("chat.no-permission")));
            return Result.FAILED_NO_PERMISSION;
        }

        String serverName = player.getCurrentServer()
            .map(connection -> connection.getServerInfo().getName())
            .orElse("unknown");
        if (!channelDef.allowsServer(serverName)) {
            // 玩家仍处于“全局频道开启”状态，但当前子服不在白名单内；
            // 提示并阻止消息落到后端普通聊天，避免产生误会或信息泄漏。
            player.sendMessage(formatter.deserialize(language.get("chat.server-not-allowed")));
            return Result.SKIPPED_SERVER_NOT_ALLOWED;
        }

        int cooldownSec = config.chat().cooldownSeconds();
        if (cooldownSec > 0 && !PermissionUtil.has(player, PermissionKeys.BYPASS_COOLDOWN)) {
            long remainMs = services.chatCooldown().millisRemaining(playerId, cooldownSec);
            if (remainMs > 0) {
                int seconds = (int) Math.ceil(remainMs / 1000.0);
                String tip = language.get("chat.cooldown-wait").replace("{seconds}", String.valueOf(seconds));
                player.sendMessage(formatter.deserialize(tip));
                return Result.FAILED_COOLDOWN;
            }
        }

        MessageFormatter.MentionBuild mentionBuild = formatter.buildMessageWithMentions(
            message,
            proxyServer.getAllPlayers(),
            config.chat().mentionHighlights()
        );

        Component line = formatter.formatPlayerChat(
            config,
            channelDef,
            player.getUsername(),
            mentionBuild.fragment(),
            serverName,
            player.getPing(),
            player.getUniqueId().toString(),
            replyToName,
            player
        );

        List<Player> recipients = new ArrayList<>();
        for (Player recipient : proxyServer.getAllPlayers()) {
            String recipientActive = channelState.activeChannelId(recipient.getUniqueId());
            boolean recipientInSameChannel = recipientActive != null && recipientActive.equalsIgnoreCase(channelDef.id());
            boolean recipientOptedOut = recipientActive == null;
            if (!recipientInSameChannel && !(recipientOptedOut && channelDef.deliverToOptedOutPlayers())) {
                continue;
            }
            String recipientServer = recipient.getCurrentServer()
                .map(c -> c.getServerInfo().getName())
                .orElse("unknown");
            if (skipSenderServerRecipients && recipientServer.equalsIgnoreCase(serverName)) {
                continue;
            }
            if (channelDef.allowsServer(recipientServer)) {
                recipient.sendMessage(line);
                recipients.add(recipient);
            }
        }

        if (config.chat().mentionPingSound() && !mentionBuild.mentionedIds().isEmpty()) {
            Sound ping = Sound.sound(
                Key.key("entity.experience_orb.pickup"),
                Sound.Source.MASTER,
                1f,
                1.2f
            );
            for (UUID mentionedId : mentionBuild.mentionedIds()) {
                if (mentionedId.equals(playerId)) {
                    continue;
                }
                Player target = proxyServer.getPlayer(mentionedId).orElse(null);
                if (target != null) {
                    target.playSound(ping);
                }
            }
        }

        int histCap = config.chat().historyMaxEntries();
        if (histCap > 0) {
            services.history().record(
                new ChatHistoryEntry(
                    System.currentTimeMillis(),
                    channelDef.id(),
                    player.getUsername(),
                    message,
                    serverName,
                    player.getPing(),
                    player.getUniqueId().toString(),
                    blankToNull(replyToName)
                ),
                histCap
            );
        }

        if (cooldownSec > 0 && !PermissionUtil.has(player, PermissionKeys.BYPASS_COOLDOWN)) {
            services.chatCooldown().markSent(playerId);
        }

        if (config.chat().logPlayerMessagesToConsole()) {
            logToVelocityConsole(
                player.getUsername(),
                channelDef.id(),
                config.chat().resolveServerDisplayName(serverName),
                message
            );
        }

        return Result.SUCCESS;
    }

    private static String blankToNull(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        return s.trim();
    }

    public static boolean shouldSuppressForwardedChat(Result result) {
        return switch (result) {
            case FAILED_EMPTY,
                 FAILED_TOO_LONG,
                 FAILED_NO_PERMISSION,
                 FAILED_COOLDOWN,
                 SKIPPED_SERVER_NOT_ALLOWED,
                 SUCCESS -> true;
            default -> false;
        };
    }

    private void logToVelocityConsole(String playerName, String channelId, String serverName, String message) {
        if (logger == null) {
            return;
        }
        logger.info("[GlobalChat] [channel={}] [{}@{}] {}", channelId, playerName, serverName, message);
    }
}
