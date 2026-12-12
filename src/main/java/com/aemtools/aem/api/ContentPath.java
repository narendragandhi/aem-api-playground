package com.aemtools.aem.api;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;

/** Validates repository paths before using them as HTTP resource paths. */
final class ContentPath {
    private ContentPath() {
    }

    static String encodedBelow(String path, String root) {
        if (path == null || !(path.equals(root) || path.startsWith(root + "/"))
            || Arrays.stream(path.substring(1).split("/", -1))
                .anyMatch(part -> part.isBlank() || part.equals(".") || part.equals("..")
                    || part.codePoints().anyMatch(c -> Character.isISOControl(c) || "\\%?#".indexOf(c) >= 0))) {
            throw new IllegalArgumentException("Expected an absolute repository path at or below " + root);
        }
        try {
            return new URI(null, null, path, null).toASCIIString();
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid repository path", e);
        }
    }
}
