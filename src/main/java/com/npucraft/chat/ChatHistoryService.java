package com.npucraft.chat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

public final class ChatHistoryService {
    private final Deque<ChatHistoryEntry> deque = new ArrayDeque<>();

    public void record(ChatHistoryEntry entry, int maxEntries) {
        if (maxEntries <= 0 || entry == null) {
            return;
        }
        synchronized (deque) {
            while (deque.size() >= maxEntries) {
                deque.removeFirst();
            }
            deque.addLast(entry);
        }
    }

    /**
     * Up to {@code lastN} most recent entries in chronological order (oldest first within the slice).
     */
    public List<ChatHistoryEntry> snapshotChronological(int lastN) {
        if (lastN <= 0) {
            return List.of();
        }
        synchronized (deque) {
            if (deque.isEmpty()) {
                return List.of();
            }
            List<ChatHistoryEntry> all = new ArrayList<>(deque);
            int from = Math.max(0, all.size() - lastN);
            return Collections.unmodifiableList(new ArrayList<>(all.subList(from, all.size())));
        }
    }

    public int size() {
        synchronized (deque) {
            return deque.size();
        }
    }

    /**
     * Newest-first slice for pagination: page 1 is the newest page.
     */
    public List<ChatHistoryEntry> pageNewestFirst(int pageSize, int pageOneBased) {
        if (pageSize <= 0 || pageOneBased < 1) {
            return List.of();
        }
        synchronized (deque) {
            if (deque.isEmpty()) {
                return List.of();
            }
            List<ChatHistoryEntry> all = new ArrayList<>(deque);
            Collections.reverse(all);
            int from = (pageOneBased - 1) * pageSize;
            if (from >= all.size()) {
                return List.of();
            }
            int to = Math.min(from + pageSize, all.size());
            return Collections.unmodifiableList(new ArrayList<>(all.subList(from, to)));
        }
    }

    public int newestFirstPageCount(int pageSize) {
        if (pageSize <= 0) {
            return 0;
        }
        synchronized (deque) {
            int n = deque.size();
            if (n == 0) {
                return 0;
            }
            return (n + pageSize - 1) / pageSize;
        }
    }
}
