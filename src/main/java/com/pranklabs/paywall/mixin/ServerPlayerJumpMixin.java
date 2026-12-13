package com.pranklabs.paywall.mixin;

import com.pranklabs.paywall.Feature;
import com.pranklabs.paywall.Gate;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class ServerPlayerJumpMixin {
    @Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
    private void premiumcraft$checkGroundJump(CallbackInfo callback) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (Gate.unlocked(player, Feature.JUMPING)) return;
        int remaining = Gate.trialRemaining(player, Feature.JUMPING);
        if (remaining == 0) {
            callback.cancel();
            return;
        }
        if (!player.onGround() || !player.getLastClientInput().jump()) return;

        Gate.allowOrNag(player, Feature.JUMPING);
    }
}

