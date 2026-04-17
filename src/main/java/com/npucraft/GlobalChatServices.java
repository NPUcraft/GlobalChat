package com.npucraft;

import com.npucraft.chat.ChannelStateService;
import com.npucraft.chat.ChatCooldownService;
import com.npucraft.chat.ChatHistoryService;
import com.npucraft.chat.GlobalChatDispatchService;
import com.npucraft.chat.MessageFormatter;
import com.npucraft.config.ConfigManager.PluginConfig;
import com.npucraft.i18n.LanguageService;

public final class GlobalChatServices {
    private final ChannelStateService channelState = new ChannelStateService();
    private final ChatCooldownService chatCooldown = new ChatCooldownService();
    private final ChatHistoryService history = new ChatHistoryService();
    private volatile PluginConfig config;
    private volatile MessageFormatter formatter;
    private volatile LanguageService languageService;
    private volatile GlobalChatDispatchService dispatch;

    public ChannelStateService channelState() {
        return channelState;
    }

    public ChatCooldownService chatCooldown() {
        return chatCooldown;
    }

    public ChatHistoryService history() {
        return history;
    }

    public GlobalChatDispatchService dispatch() {
        return dispatch;
    }

    public void setDispatch(GlobalChatDispatchService dispatch) {
        this.dispatch = dispatch;
    }

    public PluginConfig config() {
        return config;
    }

    public void setConfig(PluginConfig config) {
        this.config = config;
    }

    public MessageFormatter formatter() {
        return formatter;
    }

    public void setFormatter(MessageFormatter formatter) {
        this.formatter = formatter;
    }

    public LanguageService language() {
        return languageService;
    }

    public void setLanguage(LanguageService languageService) {
        this.languageService = languageService;
    }
}
