package io.github.devpulse.execution;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The immutable inputs of a run, written once when the run starts and never rewritten.
 *
 * <p>Execution state lives in the workspace's run database and changes constantly; this manifest
 * does not. A retry compares a later configuration against these fingerprints to decide which nodes
 * are still valid, so keeping them in a separate file means a state update can never corrupt the
 * evidence a retry depends on.
 *
 * <p>The optional {@link WorkflowRef} records the workflow file and content that produced the plan.
 */
public record PlanManifest(
        String target,
        String workspace,
        int parallelism,
        String bash,
        String toolVersion,
        String parentRunId,
        Map<String, Node> nodes,
        WorkflowRef workflow,
        List<String> tags,
        List<String> skipTags) {

    /** One node's execution-relevant definition, fingerprinted. */
    public record Node(
            String name,
            String fingerprint,
            List<String> needs,
            String action,
            String displayName) {
        public Node(String name, String fingerprint, List<String> needs) {
            this(name, fingerprint, needs, null, null);
        }

        public Node {
            needs = List.copyOf(needs);
        }
    }

    /**
     * The workflow a run belongs to.
     *
     * @param id the workflow id (the file stem)
     * @param path the path as the user gave it, relative to the workspace when possible
     * @param revision legacy revision field, unused for file-based runs
     * @param hash the SHA-256 of the file content at submission time
     * @param source project, user, or explicit path
     * @param content the workflow content captured at submission time
     */
    public record WorkflowRef(
            String id, String path, Integer revision, String hash, String source, String content) {
        public WorkflowRef(String id, String path, Integer revision, String hash) {
            this(id, path, revision, hash, null, null);
        }
    }

    public PlanManifest {
        var copy = new LinkedHashMap<String, Node>();
        nodes.forEach(copy::put);
        nodes = Collections.unmodifiableMap(copy);
        tags = tags == null ? List.of() : List.copyOf(tags);
        skipTags = skipTags == null ? List.of() : List.copyOf(skipTags);
    }

    public PlanManifest(
            String target,
            String workspace,
            int parallelism,
            String bash,
            String toolVersion,
            String parentRunId,
            Map<String, Node> nodes,
            WorkflowRef workflow) {
        this(
                target,
                workspace,
                parallelism,
                bash,
                toolVersion,
                parentRunId,
                nodes,
                workflow,
                List.of(),
                List.of());
    }

    /** A plan recorded before workflow identity existed, or one with no workflow file behind it. */
    public PlanManifest(
            String target,
            String workspace,
            int parallelism,
            String bash,
            String toolVersion,
            String parentRunId,
            Map<String, Node> nodes) {
        this(target, workspace, parallelism, bash, toolVersion, parentRunId, nodes, null);
    }
}
