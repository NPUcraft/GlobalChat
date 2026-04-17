package com.npucraft.command;

import com.npucraft.GlobalChatServices;
import com.npucraft.PermissionKeys;
import com.npucraft.chat.MessageFormatter;
import com.npucraft.chat.ChannelStateService;
import com.npucraft.config.ChatChannelDefinition;
import com.npucraft.config.ConfigManager.AdminBroadcastDisplayMode;
import com.npucraft.config.ConfigManager.FullscreenTitleSettings;
import com.npucraft.config.ConfigManager.PluginConfig;
import com.npucraft.i18n.LanguageService;
import com.npucraft.util.PermissionUtil;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.slf4j.Logger;

public final class BroadcastCommand implements SimpleCommand {
    private final ProxyServer server;
    private final GlobalChatServices services;
    private final Logger logger;

    public BroadcastCommand(ProxyServer server, GlobalChatServices services, Logger logger) {
        this.server = server;
        this.services = services;
        this.logger = logger;
    }

    @Override
    public void execute(Invocation invocation) {
        PluginConfig config = services.config();
        MessageFormatter formatter = services.formatter();
        LanguageService language = services.language();
        if (config == null || formatter == null || language == null) {
            if (logger != null) {
                logger.warn("GlobalChat /gb invoked before services are ready.");
            }
            invocation.source().sendMessage(
                Component.text("GlobalChat is not ready. If the plugin failed to load, check the proxy console."));
            return;
        }

        if (invocation.source() instanceof Player player) {
            if (!PermissionUtil.has(player, PermissionKeys.BROADCAST)) {
                player.sendMessage(formatter.deserialize(language.get("broadcast.no-permission")));
                return;
            }
        }

        String[] arguments = invocation.arguments();
        if (arguments.length == 0) {
            invocation.source().sendMessage(formatter.deserialize(language.get("broadcast.usage")));
            return;
        }

        AdminBroadcastDisplayMode mode = AdminBroadcastDisplayMode.CHAT;
        int messageStartIndex = 0;
        Optional<AdminBroadcastDisplayMode> prefix = AdminBroadcastDisplayMode.parseCommandPrefix(arguments[0]);
        if (prefix.isPresent()) {
            if (arguments.length < 2) {
                invocation.source().sendMessage(formatter.deserialize(language.get("broadcast.usage")));
                return;
            }
            mode = prefix.get();
            messageStartIndex = 1;
        }

        int stayTicksForTitle = -1;
        if (mode == AdminBroadcastDisplayMode.FULLSCREEN || mode == AdminBroadcastDisplayMode.BOTH) {
            OptionalInt staySec = tryParseStaySecondsToken(
                messageStartIndex < arguments.length ? arguments[messageStartIndex] : null
            );
            if (staySec.isPresent()) {
                stayTicksForTitle = secondsToStayTicks(staySec.getAsInt());
                messageStartIndex++;
            }
        }

        ParsedBroadcastOptions options = parseOptions(arguments, messageStartIndex);
        messageStartIndex = options.messageStartIndex();

        ChatChannelDefinition targetChannel = resolveTargetChannel(config, invocation, options.channelIdRaw());
        if (targetChannel == null) {
            invocation.source().sendMessage(formatter.deserialize(language.get("command.unknown-channel")));
            return;
        }

        String text = String.join(" ", Arrays.copyOfRange(arguments, messageStartIndex, arguments.length));
        if (text.isBlank()) {
            invocation.source().sendMessage(formatter.deserialize(language.get("broadcast.usage")));
            return;
        }
        int maxLen = config.chat().maxMessageLength();
        if (text.codePointCount(0, text.length()) > maxLen) {
            invocation.source().sendMessage(formatter.deserialize(language.get("chat.message-too-long")));
            return;
        }
        String wrappedText = autoWrap(text, config.adminBroadcast().wrapWidth());
        List<String> broadcastLines = splitBroadcastLines(wrappedText);

        String label;
        String serverName;
        if (invocation.source() instanceof Player player) {
            label = player.getUsername();
            serverName = player.getCurrentServer()
                .map(c -> c.getServerInfo().getName())
                .orElse("unknown");
        } else {
            label = "Console";
            serverName = "console";
        }

        FullscreenTitleSettings fs = config.adminBroadcast().fullscreenTitle();

        if (mode == AdminBroadcastDisplayMode.CHAT || mode == AdminBroadcastDisplayMode.BOTH) {
            String firstLine = broadcastLines.isEmpty() ? "" : broadcastLines.get(0);
            Component chatMessage = formatter.formatAdminBroadcast(
                config, label, firstLine, "proxy", serverName, targetChannel.id(), invocation.source());
            for (int i = 1; i < broadcastLines.size(); i++) {
                chatMessage = chatMessage.append(Component.newline())
                    .append(Component.text(broadcastLines.get(i), NamedTextColor.WHITE));
            }
            final Component chatToSend = chatMessage;
            broadcastToTargets(invocation, targetChannel, options.currentServerOnly(), p -> p.sendMessage(chatToSend));
        }

        if (mode == AdminBroadcastDisplayMode.FULLSCREEN || mode == AdminBroadcastDisplayMode.BOTH) {
            String firstLine = broadcastLines.isEmpty() ? "" : broadcastLines.get(0);
            Component titleMain = formatter.formatAdminBroadcastPart(
                config, fs.titleTemplate(), label, firstLine, "proxy", serverName, targetChannel.id(), invocation.source());
            Component subtitle = formatter.formatAdminBroadcastPart(
                config, fs.subtitleTemplate(), label, firstLine, "proxy", serverName, targetChannel.id(), invocation.source());
            for (int i = 1; i < broadcastLines.size(); i++) {
                subtitle = subtitle.append(Component.newline())
                    .append(Component.text(broadcastLines.get(i), NamedTextColor.WHITE));
            }
            int stayTicks = stayTicksForTitle >= 0 ? stayTicksForTitle : fs.stayTicks();
            final Title titleToShow = Title.title(
                titleMain,
                subtitle,
                Title.Times.times(
                    tickDuration(fs.fadeInTicks()),
                    tickDuration(stayTicks),
                    tickDuration(fs.fadeOutTicks())
                )
            );
            broadcastToTargets(invocation, targetChannel, options.currentServerOnly(), p -> p.showTitle(titleToShow));
        }
    }

    private void broadcastToTargets(
        Invocation invocation,
        ChatChannelDefinition channel,
        boolean currentServerOnly,
        java.util.function.Consumer<Player> action
    ) {
        ChannelStateService state = services.channelState();
        String senderServer = null;
        if (currentServerOnly && invocation.source() instanceof Player sender) {
            senderServer = sender.getCurrentServer()
                .map(c -> c.getServerInfo().getName())
                .orElse("unknown");
        }
        for (Player recipient : server.getAllPlayers()) {
            String recipientActive = state.activeChannelId(recipient.getUniqueId());
            boolean recipientInSameChannel = recipientActive != null && recipientActive.equalsIgnoreCase(channel.id());
            boolean recipientOptedOut = recipientActive == null;
            if (!recipientInSameChannel && !(recipientOptedOut && channel.deliverToOptedOutPlayers())) {
                continue;
            }
            String recipientServer = recipient.getCurrentServer()
                .map(c -> c.getServerInfo().getName())
                .orElse("unknown");
            if (!channel.allowsServer(recipientServer)) {
                continue;
            }
            if (senderServer != null && !recipientServer.equalsIgnoreCase(senderServer)) {
                continue;
            }
            action.accept(recipient);
        }
    }

    private ChatChannelDefinition resolveTargetChannel(
        PluginConfig config,
        Invocation invocation,
        String channelIdRaw
    ) {
        if (channelIdRaw != null && !channelIdRaw.isBlank()) {
            return config.channelById(channelIdRaw.trim().toLowerCase(Locale.ROOT));
        }
        if (invocation.source() instanceof Player player) {
            String active = services.channelState().activeChannelId(player.getUniqueId());
            if (active != null && !active.isBlank()) {
                ChatChannelDefinition activeChannel = config.channelById(active.trim().toLowerCase(Locale.ROOT));
                if (activeChannel != null) {
                    return activeChannel;
                }
            }
        }
        return fallbackDefaultChannel(config);
    }

    private static ChatChannelDefinition fallbackDefaultChannel(PluginConfig config) {
        ChatChannelDefinition channel = config.channelById("default");
        if (channel != null) {
            return channel;
        }
        return config.channelById(config.defaultChannelId());
    }

    private ParsedBroadcastOptions parseOptions(String[] arguments, int startIndex) {
        String channelId = null;
        boolean currentServerOnly = false;
        int i = startIndex;
        while (i < arguments.length) {
            String token = arguments[i];
            if (token == null || token.isBlank()) {
                i++;
                continue;
            }
            String lower = token.toLowerCase(Locale.ROOT);
            if ("--current-server".equals(lower) || "--local".equals(lower)
                || "current-server".equals(lower) || "local".equals(lower)) {
                currentServerOnly = true;
                i++;
                continue;
            }
            if ("--channel".equals(lower) || "-c".equals(lower)) {
                if (i + 1 >= arguments.length) {
                    break;
                }
                channelId = arguments[i + 1];
                i += 2;
                continue;
            }
            if (lower.startsWith("--channel=") || lower.startsWith("channel=")) {
                int pos = token.indexOf('=');
                channelId = pos >= 0 ? token.substring(pos + 1) : channelId;
                i++;
                continue;
            }
            break;
        }
        return new ParsedBroadcastOptions(channelId, currentServerOnly, i);
    }

    private record ParsedBroadcastOptions(String channelIdRaw, boolean currentServerOnly, int messageStartIndex) {
    }

    private static Duration tickDuration(int ticks) {
        return Duration.ofMillis(Math.max(0, ticks) * 50L);
    }

    /**
     * Non-negative integer seconds only (no sign, no decimals). Used so {@code /gb chat 2026 …} does not lose a leading year.
     */
    private static OptionalInt tryParseStaySecondsToken(String token) {
        if (token == null || token.isBlank()) {
            return OptionalInt.empty();
        }
        String t = token.trim();
        if (t.isEmpty() || !t.chars().allMatch(Character::isDigit)) {
            return OptionalInt.empty();
        }
        if (t.length() > 8) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(Integer.parseInt(t));
        } catch (NumberFormatException ex) {
            return OptionalInt.empty();
        }
    }

    /** Same upper bound as {@link FullscreenTitleSettings} tick clamp (600 ticks). */
    private static int secondsToStayTicks(int seconds) {
        long ticks = (long) seconds * 20L;
        if (ticks < 0) {
            return 0;
        }
        return (int) Math.min(600L, ticks);
    }

    private static List<String> splitBroadcastLines(String wrapped) {
        if (wrapped == null || wrapped.isEmpty()) {
            return List.of("");
        }
        String n = wrapped.replace("\r\n", "\n").replace('\r', '\n');
        return Arrays.asList(n.split("\n", -1));
    }

    private static String autoWrap(String input, int maxLineCodePoints) {
        if (input == null || input.isBlank() || maxLineCodePoints < 1) {
            return input;
        }
        String normalized = input.replace("\r\n", "\n").replace('\r', '\n');
        String[] paragraphs = normalized.split("\n", -1);
        StringBuilder out = new StringBuilder(normalized.length() + 16);
        for (int p = 0; p < paragraphs.length; p++) {
            if (p > 0) {
                out.append('\n');
            }
            appendWrappedParagraph(out, paragraphs[p], maxLineCodePoints);
        }
        return out.toString();
    }

    private static void appendWrappedParagraph(StringBuilder out, String paragraph, int maxLineCodePoints) {
        if (paragraph == null || paragraph.isEmpty()) {
            return;
        }
        int[] cps = paragraph.codePoints().toArray();
        int i = 0;
        boolean firstLine = true;
        while (i < cps.length) {
            int end = Math.min(i + maxLineCodePoints, cps.length);
            if (end < cps.length) {
                int spaceBreak = -1;
                for (int j = end - 1; j > i; j--) {
                    if (Character.isWhitespace(cps[j])) {
                        spaceBreak = j;
                        break;
                    }
                }
                if (spaceBreak > i) {
                    end = spaceBreak;
                }
            }
            if (!firstLine) {
                out.append('\n');
            }
            out.append(new String(cps, i, end - i));
            i = end;
            while (i < cps.length && Character.isWhitespace(cps[i])) {
                i++;
            }
            firstLine = false;
        }
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        String[] args = invocation.arguments();
        if (args.length <= 1) {
            return List.of("chat", "title", "both");
        }
        if (args.length == 2) {
            return List.of("--channel=", "--current-server");
        }
        return List.of();
    }
}
