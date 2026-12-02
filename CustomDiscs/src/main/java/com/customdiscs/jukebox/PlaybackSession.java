package com.customdiscs.jukebox;

import java.util.UUID;

/** One custom song playing at one jukebox. */
public record PlaybackSession(BlockKey key, String discId, String discName, String soundKey,
                              UUID starter, long startMillis, long endMillis) {}
