package org.a8043.cwaFX.configurationfixture.separate;

import org.a8043.cwaFX.annotations.Settings;

public class SeparateSettings {
    private String value = "default";

    public String getValue() { return value; }

    public void setValue(String value) { this.value = value; }

    @Settings("first.json")
    public static class First extends SeparateSettings {}

    @Settings("second.json")
    public static class Second extends SeparateSettings {}
}
