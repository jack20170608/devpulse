package io.github.devpulse.bash;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class ProcessTree {
    private ProcessTree() {}

    static void terminate(ProcessHandle root, BashShell bash, Path directory) throws IOException {
        var interrupted = Thread.interrupted();
        var rootStarted = root.info().startInstant();
        IOException failure = null;
        try {
            List<Target> targets;
            try {
                targets = snapshot(root, bash, directory);
            } catch (IOException exception) {
                failure = exception;
                var nativeTargets = new LinkedHashMap<Long, Target>();
                try {
                    if (rootStarted.isPresent() && root.info().startInstant().equals(rootStarted)) {
                        nativeTargets.put(root.pid(), new Target(root, rootStarted.get()));
                        for (var process : root.descendants().toList()) {
                            add(nativeTargets, process);
                        }
                    }
                } catch (IOException fallback) {
                    failure.addSuppressed(fallback);
                }
                targets = List.copyOf(nativeTargets.values());
            }
            for (var target : targets.reversed()) {
                var process = target.process();
                if (!process.isAlive()) {
                    continue;
                }
                var startedAt = process.info().startInstant();
                if (startedAt.isEmpty()) {
                    var error = new IOException("Cannot verify process identity: " + process.pid());
                    if (failure == null) {
                        failure = error;
                    } else {
                        failure.addSuppressed(error);
                    }
                } else if (startedAt.get().equals(target.startedAt())
                        && !process.destroyForcibly()
                        && process.isAlive()) {
                    var error = new IOException("Cannot terminate process " + process.pid());
                    if (failure == null) {
                        failure = error;
                    } else {
                        failure.addSuppressed(error);
                    }
                }
            }
        } finally {
            if (root.isAlive()
                    && rootStarted.isPresent()
                    && root.info().startInstant().equals(rootStarted)) {
                root.destroyForcibly();
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    static List<Target> snapshot(ProcessHandle root, BashShell bash, Path directory)
            throws IOException {
        var targets = new LinkedHashMap<Long, Target>();
        add(targets, root);
        for (var process : root.descendants().toList()) {
            add(targets, process);
        }
        if (root.isAlive()
                && System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")) {
            addGitBashChildren(targets, bash, directory);
        }
        return List.copyOf(targets.values());
    }

    private static void addGitBashChildren(
            LinkedHashMap<Long, Target> targets, BashShell bash, Path directory)
            throws IOException {
        // Git Bash children may not appear in the Windows ProcessHandle parent tree.
        String output;
        var scanStarted = Instant.now();
        try {
            output =
                    bash.capture(
                            "set -o pipefail; ps -W | awk 'NR > 1 { print $1, $2, $4 }'",
                            directory);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException(
                    "Interrupted while identifying Git Bash child processes.", exception);
        }
        var entries = new ArrayList<Entry>();
        for (var line : output.lines().toList()) {
            var fields = line.trim().split("\\s+");
            if (fields.length != 3) {
                throw new IOException("Invalid Git Bash process listing.");
            }
            try {
                entries.add(
                        new Entry(
                                Long.parseLong(fields[0]),
                                Long.parseLong(fields[1]),
                                Long.parseLong(fields[2])));
            } catch (NumberFormatException exception) {
                throw new IOException("Invalid Git Bash process listing.", exception);
            }
        }
        var parents = new HashSet<Long>();
        for (var entry : entries) {
            var target = targets.get(entry.windowsId());
            if (target != null && target.process().isAlive()) {
                if (!target.process()
                        .info()
                        .startInstant()
                        .filter(target.startedAt()::equals)
                        .isPresent()) {
                    throw new IOException("Process identity changed: " + entry.windowsId());
                }
                parents.add(entry.id());
            }
        }
        if (parents.isEmpty()) {
            throw new IOException("Cannot identify Git Bash process in process listing.");
        }
        Set<Long> discovered = new HashSet<>(parents);
        boolean changed;
        do {
            changed = false;
            for (var entry : entries) {
                if (discovered.contains(entry.parent()) && discovered.add(entry.id())) {
                    var process = ProcessHandle.of(entry.windowsId());
                    if (process.isPresent() && process.get().isAlive()) {
                        var started = verifyListedIdentity(process.get(), scanStarted);
                        targets.putIfAbsent(
                                process.get().pid(), new Target(process.get(), started));
                    }
                    changed = true;
                }
            }
        } while (changed);
    }

    static Instant verifyListedIdentity(ProcessHandle process, Instant scanStarted)
            throws IOException {
        var started = process.info().startInstant();
        if (started.isEmpty() || started.get().isAfter(scanStarted)) {
            throw new IOException("Cannot verify process from Git Bash listing: " + process.pid());
        }
        return started.get();
    }

    private static void add(LinkedHashMap<Long, Target> targets, ProcessHandle process)
            throws IOException {
        var started = process.info().startInstant();
        if (started.isPresent()) {
            targets.putIfAbsent(process.pid(), new Target(process, started.get()));
        } else if (process.isAlive()) {
            throw new IOException("Cannot verify process identity: " + process.pid());
        }
    }

    private record Entry(long id, long parent, long windowsId) {}

    record Target(ProcessHandle process, Instant startedAt) {}
}
