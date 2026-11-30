package io.github.devpulse.storage.model;

/** Key of one dependency edge. */
public record TaskEdgeKey(String runId, String dependentName, String prerequisiteName) {}
