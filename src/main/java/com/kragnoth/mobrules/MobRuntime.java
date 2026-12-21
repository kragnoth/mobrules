package com.kragnoth.mobrules;

import com.kragnoth.mobrules.rule.Rule;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerBossEvent;
import org.jspecify.annotations.Nullable;

/** What the engine keeps for a mob with rules while it is loaded. Attached to the mob, never saved. */
final class MobRuntime {
    /** {@link RuleManager#generation()} the fields below were worked out for; -1 = work them out again. */
    int generation = -1;
    List<Rule> rules = List.of();
    boolean ticks;
    @Nullable ServerBossEvent bar;
    RuleEngine.@Nullable AbilityState abilities;
    /** Rules whose goals this mob already has. */
    final Set<String> goals = new HashSet<>();
}
