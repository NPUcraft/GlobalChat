package com.npucraft.config;

import com.npucraft.config.ConfigManager.PluginConfig;
import com.npucraft.i18n.LanguageLoader;
import com.npucraft.i18n.LanguageService;
import java.nio.file.Path;
import java.util.Optional;
import org.slf4j.Logger;

public final class ConfigValidator {
    private ConfigValidator() {
    }

    public static void validate(PluginConfig config, Path dataDirectory, Logger log) {
        if (config == null || log == null) {
            return;
        }
        String key = LanguageService.normalizedLocaleKey(config.language());
        if (!LanguageLoader.localeFileExists(key, dataDirectory)) {
            log.warn("[GlobalChat] language=\"{}\" 无对应语言文件 lang/{}.yml（数据目录或插件 jar），将回退为简体中文。", config.language(), key);
        }

        for (ChatChannelDefinition ch : config.channels()) {
            if (ch.format() == null || ch.format().isBlank()) {
                log.warn("[GlobalChat] 频道 \"{}\" 的 format 为空或缺失，请检查 config.yml。", ch.id());
            } else if (!ch.format().contains("{message}")) {
                log.warn("[GlobalChat] 频道 \"{}\" 的 format 未包含占位符 {message}，聊天正文可能不会显示。", ch.id());
            }
        }

        var chat = config.chat();
        Optional<String> auto = chat.autoOnJoin();
        if (auto.isPresent()) {
            String spec = auto.get();
            String targetId = spec.isEmpty() ? config.defaultChannelId() : spec;
            if (config.channelById(targetId) == null) {
                log.warn("[GlobalChat] chat.auto-on-join 指向未知频道 \"{}\"，进服时将不会自动开启。", targetId);
            }
        }
        if (chat.historyShowOnJoin() && chat.historyMaxEntries() <= 0) {
            log.warn("[GlobalChat] 已开启 chat.history-show-on-join，但 history-max-entries 为 0，进服历史将不会显示。");
        }
        if (chat.historyShowOnJoin() && chat.historyOnJoinLines() > chat.historyMaxEntries() && chat.historyMaxEntries() > 0) {
            log.info("[GlobalChat] chat.history-on-join-lines ({}) 大于 history-max-entries ({}); 实际只会显示已记录条数内的消息。",
                chat.historyOnJoinLines(), chat.historyMaxEntries());
        }

        var fs = config.adminBroadcast().fullscreenTitle();
        if (fs.fadeInTicks() == 0 && fs.stayTicks() == 0 && fs.fadeOutTicks() == 0) {
            log.warn("[GlobalChat] admin-broadcast.fullscreen 的 fade-in / stay / fade-out 均为 0；"
                + "执行 /gb title 或 both 时标题可能几乎不可见。");
        }
    }
}
