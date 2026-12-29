package com.whitemode.mixin;

import com.whitemode.client.Flight;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** White players can look around without the up/down limit. */
@Mixin(Entity.class)
public abstract class EntityTurnMixin {
    @Inject(method = "turn(DD)V", at = @At("HEAD"), cancellable = true)
    private void whitemode$freeLook(double yaw, double pitch, CallbackInfo ci) {
        if (Flight.turn((Entity) (Object) this, yaw, pitch)) ci.cancel();
    }
}
