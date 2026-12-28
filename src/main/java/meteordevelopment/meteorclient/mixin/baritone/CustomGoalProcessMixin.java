/*
 * High-speed traversal controller - observe Baritone custom-goal commands (#goto/#goal/...).
 * so speed-aware planner settings are applied before the first plan and restored afterwards.
 */
package meteordevelopment.meteorclient.mixin.baritone;

import baritone.api.pathing.goals.Goal;
import baritone.process.CustomGoalProcess;
import meteordevelopment.meteorclient.traversal.TraversalController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CustomGoalProcess.class, remap = false)
public class CustomGoalProcessMixin {
    @Inject(method = "setGoal", at = @At("HEAD"), remap = false)
    private void traversal$onSetGoal(Goal goal, CallbackInfo ci) {
        try {
            TraversalController.get().onCustomGoalRequested(goal == null ? null : goal.toString());
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "path", at = @At("HEAD"), remap = false)
    private void traversal$onPath(CallbackInfo ci) {
        // Baritone calls path() on every planning attempt (including internal replans after
        // parkour fallback / stuck). It must NOT reset per-goal state (parkourFallback, loop
        // bounds, partial ends); it only re-applies planner settings for the current fallback.
        try {
            TraversalController.get().onCustomGoalPlanning();
        } catch (Throwable ignored) {
        }
    }
}
