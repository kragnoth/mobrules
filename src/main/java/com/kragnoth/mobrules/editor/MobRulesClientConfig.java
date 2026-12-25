package com.kragnoth.mobrules.editor;

import net.neoforged.neoforge.common.ModConfigSpec;

/** config/mobrules-client.toml */
public final class MobRulesClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.IntValue PORT;
    public static final ModConfigSpec.BooleanValue ILLAGER_ARMOR;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        ENABLED = b.comment("Allow /mobrules_editor to start the browser editor (localhost only, needs the link's token).")
                .define("editorEnabled", true);
        PORT = b.comment("Preferred port for the editor (a free one is picked if it's taken).")
                .defineInRange("editorPort", 25599, 1024, 65535);
        ILLAGER_ARMOR = b.comment("Show the armor that pillagers, vindicators, evokers and illusioners wear. Vanilla never draws it.",
                        "Turn this off if another mod already does.")
                .define("illagerArmor", true);
        SPEC = b.build();
    }

    private MobRulesClientConfig() {}
}
