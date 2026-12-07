package org.catalogueoflife.garrulus.store.task;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A task as the admin list shows it: {@link Task} without the lock, plus when its last attempt started and when it
 * ended (DONE or DEAD).
 */
public record TaskRow(
    long id,
    String type,
    String payload,
    TaskPriority priority,
    TaskState state,
    int attempts,
    Instant runAfter,
    @Nullable String lastError,
    @Nullable String dedupKey,
    Instant created,
    @Nullable Instant started,
    @Nullable Instant finished) {
}
