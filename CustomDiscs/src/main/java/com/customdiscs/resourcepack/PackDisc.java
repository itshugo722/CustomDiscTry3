package com.customdiscs.resourcepack;

import java.nio.file.Path;

/** Input for the pack builder. {@code texture} may be null (vanilla disc model is used). */
public record PackDisc(String id, String displayName, Path ogg, Path texture) {}
