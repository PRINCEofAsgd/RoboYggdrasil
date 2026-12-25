package org.roboyggdrasil.core;

public record EpisodeId(String source, String revision, long episodeIndex) {
    public EpisodeId {
        if (source == null || source.isBlank() || revision == null || revision.isBlank() || episodeIndex < 0) {
            throw new IllegalArgumentException("轨迹需要数据源、修订和非负原编号");
        }
    }
}
