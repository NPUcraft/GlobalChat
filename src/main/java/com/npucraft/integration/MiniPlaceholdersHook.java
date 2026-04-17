package com.npucraft.integration;

import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.Optional;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/**
 * Resolves MiniPlaceholders {@link TagResolver}s via the MiniPlaceholders plugin ClassLoader.
 * Avoids compile-time / optional classpath issues when the plugin is absent.
 */
public final class MiniPlaceholdersHook {
    private static final String PLUGIN_ID = "miniplaceholders";
    private static final String API_CLASS = "io.github.miniplaceholders.api.MiniPlaceholders";

    private MiniPlaceholdersHook() {
    }

    public static boolean isPluginPresent(ProxyServer server) {
        return server != null && server.getPluginManager().getPlugin(PLUGIN_ID).isPresent();
    }

    /**
     * Combined global + audience tag resolvers from MiniPlaceholders.
     * Parsing with a non-null {@link net.kyori.adventure.pointer.Pointered} context supplies audience-specific tags.
     */
    public static Optional<TagResolver> tryCombinedResolver(ProxyServer server) {
        if (server == null) {
            return Optional.empty();
        }
        Optional<PluginContainer> container = server.getPluginManager().getPlugin(PLUGIN_ID);
        if (container.isEmpty()) {
            return Optional.empty();
        }
        Optional<?> instance = container.get().getInstance();
        if (instance.isEmpty()) {
            return Optional.empty();
        }
        ClassLoader cl = instance.get().getClass().getClassLoader();
        try {
            Class<?> mp = Class.forName(API_CLASS, true, cl);
            Object global = mp.getMethod("globalPlaceholders").invoke(null);
            Object audience = mp.getMethod("audiencePlaceholders").invoke(null);
            if (!(global instanceof TagResolver g) || !(audience instanceof TagResolver a)) {
                return Optional.empty();
            }
            return Optional.of(TagResolver.resolver(g, a));
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }
}
