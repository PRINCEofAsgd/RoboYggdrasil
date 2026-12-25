package org.roboyggdrasil.core;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

public record SourceManifest(String sourceRoot, List<FileRef> files,
                             @JsonInclude(JsonInclude.Include.NON_EMPTY) ObjectNode metadata) {
    public SourceManifest(String sourceRoot, List<FileRef> files) {
        this(sourceRoot, files, JsonNodeFactory.instance.objectNode());
    }

    public SourceManifest {
        if (sourceRoot == null || sourceRoot.isBlank() || files == null || files.isEmpty()) {
            throw new IllegalArgumentException("清单需要源目录和文件引用");
        }
        files = List.copyOf(files);
        metadata = metadata.deepCopy();
    }

    @Override
    public ObjectNode metadata() {
        return metadata.deepCopy();
    }
}
