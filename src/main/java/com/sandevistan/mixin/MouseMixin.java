package com.sandevistan.mixin;

import com.sandevistan.ScanMode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public abstract class MouseMixin {
    // Колёсико в режиме сканирования меняет приближение, а не слот хотбара.
    @Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true, require = 0)
    private void sandevistan$scroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (ScanMode.isOn() && mc.player != null && mc.currentScreen == null) {
            ScanMode.addZoom(vertical);
            ci.cancel();
        }
    }
}
