package com.sandevistan;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

/** Считает, насколько блок уже сломан, пока игрок держит кнопку удара. Нужен только для HUD сканера. */
public final class BlockBreakTracker {
    private static BlockPos pos;
    private static float progress;

    private BlockBreakTracker() {}

    public static BlockPos pos() {
        return pos;
    }

    public static float progress() {
        return progress;
    }

    private static void reset() {
        pos = null;
        progress = 0f;
    }

    public static void tick(MinecraftClient mc) {
        if (!ScanMode.isOn() || mc.world == null || mc.player == null) {
            reset();
            return;
        }
        HitResult hr = mc.crosshairTarget;
        if (mc.options.attackKey.isPressed() && hr instanceof BlockHitResult b
                && hr.getType() == HitResult.Type.BLOCK) {
            BlockPos p = b.getBlockPos();
            BlockState st = mc.world.getBlockState(p);
            if (st.isAir()) {
                reset();
                return;
            }
            if (pos == null || !p.equals(pos)) {
                pos = p.toImmutable();
                progress = 0f;
            }
            progress = Math.min(1f, progress + st.calcBlockBreakingDelta(mc.player, mc.world, p));
        } else {
            reset();
        }
    }
}
