package org.a8043.cwaFX.startup;

/**
 * Reports the current operation during a singleton bean's startup initializer.
 * Updates outside the initializer or with startup progress reporting disabled have no effect.
 */
@FunctionalInterface
public interface StartupProgress {
    /**
     * Writes an operation update at the current startup progress.
     *
     * @param operation the operation text
     */
    void setOperation(String operation);
}
