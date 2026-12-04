package com.sandevistan.mixin;

import com.sandevistan.ScanMode;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    // Приближение в режиме сканирования: уменьшаем угол обзора мира (не руки).
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true, require = 0)
    private void sandevistan$zoom(Camera camera, float tickDelta, boolean changingFov,
                                  CallbackInfoReturnable<Double> cir) {
        if (changingFov) {
            double z = ScanMode.zoomFactor();
            if (z > 1.0001) {
                cir.setReturnValue(cir.getReturnValue() / z);
            }
        }
    }
}
