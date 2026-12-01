package org.acme;

/**
 * An application-defined type used as a {@code @PathParam}. The system classloader cannot see it,
 * so any per-call {@code Class.forName(..., TCCL)} on it fails from a non-Quarkus thread.
 */
public enum Kind {
    FORMAL,
    CASUAL
}
