package com.whitemode.mixin;

import com.whitemode.Net;
import com.whitemode.client.ClientState;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.util.Mth;
import com.whitemode.client.Flight;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Third person arm poses for the glass sword. */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin {
    @Shadow @Final public ModelPart head;
    @Shadow @Final public ModelPart hat;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;
    @Shadow @Final public ModelPart rightLeg;
    @Shadow @Final public ModelPart leftLeg;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void whitemode$pose(LivingEntity entity, float a, float b, float c, float d, float e, CallbackInfo ci) {
        if (!(entity instanceof Player)) return;
        ClientState.Info i = ClientState.get(entity.getUUID());
        if (!i.white) return;
        float pi = (float) Math.PI, half = pi / 2;
        // floating pose: smooth, no walking cycle at all. d is the age in ticks
        float partial = d - (float) Math.floor(d);
        float fwd = Mth.lerp(partial, i.forwardOld, i.forward), lean = Mth.lerp(partial, i.strafeOld, i.strafe);
        float dash = Mth.lerp(partial, i.dashOld, i.dashAmount), calm = 1 - dash;
        float bob = (float) Math.sin(d * .07f), bob2 = (float) Math.sin(d * .06f + 1.7f);
        whitemode$set(rightArm, -.3f * calm + bob * .05f * calm + fwd * .25f * calm, 0, .08f + bob * .03f + lean * .15f * calm);
        whitemode$set(leftArm, .25f * dash + fwd * .55f * calm + bob2 * .05f, 0, -.14f - bob * .04f + lean * .15f * calm);
        whitemode$set(rightLeg, (.1f + bob * .07f + fwd * .3f) * calm, 0, .04f + lean * .2f * calm);
        whitemode$set(leftLeg, (-.05f + bob2 * .07f + fwd * .45f) * calm - .04f * dash, 0, -.04f + lean * .2f * calm);
        // the head keeps facing exactly where the player looks
        Vector3f angles = Flight.bodyRotationFor(i, partial).conjugate().mul(i.look).getEulerAnglesYXZ(new Vector3f());
        head.xRot = Mth.clamp(angles.x, -1.35f, 1.35f);
        head.yRot = Mth.clamp(-angles.y, -1.35f, 1.35f);
        head.zRot = Mth.clamp(-angles.z, -.8f, .8f);
        hat.xRot = head.xRot;
        hat.yRot = head.yRot;
        hat.zRot = head.zRot;
        if (i.action == Net.R_CHARGE) {
            whitemode$set(rightArm, -1.35f, -.3f, 0);
            whitemode$set(leftArm, -1.35f, .65f, 0);
        } else if (i.action == Net.GUARD && i.guardAnim == 0) {
            float up = Math.min(1, (i.guardTicks + partial) / 5f);
            whitemode$set(rightArm, -.3f - 1.35f * up, -.65f * up, 0);
            if (i.low()) whitemode$set(leftArm, -1.55f * up, .6f * up, 0);
        } else if (i.action == Net.R_LOCK || i.action == Net.AIM) {
            whitemode$set(rightArm, -half + head.xRot, head.yRot, 0);
            if (i.action == Net.R_LOCK) whitemode$set(leftArm, -half + head.xRot, head.yRot + .55f, 0);
        } else if (i.swingAge < 6) {
            float p = Math.min(1, i.swingAge / 4f);
            float side = i.swingSide * (1 - 2 * p);
            float tilt = (float) Math.toRadians(i.swingTilt);
            whitemode$set(rightArm, -half - side * tilt, -side * 1.1f, 0);
        } else if (i.guardAnim > 0) {
            float t = (8 - i.guardAnim) / 8f;
            float wave = (float) Math.sin(t * pi * 2);
            float push = (float) Math.sin(t * pi);
            switch (i.guardPose()) {
                case 0 -> whitemode$set(rightArm, -1.1f + wave * .25f, wave * .9f, 0);
                case 1 -> whitemode$set(rightArm, -1.5f, -.6f + wave * .8f, 0);
                case 2 -> whitemode$set(rightArm, -2.3f + t * 1.9f, .6f - t * 1.3f, 0);
                case 3 -> whitemode$set(rightArm, -2.55f - push * .15f, -.55f, 0);
                case 4 -> whitemode$set(rightArm, -.2f - t * 1.9f, .5f - t, 0);
                case 5 -> whitemode$set(rightArm, .55f + push * .45f, .2f, .15f);
                case 6 -> whitemode$set(rightArm, -3.35f - push * .25f, 0, .35f);
                case 7 -> whitemode$set(rightArm, .45f + push * .3f, wave * .4f, 1.35f);
                case 8 -> { whitemode$set(rightArm, -1.45f - push * .15f, -.35f, 0); whitemode$set(leftArm, -1.5f, .6f, 0); }
                case 9 -> { whitemode$set(rightArm, -2.5f - push * .15f, -.35f, 0); whitemode$set(leftArm, -2.5f, .5f, 0); }
                case 10 -> { whitemode$set(rightArm, -3.4f - push * .2f, 0, .35f); whitemode$set(leftArm, -3.4f - push * .2f, 0, -.35f); }
                default -> { whitemode$set(rightArm, .7f + push * .2f, -.3f, -.2f); whitemode$set(leftArm, .7f + push * .2f, .3f, .2f); }
            }
        }
        if (i.stabAge < 45) { // both the draw back and the thrust
            float x = i.stabAge >= 24 ? -half + head.xRot : i.stabAge > 6 ? -.35f : -half + head.xRot;
            whitemode$set(rightArm, x, head.yRot, 0);
            whitemode$set(leftArm, x, head.yRot + .55f, 0);
        }
        if (i.parryAge < 8) {
            float k = Math.min(1, (i.parryAge + partial) / 2.5f);
            whitemode$set(rightArm, -.3f - 1.4f * k, .5f - 1.35f * k, 0);
        }
        if (i.punchAge < 7) whitemode$set(leftArm, -half + head.xRot, head.yRot + .1f, 0);
        else if (i.action == Net.GRAB) whitemode$set(leftArm, -half - .2f + head.xRot, head.yRot, 0);
    }

    private static void whitemode$set(ModelPart part, float x, float y, float z) {
        part.xRot = x;
        part.yRot = y;
        part.zRot = z;
    }
}
