package com.npucraft.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.npucraft.GlobalChatPlugin;
import com.npucraft.PermissionKeys;
import com.npucraft.GlobalChatServices;
import com.npucraft.chat.ChatListener;
import com.npucraft.chat.MessageFormatter;
import com.npucraft.config.ConfigManager;
import com.npucraft.i18n.LanguageService;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;

@ExtendWith(MockitoExtension.class)
class GlobalChatCommandTest {
    @TempDir
    Path tempDir;

    @Mock
    ProxyServer proxyServer;

    @Mock
    Logger logger;

    private GlobalChatServices services;
    private ConfigManager.PluginConfig config;

    @BeforeEach
    void setUp() {
        services = new GlobalChatServices();
        config = ConfigManager.PluginConfig.from(
            java.util.Map.of(
                "language", "zh_CN",
                "channels", java.util.Map.of(
                    "staff", java.util.Map.of("format", "<white>{message}</white>")
                ),
                "chat", java.util.Map.of(),
                "admin-broadcast", java.util.Map.of(),
                "messages", java.util.Map.of()
            ),
            logger
        );
        services.setConfig(config);
        services.setFormatter(new MessageFormatter(logger));
        services.setLanguage(new LanguageService(config, tempDir, logger));
    }

    @Test
    void onDoesNotEnableChannelWithoutSendPermission() {
        GlobalChatCommand command = new GlobalChatCommand(proxyServer, services, mock(GlobalChatPlugin.class), logger);
        Player player = mock(Player.class);
        SimpleCommand.Invocation invocation = mock(SimpleCommand.Invocation.class);
        UUID playerId = UUID.randomUUID();

        when(invocation.source()).thenReturn(player);
        when(invocation.arguments()).thenReturn(new String[] {"on", "staff"});
        when(player.hasPermission("globalchat.command")).thenReturn(true);
        when(player.hasPermission("globalchat.send.staff")).thenReturn(false);

        command.execute(invocation);

        assertFalse(services.channelState().isEnabled(playerId));
        verify(player).sendMessage(any(Component.class));
    }

    @Test
    void onEnablesChannelWhenPermissionAndServerMatch() {
        GlobalChatCommand command = new GlobalChatCommand(proxyServer, services, mock(GlobalChatPlugin.class), logger);
        Player player = mock(Player.class);
        SimpleCommand.Invocation invocation = mock(SimpleCommand.Invocation.class);

        UUID playerId = UUID.randomUUID();
        when(invocation.source()).thenReturn(player);
        when(invocation.arguments()).thenReturn(new String[] {"on", "staff"});
        when(player.getUniqueId()).thenReturn(playerId);
        when(player.hasPermission("globalchat.command")).thenReturn(true);
        when(player.hasPermission("globalchat.send.staff")).thenReturn(true);

        command.execute(invocation);

        assertTrue(services.channelState().isEnabled(playerId));
    }

    @Test
    void reloadCanRunFromConsole() throws Exception {
        Files.writeString(tempDir.resolve("config.yml"), """
            language: zh_CN
            channels:
              default:
                format: "<white>{message}</white>"
            """);
        GlobalChatPlugin plugin = new GlobalChatPlugin(proxyServer, logger, tempDir);
        Field chatListenerField = GlobalChatPlugin.class.getDeclaredField("chatListener");
        chatListenerField.setAccessible(true);
        chatListenerField.set(plugin, new ChatListener(proxyServer, new GlobalChatServices(), logger, plugin));

        GlobalChatCommand command = new GlobalChatCommand(proxyServer, services, plugin, logger);
        CommandSource console = mock(CommandSource.class);
        SimpleCommand.Invocation invocation = mock(SimpleCommand.Invocation.class);
        ArgumentCaptor<Component> sentMessage = ArgumentCaptor.forClass(Component.class);

        when(invocation.source()).thenReturn(console);
        when(invocation.arguments()).thenReturn(new String[] {"reload"});

        command.execute(invocation);

        verify(console).sendMessage(sentMessage.capture());
        TextComponent text = assertInstanceOf(TextComponent.class, sentMessage.getValue());
        assertTrue(text.content().contains("配置已重载"));
    }

    @Test
    void suggestOffersReloadToConsoleWhenPartialMatches() {
        GlobalChatCommand command = new GlobalChatCommand(proxyServer, services, mock(GlobalChatPlugin.class), logger);
        CommandSource console = mock(CommandSource.class);
        SimpleCommand.Invocation invocation = mock(SimpleCommand.Invocation.class);
        when(invocation.source()).thenReturn(console);
        when(invocation.arguments()).thenReturn(new String[] {"rel"});

        List<String> suggestions = command.suggest(invocation);

        assertEquals(List.of("reload"), suggestions);
    }

    @Test
    void suggestOmitsReloadForPlayerWithoutReloadPermission() {
        GlobalChatCommand command = new GlobalChatCommand(proxyServer, services, mock(GlobalChatPlugin.class), logger);
        Player player = mock(Player.class);
        SimpleCommand.Invocation invocation = mock(SimpleCommand.Invocation.class);
        when(invocation.source()).thenReturn(player);
        when(invocation.arguments()).thenReturn(new String[] {""});
        when(player.hasPermission(anyString())).thenAnswer(inv -> PermissionKeys.COMMAND.equals(inv.getArgument(0, String.class)));

        List<String> suggestions = command.suggest(invocation);

        assertTrue(suggestions.contains("list"));
        assertFalse(suggestions.contains("reload"));
    }

    @Test
    void suggestFiltersOnChannelIdsByPrefix() {
        GlobalChatCommand command = new GlobalChatCommand(proxyServer, services, mock(GlobalChatPlugin.class), logger);
        Player player = mock(Player.class);
        SimpleCommand.Invocation invocation = mock(SimpleCommand.Invocation.class);
        when(invocation.source()).thenReturn(player);
        when(invocation.arguments()).thenReturn(new String[] {"on", "st"});
        when(player.hasPermission(anyString())).thenAnswer(inv -> PermissionKeys.COMMAND.equals(inv.getArgument(0, String.class)));

        List<String> suggestions = command.suggest(invocation);

        assertEquals(List.of("staff"), suggestions);
    }
}
