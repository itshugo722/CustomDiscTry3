package com.customdiscs.resourcepack;

import java.nio.file.Path;

public record PackResult(boolean success, Path zip, String sha1, long sizeBytes, int discCount,
                         String error, long timestamp) {

    public static PackResult failure(Path zip, String error) {
        return new PackResult(false, zip, "", 0, 0, error, System.currentTimeMillis());
    }

    public static PackResult none() {
        return new PackResult(false, null, "", 0, 0, "No pack has been generated yet.", 0);
    }
}
