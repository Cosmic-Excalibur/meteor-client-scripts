/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin.baritone;

import baritone.api.BaritoneAPI;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.movements.MovementParkour;
import baritone.pathing.movement.movements.MovementPillar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * When full-block stepping is actually available (Meteor Step module or the script's step mode
 * has raised the player's step height to at least one block), Baritone should walk up full blocks
 * instead of jumping. Baritone's {@code assumeStep} is only checked by its straight ascend
 * movement; traverse/diagonal movements can still force a jump (for example a wrong-Y traverse or
 * a diagonal ascent). This mixin clears a forced JUMP after the movement update for one-block
 * rises that the player can step up, while leaving jumps for gaps/parkour, pillars and fluids
 * untouched.
 */
@Mixin(value = Movement.class, remap = false)
public abstract class MovementStepMixin {
    @Inject(method = "update", at = @At("RETURN"), remap = false)
    private void meteor$suppressStepJump(CallbackInfoReturnable<MovementStatus> cir) {
        if (mc.player == null || mc.world == null) return;
        if (!mc.player.isOnGround() || mc.player.isTouchingWater() || mc.player.isInLava()) return;

        float stepHeight = mc.player.getStepHeight();
        if (stepHeight < 1.0f) return;

        if ((Object) this instanceof MovementParkour || (Object) this instanceof MovementPillar) return;

        Movement self = (Movement) (Object) this;
        BetterBlockPos src = self.getSrc();
        BetterBlockPos dest = self.getDest();
        if (src == null || dest == null) return;

        int dy = dest.getY() - src.getY();
        if (dy <= 0 || dy > (int) Math.floor(stepHeight)) return;

        BaritoneAPI.getProvider().getPrimaryBaritone().getInputOverrideHandler().setInputForceState(Input.JUMP, false);
    }
}
