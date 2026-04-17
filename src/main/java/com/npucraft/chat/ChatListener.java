package com.npucraft.chat;

import com.npucraft.GlobalChatServices;
import com.npucraft.PermissionKeys;
import com.npucraft.command.GlobalChatCommand;
import com.npucraft.config.ChatChannelDefinition;
import com.npucraft.config.ConfigManager.PluginConfig;
import com.npucraft.util.PermissionUtil;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;

public final class ChatListener {
    private static final String[] SIGNED_VELOCITY_PLUGIN_IDS = {
        "signedvelocity",
        "signed-velocity",
        "signed_velocity"
    };

    private final ProxyServer proxyServer;
    private final GlobalChatServices services;
    private final Logger logger;
    /** Plugin instance for {@link ProxyServer#getScheduler()} (Velocity accepts any Object). */
    private final Object pluginOwner;

    public ChatListener(ProxyServer proxyServer, GlobalChatServices services, Logger logger, Object pluginOwner) {
        this.proxyServer = proxyServer;
        this.services = services;
        this.logger = logger;
        this.pluginOwner = pluginOwner;
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        Player player = event.getPlayer();
        MentionChatCompletions.onPlayerJoin(player, proxyServer, logger);
        scheduleMentionCompletionRefresh(player);
        PluginConfig config = services.config();
        tryAutoOnJoin(player, config, false);
        maybeSendHistoryOnJoin(player, config);
    }

    @Subscribe
    public void onServerConnected(ServerConnectedEvent event) {
        Player player = event.getPlayer();
        tryAutoOnJoin(player, services.config(), true);
        scheduleMentionCompletionRefresh(player);
    }

    /**
     * Backend servers often send their own chat completion packets after join, which replaces custom entries.
     * Re-apply after short delays so {@code @} / player name tab-complete stays available.
     */
    private void scheduleMentionCompletionRefresh(Player player) {
        if (player == null) {
            return;
        }
        if (pluginOwner == null) {
            MentionChatCompletions.syncViewer(player, proxyServer, logger);
            return;
        }
        proxyServer.getScheduler()
            .buildTask(pluginOwner, () -> MentionChatCompletions.syncViewer(player, proxyServer, logger))
            .delay(Duration.ofMillis(100))
            .schedule();
        proxyServer.getScheduler()
            .buildTask(pluginOwner, () -> MentionChatCompletions.syncViewer(player, proxyServer, logger))
            .delay(Duration.ofMillis(500))
            .schedule();
    }

    /**
     * Applies {@code chat.auto-on-join} when configured.
     *
     * @param onlyIfPending when {@code true}, only runs for players previously deferred (e.g. no backend yet
     *                      or backend not in {@code allowed-servers}), so {@code /g off} is not undone on
     *                      every server switch.
     */
    private void tryAutoOnJoin(Player player, PluginConfig config, boolean onlyIfPending) {
        if (config == null || config.chat().autoOnJoin().isEmpty()) {
            return;
        }
        UUID playerId = player.getUniqueId();
        if (onlyIfPending && !services.channelState().isAutoJoinPending(playerId)) {
            return;
        }
        if (services.channelState().activeChannelId(playerId) != null) {
            services.channelState().clearAutoJoinPending(playerId);
            return;
        }

        String spec = config.chat().autoOnJoin().orElse("");
        String channelId = spec.isEmpty() ? config.defaultChannelId() : spec;
        ChatChannelDefinition ch = config.channelById(channelId);
        if (ch == null) {
            services.channelState().clearAutoJoinPending(playerId);
            return;
        }

        String server = player.getCurrentServer()
            .map(c -> c.getServerInfo().getName())
            .orElse(null);
        // 配置了子服白名单时，必须等玩家落在允许的后端后再判断；PostLogin 阶段可能尚无 currentServer。
        if (!ch.allowedServers().isEmpty() && (server == null || !ch.allowsServer(server))) {
            if (!onlyIfPending) {
                services.channelState().markAutoJoinPending(playerId);
            }
            return;
        }

        if (!PermissionUtil.has(player, PermissionKeys.sendPermissionForChannel(ch.id()))) {
            services.channelState().clearAutoJoinPending(playerId);
            return;
        }
        if (!GlobalChatCommand.channelServerAllowed(player, ch)) {
            services.channelState().clearAutoJoinPending(playerId);
            return;
        }
        services.channelState().enable(playerId, ch.id());
    }

    private void maybeSendHistoryOnJoin(Player player, PluginConfig config) {
        if (config == null || services.formatter() == null) {
            return;
        }
        if (!config.chat().historyShowOnJoin() || config.chat().historyMaxEntries() <= 0) {
            return;
        }
        int lines = config.chat().historyOnJoinLines();
        if (lines <= 0) {
            return;
        }
        List<ChatHistoryEntry> slice = services.history().snapshotChronological(lines);
        MessageFormatter formatter = services.formatter();
        var online = proxyServer.getAllPlayers();
        for (ChatHistoryEntry entry : slice) {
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
            return proxyServer.getPlayer(UUID.fromString(entry.uuid().trim())).orElse(null);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    @Subscribe
    public void onPlayerChat(PlayerChatEvent event) {
        GlobalChatDispatchService dispatch = services.dispatch();
        if (dispatch == null) {
            return;
        }
        ProtocolVersion pv = event.getPlayer().getProtocolVersion();
        boolean forwardedCannotBeSuppressed = pv != null
            && pv.compareTo(ProtocolVersion.MINECRAFT_1_19_1) >= 0
            && !isSignedVelocityPresent();

        GlobalChatDispatchService.Result result = dispatch.send(
            event.getPlayer(),
            event.getMessage(),
            null,
            forwardedCannotBeSuppressed
        );
        if (!GlobalChatDispatchService.shouldSuppressForwardedChat(result)) {
            return;
        }

        // On Minecraft 1.19.1+ (signed chat), Velocity will disconnect the player if a proxy plugin
        // tries to cancel or modify the chat packet. To avoid kicks, do not alter the event result.
        // This means the backend server may also receive the original chat message (possible duplicate).
        if (forwardedCannotBeSuppressed) {
            return;
        }

        suppressForwardedChat(event);
    }

    @Subscribe
    public void onPlayerDisconnect(DisconnectEvent event) {
        MentionChatCompletions.onPlayerQuit(event.getPlayer(), proxyServer, logger);
        var id = event.getPlayer().getUniqueId();
        services.channelState().remove(id);
        services.chatCooldown().clear(id);
    }

    private static void suppressForwardedChat(PlayerChatEvent event) {
        // With SignedVelocity installed, denying forwarded chat is also safe for signed-chat clients.
        event.setResult(PlayerChatEvent.ChatResult.denied());
    }

    /**
     * Whether SignedVelocity is loaded on this proxy (safe to deny {@link PlayerChatEvent} for 1.19.1+).
     */
    public boolean isSignedVelocityPresent() {
        for (String id : SIGNED_VELOCITY_PLUGIN_IDS) {
            if (proxyServer.getPluginManager().getPlugin(id).isPresent()) {
                return true;
            }
        }
        // Fallback by plugin name / main-class package, in case distributions use a non-standard plugin id.
        for (PluginContainer plugin : proxyServer.getPluginManager().getPlugins()) {
            String id = plugin.getDescription().getId();
            String name = plugin.getDescription().getName().orElse("");
            if (containsSignedVelocityToken(id) || containsSignedVelocityToken(name)) {
                return true;
            }
            if (plugin.getInstance().isPresent()) {
                String className = plugin.getInstance().get().getClass().getName();
                if (containsSignedVelocityToken(className)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsSignedVelocityToken(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String t = value.toLowerCase(Locale.ROOT);
        return t.contains("signedvelocity")
            || t.contains("signed-velocity")
            || t.contains("signed_velocity");
    }
}
