package org.a8043.cwaFX.keyMapping;

/** A pair of actions that can match the same key event in an overlapping focus scope. */
public record KeyMappingConflict(KeyMapping first, KeyMapping second, Scope scope) {
    public enum Scope { GLOBAL, SAME_FOCUS, GLOBAL_AND_FOCUS }
}
