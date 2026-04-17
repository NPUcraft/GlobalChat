package com.npucraft.chat;

import com.npucraft.config.ChatChannelDefinition;
import com.npucraft.config.ConfigManager.PluginConfig;
import com.npucraft.integration.MiniPlaceholdersHook;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.pointer.Pointered;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.slf4j.Logger;

public final class MessageFormatter {
    private static final String PROXY_PLACEHOLDER_TEXT = "proxy";

    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final Logger logger;
    private final ProxyServer proxyServer;

    public MessageFormatter() {
        this(null, null);
    }

    public MessageFormatter(Logger logger) {
        this(logger, null);
    }

    public MessageFormatter(Logger logger, ProxyServer proxyServer) {
        this.logger = logger;
        this.proxyServer = proxyServer;
    }

    public record MentionBuild(String fragment, Set<UUID> mentionedIds) {
        public MentionBuild {
            fragment = fragment != null ? fragment : "";
            mentionedIds = mentionedIds != null ? Set.copyOf(mentionedIds) : Set.of();
        }
    }

    public MentionBuild buildMessageWithMentions(
        String rawMessage,
        Collection<com.velocitypowered.api.proxy.Player> onlinePlayers,
        boolean enabled
    ) {
        if (!enabled || rawMessage == null || rawMessage.isEmpty()) {
            return new MentionBuild(miniMessage.escapeTags(rawMessage != null ? rawMessage : ""), Set.of());
        }
        Map<String, com.velocitypowered.api.proxy.Player> byLower = new HashMap<>();
        for (com.velocitypowered.api.proxy.Player p : onlinePlayers) {
            if (p != null && p.getUsername() != null) {
                byLower.put(p.getUsername().toLowerCase(Locale.ROOT), p);
            }
        }
        Set<UUID> mentioned = new HashSet<>();
        String fragment = buildMentionFragment(rawMessage, byLower, mentioned);
        return new MentionBuild(fragment, mentioned);
    }

    private String buildMentionFragment(
        String raw,
        Map<String, com.velocitypowered.api.proxy.Player> byLower,
        Set<UUID> mentioned
    ) {
        StringBuilder out = new StringBuilder(raw.length() + 16);
        int i = 0;
        while (i < raw.length()) {
            int at = raw.indexOf('@', i);
            if (at < 0) {
                out.append(miniMessage.escapeTags(raw.substring(i)));
                break;
            }
            out.append(miniMessage.escapeTags(raw.substring(i, at)));
            int nameStart = at + 1;
            if (nameStart >= raw.length()) {
                out.append(miniMessage.escapeTags("@"));
                break;
            }
            int end = nameStart;
            while (end < raw.length()) {
                char c = raw.charAt(end);
                boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '_';
                if (!ok) {
                    break;
                }
                end++;
                if (end - nameStart > 16) {
                    break;
                }
            }
            if (end == nameStart) {
                out.append(miniMessage.escapeTags("@"));
                i = at + 1;
                continue;
            }
            String namePart = raw.substring(nameStart, end);
            com.velocitypowered.api.proxy.Player target = byLower.get(namePart.toLowerCase(Locale.ROOT));
            if (target != null) {
                String canonical = target.getUsername();
                out.append("<yellow>@").append(miniMessage.escapeTags(canonical)).append("</yellow>");
                mentioned.add(target.getUniqueId());
            } else {
                out.append(miniMessage.escapeTags("@")).append(miniMessage.escapeTags(namePart));
            }
            i = end;
        }
        return out.toString();
    }

    public Component formatPlayerChat(
        PluginConfig config,
        ChatChannelDefinition channel,
        String playerName,
        String messageFragmentForTemplate,
        String serverName,
        long ping,
        String uuid,
        String replyToName,
        Player sendingPlayer
    ) {
        String template = channel.format();
        String channelId = channel.id();
        String pingStr = String.valueOf(ping);
        String uuidStr = uuid != null && !uuid.isBlank() ? uuid : "—";

        String replyFragment = "";
        if (replyToName != null && !replyToName.isBlank()) {
            replyFragment = "<gray>-> </gray><yellow>@"
                + miniMessage.escapeTags(replyToName.trim())
                + "</yellow> ";
        }

        String msgFrag = messageFragmentForTemplate != null ? messageFragmentForTemplate : "";

        String serverShown = config.chat().resolveServerDisplayName(serverName);
        String rendered = template
            .replace("{reply_to}", replyFragment)
            .replace("{player}", miniMessage.escapeTags(playerName != null ? playerName : ""))
            .replace("{message}", msgFrag)
            .replace("{server}", miniMessage.escapeTags(serverShown))
            .replace("{proxy}", miniMessage.escapeTags(PROXY_PLACEHOLDER_TEXT))
            .replace("{channel}", miniMessage.escapeTags(channelId))
            .replace("{ping}", miniMessage.escapeTags(pingStr))
            .replace("{uuid}", miniMessage.escapeTags(uuidStr));
        Pointered phContext = sendingPlayer != null ? sendingPlayer : null;
        Component body = deserializeWithOptionalPlaceholders(rendered, config, phContext);
        String prefixStr = config.chat().messagePrefix();
        if (prefixStr != null && !prefixStr.isBlank()) {
            return Component.empty()
                .append(deserializeWithOptionalPlaceholders(prefixStr, config, phContext))
                .append(body);
        }
        return body;
    }

    /** Replay a history line using the channel's current template and today's online players for @ matching. */
    public Component formatHistoryLine(
        PluginConfig config,
        ChatChannelDefinition channel,
        ChatHistoryEntry entry,
        Collection<com.velocitypowered.api.proxy.Player> onlinePlayers,
        Player senderIfOnline
    ) {
        MentionBuild mentions = buildMessageWithMentions(
            entry.rawMessage(),
            onlinePlayers,
            config.chat().mentionHighlights()
        );
        return formatPlayerChat(
            config,
            channel,
            entry.playerName(),
            mentions.fragment(),
            entry.serverName(),
            entry.ping(),
            entry.uuid(),
            entry.replyToName(),
            senderIfOnline
        );
    }

    public Component formatAdminBroadcast(
        PluginConfig config,
        String senderLabel,
        String message,
        String sourceProxyLabel,
        String serverName,
        String channelId,
        Pointered placeholderContext
    ) {
        return deserializeWithOptionalPlaceholders(
            expandAdminPlaceholders(
                config,
                config.adminBroadcast().format(),
                senderLabel,
                message,
                sourceProxyLabel,
                serverName,
                channelId
            ),
            config,
            placeholderContext
        );
    }

    public Component formatAdminBroadcastPart(
        PluginConfig config,
        String template,
        String senderLabel,
        String message,
        String sourceProxyLabel,
        String serverName,
        String channelId,
        Pointered placeholderContext
    ) {
        if (template == null || template.isBlank()) {
            return Component.empty();
        }
        return deserializeWithOptionalPlaceholders(
            expandAdminPlaceholders(
                config,
                template,
                senderLabel,
                message,
                sourceProxyLabel,
                serverName,
                channelId
            ),
            config,
            placeholderContext
        );
    }

    private String expandAdminPlaceholders(
        PluginConfig config,
        String template,
        String senderLabel,
        String message,
        String sourceProxyLabel,
        String serverName,
        String channelId
    ) {
        String proxy = sourceProxyLabel != null && !sourceProxyLabel.isBlank()
            ? sourceProxyLabel
            : PROXY_PLACEHOLDER_TEXT;
        String server = config.chat().resolveServerDisplayName(
            serverName != null && !serverName.isBlank() ? serverName : "unknown"
        );
        return template
            .replace("{player}", miniMessage.escapeTags(senderLabel != null ? senderLabel : "Server"))
            .replace("{message}", miniMessage.escapeTags(message != null ? message : ""))
            .replace("{server}", miniMessage.escapeTags(server))
            .replace("{proxy}", miniMessage.escapeTags(proxy))
            .replace("{channel}", miniMessage.escapeTags(
                channelId != null && !channelId.isBlank() ? channelId : "default"
            ))
            .replace("{ping}", miniMessage.escapeTags("—"))
            .replace("{uuid}", miniMessage.escapeTags("—"));
    }

    private Component deserializeWithOptionalPlaceholders(String text, PluginConfig config, Pointered context) {
        String safeText = text != null ? text : "";
        if (config == null || !config.chat().miniPlaceholders()) {
            return deserialize(safeText);
        }
        Optional<TagResolver> tags = MiniPlaceholdersHook.tryCombinedResolver(proxyServer);
        if (tags.isEmpty()) {
            return deserialize(safeText);
        }
        try {
            if (context != null) {
                return miniMessage.deserialize(safeText, context, tags.get());
            }
            return miniMessage.deserialize(safeText, tags.get());
        } catch (Exception ex) {
            if (logger != null) {
                logger.warn(
                    "[GlobalChat] MiniMessage 解析失败（已启用 mini-placeholders），已回退为普通解析。textLength={}",
                    safeText.length(),
                    ex
                );
            }
            return deserialize(safeText);
        }
    }

    public Component deserialize(String text) {
        String safeText = text != null ? text : "";
        try {
            return miniMessage.deserialize(safeText);
        } catch (Exception ex) {
            if (logger != null) {
                logger.warn("[GlobalChat] MiniMessage 反序列化失败，已回退为纯文本。textLength={}", safeText.length(), ex);
            }
            return Component.text(safeText);
        }
    }
}
