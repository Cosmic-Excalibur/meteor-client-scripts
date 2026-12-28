/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin.baritone;

import baritone.api.pathing.path.IPathExecutor;
import baritone.pathing.path.PathExecutor;
import meteordevelopment.meteorclient.traversal.TraversalController;
import meteordevelopment.meteorclient.systems.scripts.api.BaritoneSpeedFollower;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Routes Baritone's PathExecutor tick to the speed-aware traversal controller (user Speed Vanilla
 * or script Baritone speed) and keeps the sequential fallback follower for Speed modes the
 * controller does not handle. When the controller yields a path to original Baritone (water,
 * PILLAR, fall-flying, climbing, vehicle), the fallback also stays out of the way.
 */
@Mixin(value = PathExecutor.class, remap = false)
public abstract class PathExecutorSpeedMixin {
    @Inject(method = "a()Z", at = @At("HEAD"), cancellable = true, remap = false)
    private void meteor$speedAwarePathFollower(CallbackInfoReturnable<Boolean> cir) {
        // The traversal controller is the primary execution engine (user Speed Vanilla and
        // script Baritone speed). Only when it is inactive/unsupported does the sequential
        // fallback follower take over (e.g. non-Vanilla Speed modes or non-custom-goal paths).
        Boolean handled = TraversalController.get().onExecutorTick((IPathExecutor) (Object) this);
        if (handled != null) {
            cir.setReturnValue(handled);
            return;
        }
        // The controller yielded this path to original Baritone (water/PILLAR/fall-flying/...):
        // the fallback follower must not fight it either; let the original PathExecutor run.
        if (TraversalController.get().isYielding()) return;
        Boolean result = BaritoneSpeedFollower.tick((IPathExecutor) (Object) this);
        if (result != null) cir.setReturnValue(result);
    }
}
