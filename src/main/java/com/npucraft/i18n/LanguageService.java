package com.npucraft.i18n;

import com.npucraft.config.ConfigManager;
import com.npucraft.config.ConfigManager.PluginConfig;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;

public final class LanguageService {
    private static final String ZH_CN = "zh_cn";
    private static final String EN_US = "en_us";

    private final Map<String, String> strings;
    private final String resolvedLocale;
    private final ConfigManager.Messages messageOverrides;

    public LanguageService(PluginConfig config, Path dataDirectory, Logger logger) {
        this.messageOverrides = config.messages();
        String requested = normalizedLocaleKey(config.language());
        Map<String, String> loaded = LanguageLoader.load(requested, dataDirectory, logger);
        if (loaded.isEmpty() && !ZH_CN.equals(requested)) {
            if (logger != null) {
                logger.warn("[GlobalChat] 未找到语言文件 lang/{}.yml，改用 lang/zh_cn.yml。", requested);
            }
            loaded = LanguageLoader.load(ZH_CN, dataDirectory, logger);
            this.resolvedLocale = ZH_CN;
        } else {
            this.resolvedLocale = requested;
        }
        if (loaded.isEmpty() && logger != null) {
            logger.error("[GlobalChat] 语言包为空，界面文案可能无法正常显示。请检查 lang/zh_cn.yml。");
        }
        this.strings = loaded;
    }

    public String resolvedLocale() {
        return resolvedLocale;
    }

    /**
     * 将配置中的语言字符串规范为文件名（不含扩展名）：{@code zh_cn}、{@code en_us} 等。
     * 接受 {@code zh-CN}、{@code zh}、{@code en} 等常见写法；其它值按小写 + 下划线用于 {@code lang/<name>.yml}。
     */
    public static String normalizedLocaleKey(String language) {
        if (language == null || language.isBlank()) {
            return ZH_CN;
        }
        String t = language.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        return switch (t) {
            case "zh", "chinese" -> ZH_CN;
            case "en", "english" -> EN_US;
            default -> t;
        };
    }

    public String get(String key) {
        String fromConfig = overrideFromConfig(key);
        if (fromConfig != null) {
            return fromConfig;
        }
        String value = strings.get(key);
        if (value != null && !value.isBlank()) {
            return value;
        }
        return plainMissingKey(key);
    }

    private String overrideFromConfig(String key) {
        return switch (key) {
            case "chat.no-permission",
                 "command.no-permission" -> nonBlankOrNull(messageOverrides.noPermission());
            case "channel.toggle-on" -> nonBlankOrNull(messageOverrides.toggleOn());
            case "channel.toggle-off" -> nonBlankOrNull(messageOverrides.toggleOff());
            case "command.usage" -> nonBlankOrNull(messageOverrides.usage());
            case "chat.cooldown-wait" -> nonBlankOrNull(messageOverrides.chatCooldown());
            case "chat.server-not-allowed" -> nonBlankOrNull(messageOverrides.serverNotAllowed());
            default -> null;
        };
    }

    private static String nonBlankOrNull(String value) {
        return value != null && !value.isBlank() ? value : null;
    }

    private static String plainMissingKey(String key) {
        String safe = key == null ? "" : key.replace('<', ' ');
        return "<red>Missing language key: " + safe + "</red>";
    }
}
