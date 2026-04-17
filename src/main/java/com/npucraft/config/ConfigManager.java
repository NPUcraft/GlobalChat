package com.npucraft.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.MarkedYAMLException;

public final class ConfigManager {
    private final Logger logger;
    private final Path dataDirectory;

    public ConfigManager(Logger logger, Path dataDirectory) {
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    public Path getDataDirectory() {
        return dataDirectory;
    }

    public PluginConfig load() throws IOException {
        Files.createDirectories(dataDirectory);
        Path configPath = dataDirectory.resolve("config.yml");
        if (Files.notExists(configPath)) {
            try (InputStream in = Objects.requireNonNull(
                ConfigManager.class.getClassLoader().getResourceAsStream("config.yml"),
                "Missing bundled config.yml"
            )) {
                Files.copy(in, configPath);
            }
        }

        Yaml yaml = new Yaml();
        try (InputStream in = Files.newInputStream(configPath)) {
            Map<String, Object> raw = yaml.load(in);
            if (raw == null) {
                logger.warn("[GlobalChat] config.yml 为空或仅包含注释，将使用默认值填充。");
                raw = new HashMap<>();
            }
            PluginConfig config = PluginConfig.from(raw, logger);
            ConfigValidator.validate(config, dataDirectory, logger);
            return config;
        } catch (MarkedYAMLException ex) {
            var mark = ex.getProblemMark();
            int line = mark != null ? mark.getLine() + 1 : -1;
            logger.error("[GlobalChat] config.yml YAML 格式错误（约第 {} 行）: {}", line > 0 ? line : "?", ex.getProblem());
            logger.error("[GlobalChat] 将使用插件内置默认配置；请修正文件后执行 /g reload。");
            PluginConfig fallback = PluginConfig.from(new HashMap<>(), logger);
            ConfigValidator.validate(fallback, dataDirectory, logger);
            return fallback;
        } catch (Exception ex) {
            logger.error("[GlobalChat] 读取 config.yml 失败: {}。将使用默认配置。", ex.getMessage());
            logger.debug("Config load detail", ex);
            PluginConfig fallback = PluginConfig.from(new HashMap<>(), logger);
            ConfigValidator.validate(fallback, dataDirectory, logger);
            return fallback;
        }
    }

    private static String getString(Map<String, Object> map, String key, String defaultValue) {
        Object value = map.get(key);
        return value instanceof String str && !str.isBlank() ? str : defaultValue;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> getMap(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value instanceof Map<?, ?> nested) {
            return (Map<String, Object>) nested;
        }
        return new HashMap<>();
    }

    private static int getInt(Map<String, Object> map, String key, int defaultValue) {
        Object value = map.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception ignored) {
            return defaultValue;
        }
    }

    private static boolean getBoolean(Map<String, Object> map, String key, boolean defaultValue) {
        Object value = map.get(key);
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String s && !s.isBlank()) {
            return Boolean.parseBoolean(s.trim());
        }
        return defaultValue;
    }

    public record PluginConfig(
        String language,
        List<ChatChannelDefinition> channels,
        Chat chat,
        AdminBroadcast adminBroadcast,
        Messages messages
    ) {
        public static PluginConfig from(Map<String, Object> root, Logger logger) {
            String language = resolveLanguage(root);
            List<ChatChannelDefinition> channels = ensureAtLeastOneChannel(parseChannels(root, logger));
            Chat chat = Chat.from(getMap(root, "chat"), logger);
            AdminBroadcast adminBroadcast = AdminBroadcast.from(getMap(root, "admin-broadcast"), logger);
            Messages messages = Messages.from(getMap(root, "messages"));
            return new PluginConfig(language, channels, chat, adminBroadcast, messages);
        }

        public ChatChannelDefinition channelById(String id) {
            if (id == null) {
                return null;
            }
            for (ChatChannelDefinition ch : channels) {
                if (ch.id().equalsIgnoreCase(id)) {
                    return ch;
                }
            }
            return null;
        }

        public String defaultChannelId() {
            return channels.get(0).id();
        }
    }

    /**
     * 自根节点 {@code language} 读取；缺省为 zh_CN。
     * 若根节点未配置，则回退读取旧键 {@code i18n.language}（兼容已有 config.yml）。
     */
    private static String resolveLanguage(Map<String, Object> root) {
        String fromRoot = getString(root, "language", "");
        if (!fromRoot.isBlank()) {
            return fromRoot;
        }
        return getString(getMap(root, "i18n"), "language", "zh_CN");
    }

    private static List<ChatChannelDefinition> ensureAtLeastOneChannel(List<ChatChannelDefinition> parsed) {
        if (parsed.isEmpty()) {
            return List.of(new ChatChannelDefinition(
                "default",
                "<gray>[{channel}]</gray> <dark_gray>[{server}]</dark_gray> <green>{player}</green><gray>:</gray> <white>{message}</white>",
                List.of(),
                false
            ));
        }
        return parsed;
    }

    @SuppressWarnings("unchecked")
    private static List<ChatChannelDefinition> parseChannels(Map<String, Object> root, Logger logger) {
        Object channelsNode = root.get("channels");
        if (channelsNode instanceof Map<?, ?> rawMap) {
            Map<String, Object> map = (Map<String, Object>) rawMap;
            Map<String, ChatChannelDefinition> byId = new LinkedHashMap<>();
            for (String id : map.keySet()) {
                Object entry = map.get(id);
                if (!(entry instanceof Map<?, ?> entryMap)) {
                    if (logger != null && entry != null) {
                        logger.warn("[GlobalChat] 频道 \"{}\" 的配置不是键值映射（例如缺少缩进），已跳过。", id);
                    }
                    continue;
                }
                Map<String, Object> cm = (Map<String, Object>) entryMap;
                String format = resolveChannelFormat(cm);
                String channelId = sanitizeChannelId(id);
                List<String> chAllowed = parseServerAllowList(cm, "allowed-servers");
                boolean deliverToOptedOut = getBoolean(cm, "deliver-to-opted-out", false)
                    || getBoolean(cm, "deliver-to-off", false)
                    || getBoolean(cm, "deliver-when-off", false);
                if (logger != null && byId.containsKey(channelId)) {
                    logger.warn("[GlobalChat] 频道 id \"{}\" 在 channels 中重复；保留后一次定义。", channelId);
                }
                byId.put(channelId, new ChatChannelDefinition(channelId, format, chAllowed, deliverToOptedOut));
            }
            if (!byId.isEmpty()) {
                return Collections.unmodifiableList(new ArrayList<>(byId.values()));
            }
        }

        return List.of();
    }

    private static String resolveChannelFormat(Map<String, Object> cm) {
        String format = getString(cm, "format", "");
        if (format.isBlank()) {
            return "<gray>[{channel}]</gray> <dark_gray>[{server}]</dark_gray> <green>{player}</green><gray>:</gray> <white>{message}</white>";
        }
        return format;
    }

    private static String sanitizeChannelId(String id) {
        if (id == null || id.isBlank()) {
            return "default";
        }
        return id.trim().toLowerCase();
    }

    /**
     * Server names from config, normalized to lower case. Empty list means all servers participate.
     */
    /**
     * {@code chat.server-display-names}: registration name (lowercase key) → text shown for {@code {server}} in templates.
     */
    private static Map<String, String> parseServerDisplayNames(Map<String, Object> chatMap, Logger logger) {
        Map<String, Object> raw = getMap(chatMap, "server-display-names");
        if (raw.isEmpty()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank()) {
                continue;
            }
            String key = e.getKey().trim().toLowerCase(Locale.ROOT);
            if (key.isBlank()) {
                continue;
            }
            Object v = e.getValue();
            if (v instanceof String s && !s.isBlank()) {
                out.put(key, s);
            } else if (v != null && logger != null) {
                logger.warn("[GlobalChat] chat.server-display-names[\"{}\"] 的值不是非空字符串，已忽略。", e.getKey());
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private static List<String> parseServerAllowList(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value instanceof String single && !single.isBlank()) {
            return List.of(single.trim().toLowerCase(Locale.ROOT));
        }
        if (!(value instanceof List<?> rawList)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : rawList) {
            if (item instanceof String s && !s.isBlank()) {
                out.add(s.trim().toLowerCase(Locale.ROOT));
            }
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * {@code auto-on-join}: {@link Optional#empty()} 表示进服不自动开频道；
     * {@link Optional#of(Object) Optional.of("")} 表示使用配置中的第一个频道；
     * 非空字符串为频道 id（小写）。
     */
    private static Optional<String> parseAutoOnJoin(Map<String, Object> map, Logger logger) {
        if (map.containsKey("auto-on-join")) {
            Object v = map.get("auto-on-join");
            if (v == null) {
                return Optional.empty();
            }
            if (v instanceof Boolean b) {
                return b ? Optional.of("") : Optional.empty();
            }
            if (v instanceof String s) {
                String t = s.trim();
                if ("false".equalsIgnoreCase(t)
                    || "no".equalsIgnoreCase(t)
                    || "off".equalsIgnoreCase(t)) {
                    return Optional.empty();
                }
                if (t.isEmpty() || "default".equalsIgnoreCase(t)) {
                    return Optional.of("");
                }
                return Optional.of(t.toLowerCase(Locale.ROOT));
            }
            if (logger != null) {
                logger.warn("[GlobalChat] chat.auto-on-join 类型无效（应为 false、频道 id 或字符串），已视为不自动开启。");
            }
            return Optional.empty();
        }
        return Optional.empty();
    }

    public record Chat(
        int maxMessageLength,
        String messagePrefix,
        int cooldownSeconds,
        Optional<String> autoOnJoin,
        int historyMaxEntries,
        int historyPageSize,
        boolean historyShowOnJoin,
        int historyOnJoinLines,
        boolean mentionHighlights,
        boolean mentionPingSound,
        boolean logPlayerMessagesToConsole,
        boolean miniPlaceholders,
        Map<String, String> serverDisplayNames
    ) {
        /**
         * Resolves a Velocity server registration name for use in chat templates ({@code {server}}).
         * Keys in {@link #serverDisplayNames()} are matched case-insensitively.
         * Whitelist keys such as {@code allowed-servers} still use registration names only.
         */
        public String resolveServerDisplayName(String registrationName) {
            if (registrationName == null || registrationName.isBlank()) {
                return "unknown";
            }
            String trimmed = registrationName.trim();
            String key = trimmed.toLowerCase(Locale.ROOT);
            String alias = serverDisplayNames.get(key);
            if (alias != null && !alias.isBlank()) {
                return alias;
            }
            return trimmed;
        }
        public static Chat from(Map<String, Object> map, Logger logger) {
            int max = getInt(map, "max-message-length", 256);
            int maxBefore = max;
            if (max < 1) {
                max = 256;
                warnClamp(logger, "chat.max-message-length", maxBefore, max, "小于 1，已改为 256");
            } else if (max > 2048) {
                warnClamp(logger, "chat.max-message-length", maxBefore, 2048, "大于 2048，已限制为 2048");
                max = 2048;
            }

            String messagePrefix = getString(map, "message-prefix", "");

            int cooldown = getInt(map, "cooldown-seconds", 0);
            int coolBefore = cooldown;
            if (cooldown < 0) {
                cooldown = 0;
                warnClamp(logger, "chat.cooldown-seconds", coolBefore, 0, "小于 0，已改为 0");
            } else if (cooldown > 3600) {
                cooldown = 3600;
                warnClamp(logger, "chat.cooldown-seconds", coolBefore, 3600, "大于 3600，已限制为 3600");
            }

            Optional<String> autoJoin = parseAutoOnJoin(map, logger);

            int histMax = getInt(map, "history-max-entries", 50);
            int histMaxBefore = histMax;
            if (histMax < 0) {
                histMax = 0;
                warnClamp(logger, "chat.history-max-entries", histMaxBefore, 0, "小于 0，已关闭历史记录");
            } else if (histMax > 500) {
                histMax = 500;
                warnClamp(logger, "chat.history-max-entries", histMaxBefore, 500, "大于 500，已限制为 500");
            }

            int histPage = getInt(map, "history-page-size", 10);
            int histPageBefore = histPage;
            if (histPage < 1) {
                histPage = 1;
                warnClamp(logger, "chat.history-page-size", histPageBefore, 1, "小于 1，已改为 1");
            } else if (histPage > 50) {
                histPage = 50;
                warnClamp(logger, "chat.history-page-size", histPageBefore, 50, "大于 50，已限制为 50");
            }

            boolean histShowJoin = getBoolean(map, "history-show-on-join", false);

            int histJoinLines = getInt(map, "history-on-join-lines", 5);
            int histJoinBefore = histJoinLines;
            if (histJoinLines < 0) {
                histJoinLines = 0;
                warnClamp(logger, "chat.history-on-join-lines", histJoinBefore, 0, "小于 0，已改为 0");
            } else if (histJoinLines > 50) {
                histJoinLines = 50;
                warnClamp(logger, "chat.history-on-join-lines", histJoinBefore, 50, "大于 50，已限制为 50");
            }

            boolean mentionHi = getBoolean(map, "mention-highlights", true);
            boolean mentionSound = getBoolean(map, "mention-ping-sound", true);
            boolean logChat = getBoolean(map, "log-player-messages-to-console", true);
            boolean miniPh = getBoolean(map, "mini-placeholders", false)
                || getBoolean(map, "mini_placeholders", false);
            Map<String, String> serverNames = parseServerDisplayNames(map, logger);

            return new Chat(
                max,
                messagePrefix,
                cooldown,
                autoJoin,
                histMax,
                histPage,
                histShowJoin,
                histJoinLines,
                mentionHi,
                mentionSound,
                logChat,
                miniPh,
                serverNames
            );
        }

        private static void warnClamp(Logger logger, String key, int raw, int used, String reason) {
            if (logger == null) {
                return;
            }
            logger.warn("[GlobalChat] 配置项 {} 的值 {} 无效（{}），当前使用 {}。", key, raw, reason, used);
        }
    }

    public record AdminBroadcast(
        String format,
        int wrapWidth,
        FullscreenTitleSettings fullscreenTitle
    ) {
        public static AdminBroadcast from(Map<String, Object> map, Logger logger) {
            String format = getString(map, "format",
                "<red>[公告]</red> <yellow>{player}</yellow><gray>:</gray> <white>{message}</white>");
            int wrapWidth = getInt(map, "wrap-width", 48);
            int rawWrapWidth = wrapWidth;
            if (wrapWidth < 0) {
                wrapWidth = 0;
                Chat.warnClamp(logger, "admin-broadcast.wrap-width", rawWrapWidth, 0, "小于 0，已关闭自动换行");
            } else if (wrapWidth > 256) {
                wrapWidth = 256;
                Chat.warnClamp(logger, "admin-broadcast.wrap-width", rawWrapWidth, 256, "大于 256，已限制为 256");
            }
            FullscreenTitleSettings fullscreen = FullscreenTitleSettings.from(getMap(map, "fullscreen"));
            return new AdminBroadcast(format, wrapWidth, fullscreen);
        }
    }

    public enum AdminBroadcastDisplayMode {
        CHAT,
        FULLSCREEN,
        BOTH;

        /**
         * 将命令第一个参数解析为展示方式；若不是明确关键字（含 {@code chat}）则返回 empty，由调用方把整段当作正文。
         */
        public static Optional<AdminBroadcastDisplayMode> parseCommandPrefix(String raw) {
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "chat" -> Optional.of(CHAT);
                case "title" -> Optional.of(FULLSCREEN);
                case "both" -> Optional.of(BOTH);
                default -> Optional.empty();
            };
        }
    }

    public record FullscreenTitleSettings(
        String titleTemplate,
        String subtitleTemplate,
        int fadeInTicks,
        int stayTicks,
        int fadeOutTicks
    ) {
        public static FullscreenTitleSettings from(Map<String, Object> map) {
            String title = getString(map, "title", "<gold><bold>服务器公告</bold></gold>");
            String subtitle = getString(map, "subtitle", "<white>{message}</white>");
            int fadeIn = clampTicks(getInt(map, "fade-in", 10));
            int stay = clampTicks(getInt(map, "stay", 70));
            int fadeOut = clampTicks(getInt(map, "fade-out", 20));
            return new FullscreenTitleSettings(title, subtitle, fadeIn, stay, fadeOut);
        }

        private static int clampTicks(int t) {
            if (t < 0) {
                return 0;
            }
            if (t > 600) {
                return 600;
            }
            return t;
        }
    }

    public record Messages(
        String noPermission,
        String toggleOn,
        String toggleOff,
        String usage,
        String chatCooldown,
        String serverNotAllowed
    ) {
        /** 未写的项视为不覆盖，由根节点 {@code language} 对应内置文案生效。 */
        public static Messages from(Map<String, Object> map) {
            return new Messages(
                getString(map, "no-permission", ""),
                getString(map, "toggle-on", ""),
                getString(map, "toggle-off", ""),
                getString(map, "usage", ""),
                getString(map, "chat-cooldown", ""),
                getString(map, "server-not-allowed", "")
            );
        }
    }
}
