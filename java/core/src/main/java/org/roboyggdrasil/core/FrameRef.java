package org.roboyggdrasil.core;

import java.util.Objects;

/** 物理行从零计数。保留异常的原帧号和时间戳，供后续质检。 */
public record FrameRef(EpisodeId episode, FileRef file, long row, long frameIndex, double timestampSeconds) {
    public FrameRef {
        Objects.requireNonNull(episode);
        Objects.requireNonNull(file);
        if (row < 0) {
            throw new IllegalArgumentException("文件内行号不能为负");
        }
    }
}
