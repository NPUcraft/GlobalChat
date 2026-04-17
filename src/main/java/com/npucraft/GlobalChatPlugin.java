package com.npucraft;

import com.google.inject.Inject;
import com.npucraft.chat.ChatListener;
import com.npucraft.chat.GlobalChatDispatchService;
import com.npucraft.chat.MentionChatCompletions;
import com.npucraft.chat.MessageFormatter;
import com.npucraft.command.BroadcastCommand;
import com.npucraft.command.GlobalChatCommand;
import com.npucraft.config.ConfigManager;
import com.npucraft.config.ConfigManager.PluginConfig;
import com.npucraft.i18n.LanguageService;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.npucraft.integration.MiniPlaceholdersHook;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import org.slf4j.Logger;

@Plugin(
    id = "globalchat",
    name = "GlobalChat",
    version = "1.0.0",
    description = "Velocity global chat plugin.",
    url = "https://docs.npucraft.com",
    authors = {"NPUcraft"},
    dependencies = {
        @Dependency(id = "miniplaceholders", optional = true)
    }
)
public final class GlobalChatPlugin {
    private static final String[] STARTUP_BANNER = {
        "========================================",
        "   GlobalChat — https://docs.npucraft.com",
        "========================================"
    };

    private final ProxyServer server;
    private final Logger logger;

    private final GlobalChatServices services = new GlobalChatServices();
    private final ConfigManager configManager;
    private ChatListener chatListener;

    @Inject
    public GlobalChatPlugin(ProxyServer server, Logger logger, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.configManager = new ConfigManager(logger, dataDirectory);
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        try {
            bootstrap(configManager.load());
        } catch (IOException ex) {
            logger.error("Failed to initialize GlobalChat due to config error.", ex);
            return;
        }

        CommandManager commandManager = server.getCommandManager();
        CommandMeta meta = commandManager.metaBuilder("g")
            .aliases("globalchat")
            .plugin(this)
            .build();
        commandManager.register(meta, new GlobalChatCommand(server, services, this, logger));

        CommandMeta broadcastMeta = commandManager.metaBuilder("gb")
            .aliases("globalchatbroadcast")
            .plugin(this)
            .build();
        commandManager.register(broadcastMeta, new BroadcastCommand(server, services, logger));

        for (String line : STARTUP_BANNER) {
            logger.info(line);
        }
        if (chatListener.isSignedVelocityPresent()) {
            logger.info(
                "[GlobalChat] SignedVelocity detected on the proxy — denying forwarded chat is enabled for 1.19.1+ clients. "
                    + "Install the matching SignedVelocity backend jar on every backend (Paper, Sponge, …); proxy-only is not enough."
            );
        } else {
            logger.warn(
                "[GlobalChat] SignedVelocity not detected (expected plugin id \"signedvelocity\"). "
                    + "For Minecraft 1.19.1+ players, local backend chat may still appear alongside global lines. "
                    + "Place SignedVelocity-Proxy in plugins/ and restart; confirm with /velocity plugins."
            );
        }
        logMiniPlaceholdersStatus(services.config());
        MentionChatCompletions.syncAllViewers(server, logger);
        logger.info("GlobalChat loaded successfully.");
    }

    private void bootstrap(PluginConfig config) {
        applyServices(config);
        if (services.dispatch() == null) {
            services.setDispatch(new GlobalChatDispatchService(server, services, logger));
        }
        if (chatListener == null) {
            chatListener = new ChatListener(server, services, logger, this);
            server.getEventManager().register(this, chatListener);
        }
    }

    private void applyServices(PluginConfig config) {
        services.setConfig(config);
        services.setFormatter(new MessageFormatter(logger, server));
        services.setLanguage(new LanguageService(config, configManager.getDataDirectory(), logger));
    }

    private void logMiniPlaceholdersStatus(PluginConfig config) {
        if (config == null || !config.chat().miniPlaceholders()) {
            return;
        }
        if (!MiniPlaceholdersHook.isPluginPresent(server)) {
            logger.warn(
                "[GlobalChat] chat.mini-placeholders=true but plugin \"miniplaceholders\" is not installed; "
                    + "MiniPlaceholders tags in formats will not expand (built-in {player}/{message}/… still work)."
            );
            return;
        }
        if (MiniPlaceholdersHook.tryCombinedResolver(server).isEmpty()) {
            logger.warn(
                "[GlobalChat] MiniPlaceholders is present but its API could not be loaded from the plugin ClassLoader; "
                    + "placeholder expansion may be unavailable."
            );
            return;
        }
        logger.info("[GlobalChat] MiniPlaceholders integration active (chat.mini-placeholders=true).");
    }

    public void reloadConfiguration() throws IOException {
        if (chatListener == null) {
            throw new IllegalStateException("GlobalChat is not initialized");
        }
        PluginConfig config = configManager.load();
        applyServices(config);
        sanitizeChannelStatesAfterReload(config);
        logMiniPlaceholdersStatus(config);
        logger.info("GlobalChat configuration reloaded.");
    }

    /**
     * Drops in-memory channel selections that no longer match the reloaded config
     * (removed channel ids, or backend not allowed for the player's current server).
     */
    private void sanitizeChannelStatesAfterReload(PluginConfig config) {
        if (config == null) {
            return;
        }
        for (Player player : server.getAllPlayers()) {
            UUID playerId = player.getUniqueId();
            String active = services.channelState().activeChannelId(playerId);
            if (active == null) {
                continue;
            }
            var channel = config.channelById(active);
            if (channel == null) {
                services.channelState().disable(playerId);
                logger.info("[GlobalChat] Cleared unknown channel \"{}\" for {} after reload.", active, player.getUsername());
                continue;
            }
            if (!GlobalChatCommand.channelServerAllowed(player, channel)) {
                services.channelState().disable(playerId);
                logger.info(
                    "[GlobalChat] Disabled channel \"{}\" for {} (current backend not in allowed-servers after reload).",
                    active,
                    player.getUsername()
                );
            }
        }
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        logger.info("GlobalChat shutdown complete.");
    }
}
