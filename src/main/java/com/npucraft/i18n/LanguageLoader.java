package com.npucraft.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.yaml.snakeyaml.Yaml;

public final class LanguageLoader {
    private static final String LANG_DIR = "lang";

    private LanguageLoader() {
    }

    /**
     * 优先 {@code <dataDirectory>/lang/<locale>.yml}，否则 classpath {@code lang/<locale>.yml}。
     */
    public static Map<String, String> load(String normalizedLocale, Path dataDirectory, Logger logger) {
        Objects.requireNonNull(normalizedLocale, "locale");
        if (dataDirectory != null) {
            Path userFile = dataDirectory.resolve(LANG_DIR).resolve(normalizedLocale + ".yml");
            if (Files.isRegularFile(userFile)) {
                try (InputStream in = Files.newInputStream(userFile)) {
                    return parseYaml(in);
                } catch (Exception ex) {
                    if (logger != null) {
                        logger.error("[GlobalChat] 语言文件 {} 读取失败: {}", userFile, ex.getMessage());
                    }
                }
            }
        }
        String resourcePath = LANG_DIR + "/" + normalizedLocale + ".yml";
        try (InputStream in = LanguageLoader.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                return Map.of();
            }
            return parseYaml(in);
        } catch (Exception ex) {
            if (logger != null) {
                logger.warn("[GlobalChat] 加载内置语言 {} 失败: {}", resourcePath, ex.getMessage());
            }
            return Map.of();
        }
    }

    public static boolean localeFileExists(String normalizedLocale, Path dataDirectory) {
        if (normalizedLocale == null || normalizedLocale.isBlank()) {
            return false;
        }
        if (dataDirectory != null) {
            Path userFile = dataDirectory.resolve(LANG_DIR).resolve(normalizedLocale + ".yml");
            if (Files.isRegularFile(userFile)) {
                return true;
            }
        }
        String resourcePath = LANG_DIR + "/" + normalizedLocale + ".yml";
        try (InputStream in = LanguageLoader.class.getClassLoader().getResourceAsStream(resourcePath)) {
            return in != null;
        } catch (IOException e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> parseYaml(InputStream in) {
        Yaml yaml = new Yaml();
        Object root = yaml.load(in);
        if (!(root instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : raw.entrySet()) {
            if (e.getKey() instanceof String k) {
                Object v = e.getValue();
                if (v instanceof String s) {
                    out.put(k, s);
                } else if (v != null) {
                    out.put(k, String.valueOf(v));
                }
            }
        }
        return Collections.unmodifiableMap(out);
    }
}
