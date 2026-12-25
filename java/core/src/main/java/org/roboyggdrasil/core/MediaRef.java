package org.roboyggdrasil.core;

import java.util.Objects;

public record MediaRef(EpisodeId episode, String camera, FileRef file, long startUs, long endUs) {
    public MediaRef {
        Objects.requireNonNull(episode);
        Objects.requireNonNull(file);
        if (camera == null || camera.isBlank() || startUs < 0 || endUs <= startUs) {
            throw new IllegalArgumentException("需要相机键和非空的媒体区间");
        }
    }

    public boolean contains(long fileTimeUs) {
        return startUs <= fileTimeUs && fileTimeUs < endUs;
    }
}
