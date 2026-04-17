package com.npucraft.command;

import com.npucraft.GlobalChatPlugin;
import com.npucraft.GlobalChatServices;
import com.npucraft.PermissionKeys;
import com.npucraft.chat.ChatHistoryEntry;
import com.npucraft.chat.MessageFormatter;
import com.npucraft.config.ChatChannelDefinition;
import com.npucraft.config.ConfigManager.PluginConfig;
import com.npucraft.i18n.LanguageService;
import com.npucraft.util.PermissionUtil;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.ArrayList;
import net.kyori.adventure.text.Component;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;

public final class GlobalChatCommand implements SimpleCommand {
    private final ProxyServer proxy;
    private final GlobalChatServices services;
    private final GlobalChatPlugin plugin;
    private final Logger logger;

    public GlobalChatCommand(ProxyServer proxy, GlobalChatServices services, GlobalChatPlugin plugin, Logger logger) {
        this.proxy = proxy;
        this.services = services;
        this.plugin = plugin;
        this.logger = logger;
    }

    @Override
    public void execute(Invocation invocation) {
        PluginConfig config = services.config();
        MessageFormatter formatter = services.formatter();
        LanguageService language = services.language();
        if (config == null || formatter == null || language == null) {
            logger.warn("GlobalChat /g invoked before services are ready (config, formatter, or language is null).");
            invocation.source().sendMessage(
                Component.text("GlobalChat is not ready. If the plugin failed to load, check the proxy console."));
            return;
        }

        String[] arguments = invocation.arguments();
        if (arguments.length == 0) {
            handleHelp(invocation.source(), formatter, language);
            return;
        }

        String sub = arguments[0].toLowerCase(Locale.ROOT);
        if ("help".equals(sub)) {
            handleHelp(invocation.source(), formatter, language);
            return;
        }
        if ("reload".equals(sub)) {
            handleReload(invocation.source(), formatter, language);
            return;
        }

        if (!(invocation.source() instanceof Player player)) {
            invocation.source().sendMessage(formatter.deserialize(language.get("command.help-console-only")));
            return;
        }

        switch (sub) {
            case "info" -> handleStatus(player, config, formatter, language);
            case "list" -> handleList(player, config, formatter, language);
            case "on" -> handleOn(player, arguments, config, formatter, language);
            case "off" -> handleOff(player, config, formatter, language);
            case "history" -> handleHistory(player, arguments, config, formatter, language);
            default -> player.sendMessage(formatter.deserialize(language.get("command.usage")));
        }
    }

    /**
     * 任意玩家可用：当前全局频道开关、所在频道、子服是否允许、各频道发送权限等。
     */
    private void handleStatus(Player player, PluginConfig config, MessageFormatter formatter, LanguageService language) {
        player.sendMessage(formatter.deserialize(language.get("command.status-title")));
        String activeId = services.channelState().activeChannelId(player.getUniqueId());
        if (activeId == null) {
            player.sendMessage(formatter.deserialize(language.get("command.status-global-off")));
        } else {
            ChatChannelDefinition activeCh = config.channelById(activeId);
            if (activeCh == null) {
                String warn = language.get("command.status-active-missing")
                    .replace("{channel}", activeId);
                player.sendMessage(formatter.deserialize(warn));
            } else {
                String onLine = language.get("command.status-global-on")
                    .replace("{channel}", activeCh.id());
                player.sendMessage(formatter.deserialize(onLine));
            }
        }

        String server = player.getCurrentServer()
            .map(c -> c.getServerInfo().getName())
            .orElse("unknown");
        player.sendMessage(formatter.deserialize(
            language.get("command.status-current-server").replace("{server}", server)));

        if (activeId != null) {
            ChatChannelDefinition activeForServer = config.channelById(activeId);
            if (activeForServer != null) {
                boolean chOk = activeForServer.allowsServer(server);
                String chLine = chOk
                    ? language.get("command.status-channel-server-ok")
                    : language.get("command.status-channel-server-blocked");
                player.sendMessage(formatter.deserialize(chLine));
            }
        }

        player.sendMessage(formatter.deserialize(language.get("command.status-perms-title")));
        for (ChatChannelDefinition ch : config.channels()) {
            boolean canSend = PermissionUtil.has(player, PermissionKeys.sendPermissionForChannel(ch.id()));
            String sendTag = canSend
                ? language.get("command.status-send-yes")
                : language.get("command.status-send-no");
            String line = language.get("command.status-perm-line")
                .replace("{id}", ch.id())
                .replace("{perm}", PermissionKeys.sendPermissionForChannel(ch.id()))
                .replace("{send}", sendTag);
            player.sendMessage(formatter.deserialize(line));
        }

        boolean hasCmd = PermissionUtil.has(player, PermissionKeys.COMMAND);
        String cmdLine = hasCmd
            ? language.get("command.status-extra-command-yes")
            : language.get("command.status-extra-command-no");
        player.sendMessage(formatter.deserialize(cmdLine));

        String yes = language.get("command.status-send-yes");
        String no = language.get("command.status-send-no");
        String more = language.get("command.status-extra-more")
            .replace("{reload}", PermissionUtil.has(player, PermissionKeys.RELOAD) ? yes : no)
            .replace("{broadcast}", PermissionUtil.has(player, PermissionKeys.BROADCAST) ? yes : no)
            .replace("{bypass}", PermissionUtil.has(player, PermissionKeys.BYPASS_COOLDOWN) ? yes : no);
        player.sendMessage(formatter.deserialize(more));
    }

    private void handleReload(CommandSource source, MessageFormatter formatter, LanguageService language) {
        if (source instanceof Player player && !PermissionUtil.has(player, PermissionKeys.RELOAD)) {
            source.sendMessage(formatter.deserialize(language.get("command.no-permission")));
            return;
        }
        try {
            plugin.reloadConfiguration();
            source.sendMessage(formatter.deserialize(language.get("command.reload-done")));
        } catch (Exception ex) {
            logger.error("GlobalChat reload failed.", ex);
            source.sendMessage(formatter.deserialize(language.get("command.reload-fail")));
        }
    }

    private void handleList(Player player, PluginConfig config, MessageFormatter formatter, LanguageService language) {
        if (!PermissionUtil.has(player, PermissionKeys.COMMAND)) {
            player.sendMessage(formatter.deserialize(language.get("command.no-permission")));
            return;
        }
        player.sendMessage(formatter.deserialize(language.get("command.channel-list-header")));
        String active = services.channelState().activeChannelId(player.getUniqueId());
        String currentServer = player.getCurrentServer().map(c -> c.getServerInfo().getName()).orElse("unknown");
        for (ChatChannelDefinition ch : config.channels()) {
            boolean canSend = PermissionUtil.has(player, PermissionKeys.sendPermissionForChannel(ch.id()));
            boolean serverAllowed = ch.allowsServer(currentServer);
            String line = language.get("command.channel-list-line")
                .replace("{id}", ch.id())
                .replace("{default}", config.defaultChannelId().equalsIgnoreCase(ch.id())
                    ? language.get("command.channel-list-tag-default")
                    : "")
                .replace("{active}", active != null && active.equalsIgnoreCase(ch.id())
                    ? language.get("command.channel-list-tag-active")
                    : "")
                .replace("{send}", canSend
                    ? language.get("command.status-send-yes")
                    : language.get("command.status-send-no"))
                .replace("{server}", serverAllowed
                    ? language.get("command.channel-list-server-ok")
                    : language.get("command.channel-list-server-blocked"));
            player.sendMessage(formatter.deserialize(line));
        }
        player.sendMessage(formatter.deserialize(language.get("command.channel-list-footer")));
    }

    private void handleHelp(CommandSource source, MessageFormatter formatter, LanguageService language) {
        source.sendMessage(formatter.deserialize(language.get("command.help-title")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-info")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-on")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-off")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-mention")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-history")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-list")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-reload")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-help")));
        source.sendMessage(formatter.deserialize(language.get("command.help-line-broadcast")));
    }

    private void handleOn(Player player, String[] arguments, PluginConfig config, MessageFormatter formatter, LanguageService language) {
        if (!PermissionUtil.has(player, PermissionKeys.COMMAND)) {
            player.sendMessage(formatter.deserialize(language.get("command.no-permission")));
            return;
        }
        String channelId = arguments.length >= 2 ? arguments[1] : config.defaultChannelId();
        ChatChannelDefinition ch = resolveChannel(channelId, config);
        if (ch == null) {
            player.sendMessage(formatter.deserialize(language.get("command.unknown-channel")));
            return;
        }
        if (!PermissionUtil.has(player, PermissionKeys.sendPermissionForChannel(ch.id()))) {
            player.sendMessage(formatter.deserialize(language.get("chat.no-permission")));
            return;
        }
        if (!channelServerAllowed(player, ch)) {
            player.sendMessage(formatter.deserialize(language.get("chat.server-not-allowed")));
            return;
        }
        services.channelState().enable(player.getUniqueId(), ch.id());
        player.sendMessage(formatter.deserialize(
            language.get("channel.toggle-on").replace("{channel}", ch.id())));
    }

    private void handleOff(Player player, PluginConfig config, MessageFormatter formatter, LanguageService language) {
        services.channelState().disable(player.getUniqueId());
        player.sendMessage(formatter.deserialize(language.get("channel.toggle-off")));
    }

    private void handleHistory(Player player, String[] arguments, PluginConfig config, MessageFormatter formatter, LanguageService language) {
        if (!PermissionUtil.has(player, PermissionKeys.COMMAND)) {
            player.sendMessage(formatter.deserialize(language.get("command.no-permission")));
            return;
        }
        if (config.chat().historyMaxEntries() <= 0) {
            player.sendMessage(formatter.deserialize(language.get("command.history-disabled")));
            return;
        }
        int page = 1;
        if (arguments.length >= 2) {
            try {
                page = Integer.parseInt(arguments[1].trim());
            } catch (NumberFormatException ex) {
                player.sendMessage(formatter.deserialize(language.get("command.history-bad-page")));
                return;
            }
        }
        if (page < 1) {
            player.sendMessage(formatter.deserialize(language.get("command.history-bad-page")));
            return;
        }
        int pageSize = config.chat().historyPageSize();
        List<ChatHistoryEntry> rows = services.history().pageNewestFirst(pageSize, page);
        if (rows.isEmpty()) {
            player.sendMessage(formatter.deserialize(language.get("command.history-empty")));
            return;
        }
        int totalPages = Math.max(1, services.history().newestFirstPageCount(pageSize));
        String header = language.get("command.history-header")
            .replace("{page}", String.valueOf(page))
            .replace("{total}", String.valueOf(totalPages));
        player.sendMessage(formatter.deserialize(header));
        var online = proxy.getAllPlayers();
        for (ChatHistoryEntry entry : rows) {
            ChatChannelDefinition ch = config.channelById(entry.channelId());
            if (ch == null) {
                ch = config.channels().get(0);
            }
            player.sendMessage(formatter.formatHistoryLine(config, ch, entry, online, historySenderIfOnline(entry)));
        }
    }

    private Player historySenderIfOnline(ChatHistoryEntry entry) {
        if (entry.uuid() == null || entry.uuid().isBlank()) {
            return null;
        }
        try {
            return proxy.getPlayer(UUID.fromString(entry.uuid().trim())).orElse(null);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static boolean channelServerAllowed(Player player, ChatChannelDefinition channel) {
        if (channel == null) {
            return false;
        }
        String server = player.getCurrentServer()
            .map(c -> c.getServerInfo().getName())
            .orElse("unknown");
        return channel.allowsServer(server);
    }

    private static ChatChannelDefinition resolveChannel(String rawId, PluginConfig config) {
        if (rawId == null || rawId.isBlank()) {
            return config.channelById(config.defaultChannelId());
        }
        return config.channelById(rawId.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        PluginConfig config = services.config();
        if (config == null) {
            return List.of();
        }
        CommandSource source = invocation.source();
        String[] arguments = invocation.arguments();

        if (arguments.length >= 2) {
            String sub = arguments[0].toLowerCase(Locale.ROOT);
            if ("on".equals(sub) && canSuggestAdminSubcommands(source)) {
                String chanPrefix = arguments[1] != null ? arguments[1].toLowerCase(Locale.ROOT) : "";
                return config.channels().stream()
                    .map(ChatChannelDefinition::id)
                    .filter(id -> chanPrefix.isEmpty() || id.toLowerCase(Locale.ROOT).startsWith(chanPrefix))
                    .collect(Collectors.toList());
            }
            return List.of();
        }

        String partial = arguments.length == 0 || arguments[0] == null
            ? ""
            : arguments[0].toLowerCase(Locale.ROOT);
        return firstTokenSuggestions(source).stream()
            .filter(s -> partial.isEmpty() || s.startsWith(partial))
            .collect(Collectors.toList());
    }

    /**
     * Tab-complete candidates for the first argument of {@code /g} (or {@code /globalchat}).
     */
    private static List<String> firstTokenSuggestions(CommandSource source) {
        List<String> out = new ArrayList<>();
        out.add("info");
        out.add("help");
        out.add("off");
        if (!(source instanceof Player player)) {
            out.add("reload");
            return out;
        }
        if (PermissionUtil.has(player, PermissionKeys.COMMAND)) {
            out.add("list");
            out.add("history");
            out.add("on");
        }
        if (PermissionUtil.has(player, PermissionKeys.RELOAD)) {
            out.add("reload");
        }
        return out;
    }

    private static boolean canSuggestAdminSubcommands(CommandSource source) {
        return source instanceof Player player && PermissionUtil.has(player, PermissionKeys.COMMAND);
    }
}
