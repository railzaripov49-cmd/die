package com.sandevistan.mixin;

import com.sandevistan.ScanMode;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityMixin {
    // Цвет обводки: красный для целей сканера.
    @Inject(method = "getTeamColorValue", at = @At("HEAD"), cancellable = true, require = 0)
    private void sandevistan$outlineColor(CallbackInfoReturnable<Integer> cir) {
        if (ScanMode.isOutlined((Entity) (Object) this)) {
            cir.setReturnValue(0xFF2A2A);
        }
    }
}
