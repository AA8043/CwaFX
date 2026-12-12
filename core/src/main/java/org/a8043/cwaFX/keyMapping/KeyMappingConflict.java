package org.a8043.cwaFX.keyMapping;

import lombok.Value;

/** A pair of actions that can match the same key event in an overlapping focus scope. */
@Value
public class KeyMappingConflict {
    KeyMapping first;
    KeyMapping second;
    Scope scope;

    public enum Scope { GLOBAL, SAME_FOCUS, GLOBAL_AND_FOCUS }

    public KeyMappingConflict(KeyMapping first, KeyMapping second, Scope scope) {
        this.first = first;
        this.second = second;
        this.scope = scope;
    }

}
