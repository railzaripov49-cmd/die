package com.sandevistan.mixin;

import com.sandevistan.ScanMode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    // Включаем обычную обводку (как у подсвеченных существ) для мобов в радиусе сканера.
    @Inject(method = "hasOutline", at = @At("RETURN"), cancellable = true, require = 0)
    private void sandevistan$outline(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() && ScanMode.isOutlined(entity)) {
            cir.setReturnValue(true);
        }
    }
}
