package com.npucraft;

public final class PermissionKeys {
    /** Grants all GlobalChat permissions (plugin-managed). */
    public static final String ADMIN = "globalchat.admin";
    /** Common wildcard convention provided by many permission plugins. */
    public static final String WILDCARD = "*";
    /** Wildcard for this plugin. */
    public static final String WILDCARD_GLOBALCHAT = "globalchat.*";

    public static final String SEND_BASE = "globalchat.send";
    public static final String COMMAND = "globalchat.command";
    public static final String RELOAD = "globalchat.reload";
    public static final String BROADCAST = "globalchat.broadcast";
    public static final String BYPASS_COOLDOWN = "globalchat.bypass.cooldown";

    private PermissionKeys() {
    }

    public static String sendPermissionForChannel(String channelId) {
        return SEND_BASE + "." + channelId;
    }
}
