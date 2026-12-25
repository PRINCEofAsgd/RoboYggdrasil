package org.roboyggdrasil.quality;

import java.util.List;
import java.util.Map;

public interface Rule {
    record Definition(String id, String version, String appliesTo, List<String> dependencies,
                      Map<String, Long> parameters) {}

    Definition definition();

    void evaluate(Review review);
}
