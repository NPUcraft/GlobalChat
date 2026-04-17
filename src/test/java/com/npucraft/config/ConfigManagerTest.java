package com.npucraft.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;

class ConfigManagerTest {
    @TempDir
    Path tempDir;

    @Test
    void loadTreatsDefaultAutoOnJoinAsFirstChannel() throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
            language: zh_CN
            channels:
              lobby:
                format: "<white>{message}</white>"
              games:
                format: "<green>{message}</green>"
            chat:
              auto-on-join: "default"
            """);

        ConfigManager manager = new ConfigManager(mock(Logger.class), tempDir);
        ConfigManager.PluginConfig config = manager.load();

        assertTrue(config.chat().autoOnJoin().isPresent());
        assertEquals("", config.chat().autoOnJoin().orElseThrow());
        assertEquals("lobby", config.defaultChannelId());
    }

    @Test
    void loadTreatsEmptyAutoOnJoinAsFirstChannel() throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
            language: zh_CN
            channels:
              lobby:
                format: "<white>{message}</white>"
            chat:
              auto-on-join: ""
            """);

        ConfigManager manager = new ConfigManager(mock(Logger.class), tempDir);
        ConfigManager.PluginConfig config = manager.load();

        assertTrue(config.chat().autoOnJoin().isPresent());
        assertEquals("", config.chat().autoOnJoin().orElseThrow());
    }

    @Test
    void loadServerDisplayNamesForChatTemplates() throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
            language: zh_CN
            channels:
              lobby:
                format: "<white>{server}</white>"
            chat:
              server-display-names:
                lobby: "大厅"
                Survival: "生存"
            """);

        ConfigManager manager = new ConfigManager(mock(Logger.class), tempDir);
        ConfigManager.PluginConfig config = manager.load();

        assertEquals("大厅", config.chat().resolveServerDisplayName("lobby"));
        assertEquals("生存", config.chat().resolveServerDisplayName("survival"));
        assertEquals("other", config.chat().resolveServerDisplayName("other"));
    }

    @Test
    void loadTreatsOffLikeDisabledAutoOnJoin() throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
            language: zh_CN
            channels:
              lobby:
                format: "<white>{message}</white>"
            chat:
              auto-on-join: "off"
            """);

        ConfigManager manager = new ConfigManager(mock(Logger.class), tempDir);
        ConfigManager.PluginConfig config = manager.load();

        assertFalse(config.chat().autoOnJoin().isPresent());
    }
}
