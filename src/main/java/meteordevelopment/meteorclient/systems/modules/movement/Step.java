/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.movement;

import baritone.api.BaritoneAPI;
import com.google.common.collect.Streams;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.DamageUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;

import java.util.Comparator;
import java.util.Optional;

public class Step extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public final Setting<Double> height = sgGeneral.add(new DoubleSetting.Builder()
        .name("height")
        .description("Step height.")
        .defaultValue(1)
        .min(0)
        .build()
    );

    private final Setting<ActiveWhen> activeWhen = sgGeneral.add(new EnumSetting.Builder<ActiveWhen>()
        .name("active-when")
        .description("Step is active when you meet these requirements.")
        .defaultValue(ActiveWhen.Always)
        .build()
    );

    private final Setting<Boolean> safeStep = sgGeneral.add(new BoolSetting.Builder()
        .name("safe-step")
        .description("Doesn't let you step out of a hole if you are low on health or there is a crystal nearby.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> stepHealth = sgGeneral.add(new IntSetting.Builder()
        .name("step-health")
        .description("The health you stop being able to step at.")
        .defaultValue(5)
        .range(1, 36)
        .sliderRange(1, 36)
        .visible(safeStep::get)
        .build()
    );

    private float prevStepHeight;
    private boolean prevBaritoneAssumeStep;
    private boolean prevBaritoneSprintAscends;

    public Step() {
        super(Categories.Movement, "step", "Allows you to walk up full blocks instantly.");
    }

    @Override
    public void onActivate() {
        prevStepHeight = mc.player.getStepHeight();
        prevBaritoneAssumeStep = BaritoneAPI.getSettings().assumeStep.value;
        prevBaritoneSprintAscends = BaritoneAPI.getSettings().sprintAscends.value;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        boolean work = (activeWhen.get() == ActiveWhen.Always) || (activeWhen.get() == ActiveWhen.Sneaking && mc.player.isSneaking()) || (activeWhen.get() == ActiveWhen.NotSneaking && !mc.player.isSneaking());
        boolean safe = !safeStep.get() || (getHealth() > stepHealth.get() && getHealth() - getExplosionDamage() > stepHealth.get());
        boolean stepping = work && safe;

        mc.player.setStepHeight(stepping ? height.get().floatValue() : prevStepHeight);

        // Tell Baritone that full-block steps do not need a jump while stepping is actually
        // available. This must track the real step height: when safe-step/active-when disables
        // stepping (restoring the vanilla step height), Baritone must go back to normal jumps
        // instead of refusing to jump while it cannot step. Sprint-ascend jumps are disabled
        // while stepping because Baritone's path executor forces a jump on sprint ascents even
        // when assumeStep is set.
        boolean canStepFullBlock = stepping && height.get() >= 1.0;
        BaritoneAPI.getSettings().assumeStep.value = canStepFullBlock || prevBaritoneAssumeStep;
        BaritoneAPI.getSettings().sprintAscends.value = canStepFullBlock ? false : prevBaritoneSprintAscends;
    }

    @Override
    public void onDeactivate() {
        mc.player.setStepHeight(prevStepHeight);
        BaritoneAPI.getSettings().assumeStep.value = prevBaritoneAssumeStep;
        BaritoneAPI.getSettings().sprintAscends.value = prevBaritoneSprintAscends;
    }

    private float getHealth(){
        return mc.player.getHealth() + mc.player.getAbsorptionAmount();
    }

    private double getExplosionDamage(){
        Optional<EndCrystalEntity> crystal = Streams.stream(mc.world.getEntities())
                .filter(entity -> entity instanceof EndCrystalEntity)
                .filter(Entity::isAlive)
                .max(Comparator.comparingDouble(o -> DamageUtils.crystalDamage(mc.player, o.getPos())))
                .map(entity -> (EndCrystalEntity) entity);
        return crystal.map(endCrystalEntity -> DamageUtils.crystalDamage(mc.player, endCrystalEntity.getPos())).orElse(0.0);
    }

    public enum ActiveWhen {
        Always,
        Sneaking,
        NotSneaking
    }
}
