package br.dev.lucas.roza.internal.git;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

record Git(Path directory) {
    String local(String... arguments) {
        return run(null, arguments);
    }

    void remote(GitRemote remote, String... arguments) {
        try (GitTunnel tunnel = new GitTunnel(remote)) {
            run(tunnel, arguments);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not open the Git connection.", exception);
        }
    }

    private String run(GitTunnel tunnel, String... arguments) {
        List<String> command = new ArrayList<>(List.of(
                "git",
                "-c",
                "credential.helper=",
                "-c",
                "core.hooksPath=/dev/null",
                "-c",
                "http.followRedirects=false",
                "-c",
                "fetch.recurseSubmodules=false",
                "-c",
                "submodule.recurse=false"));
        if (tunnel != null) {
            command.add("-c");
            command.add("http.proxy=http://127.0.0.1:%d".formatted(tunnel.port()));
        }
        command.addAll(List.of(arguments));
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile());
        Map<String, String> environment = builder.environment();
        environment.clear();
        environment.put("PATH", System.getenv("PATH"));
        environment.put("LC_ALL", "C");
        environment.put("HOME", "/dev/null");
        environment.put("GIT_CONFIG_GLOBAL", "/dev/null");
        environment.put("GIT_CONFIG_NOSYSTEM", "1");
        environment.put("GIT_LITERAL_PATHSPECS", "1");
        environment.put("GIT_ALLOW_PROTOCOL", tunnel == null ? "" : "https");
        environment.put("GIT_TERMINAL_PROMPT", "0");
        environment.put("GIT_CEILING_DIRECTORIES", directory.getParent().toString());
        try {
            return execute(builder);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not run Git: %s".formatted(exception.getMessage()), exception);
        }
    }

    private static String execute(ProcessBuilder builder) throws IOException {
        Process process = builder.start();
        try {
            process.getOutputStream().close();

            FutureTask<String> output =
                    new FutureTask<>(() -> new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));

            FutureTask<String> errors = new FutureTask<>(() -> {
                byte[] message = process.getErrorStream().readNBytes(8192);
                process.getErrorStream().transferTo(OutputStream.nullOutputStream());
                return new String(message, StandardCharsets.UTF_8).strip();
            });
            Thread.startVirtualThread(output);
            Thread.startVirtualThread(errors);
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                throw new IOException("Git command timed out.");
            }
            if (process.exitValue() != 0) {
                throw new IOException(errors.get());
            }
            return output.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Git operation interrupted.", exception);
        } catch (ExecutionException exception) {
            throw new IOException("Could not read Git output.", exception.getCause());
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }
}
