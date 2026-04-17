package com.npucraft.util;

import com.npucraft.PermissionKeys;
import com.velocitypowered.api.permission.PermissionSubject;

public final class PermissionUtil {
    private PermissionUtil() {
    }

    /**
     * Permission check with common wildcard conventions.
     *
     * <p>If the permission provider grants OP/admin users {@code *} (or {@code globalchat.*}),
     * this makes them effectively have all GlobalChat permissions by default.</p>
     */
    public static boolean has(PermissionSubject subject, String permission) {
        if (subject == null) {
            return false;
        }
        if (permission == null || permission.isBlank()) {
            return true;
        }
        return subject.hasPermission(permission)
            || subject.hasPermission(PermissionKeys.ADMIN)
            || subject.hasPermission(PermissionKeys.WILDCARD)
            || subject.hasPermission(PermissionKeys.WILDCARD_GLOBALCHAT);
    }
}

