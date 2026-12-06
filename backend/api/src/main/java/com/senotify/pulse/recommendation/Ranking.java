package com.senotify.pulse.recommendation;

import java.util.List;

/** A ranked feed plus the version of the model that produced it. Also the wire format of {@code /internal/for-you}. */
public record Ranking(String modelVersion, List<RankedEntry> entries) {
}
