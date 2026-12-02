package com.customdiscs.discs;

import com.customdiscs.resourcepack.PackBuilder;

/**
 * One registered disc. Immutable; persisted in discs.yml.
 *
 * @param texture "specific:name.png", "random:name.png" or "default"
 */
public record DiscRecord(String id, String displayName, String sourceFile, String sourceFormat,
                         double durationSeconds, String texture, boolean available,
                         String signature, long firstSeen) {

    public DiscRecord withAvailable(boolean a) {
        return new DiscRecord(id, displayName, sourceFile, sourceFormat, durationSeconds, texture, a, signature, firstSeen);
    }

    public DiscRecord withTexture(String t) {
        return new DiscRecord(id, displayName, sourceFile, sourceFormat, durationSeconds, t, available, signature, firstSeen);
    }

    /** Sound event key used both in sounds.json and when playing. */
    public String soundKey() {
        return PackBuilder.NAMESPACE + ":" + id;
    }
}
