/*
 * High-speed traversal controller - observe external Baritone cancels (#stop/#cancel).
 */
package meteordevelopment.meteorclient.mixin.baritone;

import baritone.behavior.PathingBehavior;
import meteordevelopment.meteorclient.traversal.TraversalController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PathingBehavior.class, remap = false)
public class PathingBehaviorMixin {
    @Inject(method = "cancelEverything()Z", at = @At("HEAD"), remap = false)
    private void traversal$onCancelEverything(CallbackInfoReturnable<Boolean> cir) {
        try {
            TraversalController.get().onExternalCancel("cancelEverything");
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "forceCancel()V", at = @At("HEAD"), remap = false)
    private void traversal$onForceCancel(CallbackInfo ci) {
        try {
            TraversalController.get().onExternalCancel("forceCancel");
        } catch (Throwable ignored) {
        }
    }
}
