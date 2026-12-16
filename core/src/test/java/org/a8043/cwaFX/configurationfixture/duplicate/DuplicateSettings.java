package org.a8043.cwaFX.configurationfixture.duplicate;

import org.a8043.cwaFX.annotations.Settings;

@Settings("nested/./options.json")
public class DuplicateSettings {
    @Settings("nested\\options.json")
    public static class OtherSettings {}
}
