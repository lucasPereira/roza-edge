package br.dev.lucas.roza;

import java.net.URI;
import java.nio.file.Path;

public interface GitProjectLoaderWatcher extends FileSystemProjectLoaderWatcher {
    default void onCloningStarted(URI repository) {}

    default void onCloningCompleted(Path checkoutDirectory) {}

    default void onCheckoutStarted(String revision) {}

    default void onCheckoutCompleted(String resolvedCommit) {}

    default void onSubmoduleInitializationStarted() {}

    default void onSubmoduleInitialized(Path path) {}

    default void onSubmoduleInitializationCompleted(int totalSubmodules) {}
}
