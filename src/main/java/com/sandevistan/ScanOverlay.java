package com.sandevistan;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

import java.util.List;
import java.util.Locale;

/** HUD режима сканирования: развёртка, рамка и панель с данными о цели под прицелом. */
public final class ScanOverlay {
    private static final int CYAN = 0xFF00F0FF;

    private ScanOverlay() {}

    public static void render(DrawContext ctx, float tickDelta) {
        if (!ScanMode.isOn()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) return;

        TextRenderer tr = mc.textRenderer;
        int w = ctx.getScaledWindowWidth();
        int h = ctx.getScaledWindowHeight();
        float t = mc.player.age + tickDelta;
        double range = ScanMode.range();

        // лёгкая тонировка и линии развёртки
        ctx.fill(0, 0, w, h, 0x1800FFC8);
        for (int y = 0; y < h; y += 3) {
            ctx.fill(0, y, w, y + 1, 0x16000000);
        }
        // бегущая полоса
        int sy = (int) ((t * 6f) % (h + 60)) - 30;
        ctx.fillGradient(0, sy - 28, w, sy, 0x0000F0FF, 0x2800F0FF);
        ctx.fill(0, sy, w, sy + 2, 0x6000F0FF);

        // угловые рамки
        int m = 12;
        int len = 26;
        ctx.fill(m, m, m + len, m + 1, CYAN);
        ctx.fill(m, m, m + 1, m + len, CYAN);
        ctx.fill(w - m - len, m, w - m, m + 1, CYAN);
        ctx.fill(w - m - 1, m, w - m, m + len, CYAN);
        ctx.fill(m, h - m - 1, m + len, h - m, CYAN);
        ctx.fill(m, h - m - len, m + 1, h - m, CYAN);
        ctx.fill(w - m - len, h - m - 1, w - m, h - m, CYAN);
        ctx.fill(w - m - 1, h - m - len, w - m, h - m, CYAN);

        // заголовок, число целей и радиус поиска
        Box box = mc.player.getBoundingBox().expand(range);
        List<LivingEntity> found = mc.world.getEntitiesByClass(LivingEntity.class, box, ScanMode::isOutlined);
        ctx.drawCenteredTextWithShadow(tr, Text.translatable("hud.sandevistan.scan.title"), w / 2, 14, CYAN);
        ctx.drawCenteredTextWithShadow(tr,
                Text.translatable("hud.sandevistan.scan.targets", found.size()), w / 2, 25, 0xFFB8F8FF);
        ctx.drawCenteredTextWithShadow(tr,
                Text.translatable("hud.sandevistan.scan.range", Math.round(range)), w / 2, 36, 0xFFB8F8FF);

        ScanMode.Target target = ScanMode.findTarget(mc, tickDelta);
        int px = w / 2 + 22;
        int py = h / 2 - 22;
        if (target.entity() != null) {
            drawMobPanel(ctx, mc, tr, target.entity(), w, h, px, py);
        } else if (target.block() != null) {
            drawBlockPanel(ctx, mc, tr, target.block(), w, h, px, py);
        }
    }

    // ---------------------------------------------------------------- панель существа

    private static void drawMobPanel(DrawContext ctx, MinecraftClient mc, TextRenderer tr,
                                     LivingEntity e, int w, int h, int px, int py) {
        int nameColor = e instanceof PlayerEntity ? 0xFFD83D : (e instanceof Monster ? 0xFF4D4D : 0x7DFFB0);
        float hp = e.getHealth();
        float max = e.getMaxHealth();
        float ratio = max > 0f ? MathHelper.clamp(hp / max, 0f, 1f) : 0f;
        int segs = Math.round(10f * ratio);
        int hpColor = ratio > 0.5f ? 0x4DFF6A : (ratio > 0.25f ? 0xFFD83D : 0xFF4D4D);

        Text l1 = e.getName().copy().setStyle(Style.EMPTY.withColor(nameColor));
        MutableText l2 = Text.literal("|".repeat(segs)).setStyle(Style.EMPTY.withColor(hpColor));
        l2.append(Text.literal("|".repeat(10 - segs)).setStyle(Style.EMPTY.withColor(0x555555)));
        l2.append(Text.literal(String.format(Locale.ROOT, " %.1f/%.1f", hp, max))
                .setStyle(Style.EMPTY.withColor(0xFFFFFF)));
        Text l3 = Text.literal(String.format(Locale.ROOT, "%.0f m", e.distanceTo(mc.player)))
                .setStyle(Style.EMPTY.withColor(0x00F0FF));

        Text keyName = ScanMode.igniteKey() != null
                ? ScanMode.igniteKey().getBoundKeyLocalizedText() : Text.literal("?");
        int cd = ScanMode.igniteCooldown();
        Text l4 = cd > 0
                ? Text.translatable("hud.sandevistan.scan.script_cd", keyName,
                        String.format(Locale.ROOT, "%.1f", cd / 20f))
                : Text.translatable("hud.sandevistan.scan.script", keyName);
        int scriptColor = cd > 0 ? 0xFF8A8A8A : 0xFFFF8A00;

        int tw = Math.max(Math.max(tr.getWidth(l1), tr.getWidth(l2)), Math.max(tr.getWidth(l3), tr.getWidth(l4)));
        int pw = tw + 12;
        int ph = 54;

        ctx.fill(w / 2 + 6, h / 2, px, h / 2 + 1, CYAN);
        ctx.fill(px, py, px + pw, py + ph, 0xA0000A14);
        ctx.fill(px, py, px + 2, py + ph, 0xFFFF4D4D);
        ctx.drawText(tr, l1, px + 6, py + 4, 0xFFFFFFFF, false);
        ctx.drawText(tr, l2, px + 6, py + 14, 0xFFFFFFFF, false);
        ctx.drawText(tr, l3, px + 6, py + 24, 0xFFFFFFFF, false);
        ctx.drawText(tr, l4, px + 6, py + 38, scriptColor, false);
    }

    // ---------------------------------------------------------------- панель блока

    private static void drawBlockPanel(DrawContext ctx, MinecraftClient mc, TextRenderer tr,
                                       BlockHitResult bhr, int w, int h, int px, int py) {
        BlockPos bp = bhr.getBlockPos();
        BlockState st = mc.world.getBlockState(bp);

        // название блока окрашено по редкости
        Text l1 = st.getBlock().getName().copy()
                .setStyle(Style.EMPTY.withColor(BlockRarity.colorOf(st.getBlock())));
        Text l2 = Text.literal(bp.getX() + " " + bp.getY() + " " + bp.getZ());

        float hard = st.getHardness(mc.world, bp);
        String hs = hard < 0f ? "N/A" : String.format(Locale.ROOT, "%.1f", hard);
        Text l3 = Text.translatable("hud.sandevistan.scan.hardness", hs);

        // сколько ещё ломать
        float delta = st.calcBlockBreakingDelta(mc.player, mc.world, bp);
        boolean tracking = BlockBreakTracker.pos() != null && BlockBreakTracker.pos().equals(bp)
                && BlockBreakTracker.progress() > 0f;
        float progress = tracking ? BlockBreakTracker.progress() : 0f;
        Text l4;
        if (delta <= 0f) {
            l4 = Text.translatable("hud.sandevistan.scan.unbreakable");
        } else if (tracking) {
            float left = (float) Math.ceil((1f - progress) / delta) / 20f;
            l4 = Text.translatable("hud.sandevistan.scan.breaking",
                    Math.round(progress * 100f), String.format(Locale.ROOT, "%.1f", left));
        } else {
            float total = (float) Math.ceil(1f / delta) / 20f;
            l4 = Text.translatable("hud.sandevistan.scan.breaktime", String.format(Locale.ROOT, "%.1f", total));
        }
        Text l5 = Text.literal(String.format(Locale.ROOT, "%.0f m", bp.toCenterPos().distanceTo(mc.player.getEyePos())))
                .setStyle(Style.EMPTY.withColor(0x00F0FF));

        int tw = 0;
        for (Text tx : new Text[]{l1, l2, l3, l4, l5}) {
            tw = Math.max(tw, tr.getWidth(tx));
        }
        int pw = Math.max(tw + 12, 96);
        int ph = 66;

        ctx.fill(w / 2 + 6, h / 2, px, h / 2 + 1, CYAN);
        ctx.fill(px, py, px + pw, py + ph, 0xA0000A14);
        ctx.fill(px, py, px + 2, py + ph, 0xFF000000 | BlockRarity.colorOf(st.getBlock()));
        ctx.drawText(tr, l1, px + 6, py + 4, 0xFFFFFFFF, false);
        ctx.drawText(tr, l2, px + 6, py + 14, 0xFFFFFFFF, false);
        ctx.drawText(tr, l3, px + 6, py + 24, 0xFFFFFFFF, false);
        ctx.drawText(tr, l4, px + 6, py + 34, 0xFFFFFFFF, false);
        // шкала разрушения
        int bx = px + 6;
        int bw = pw - 12;
        ctx.fill(bx, py + 45, bx + bw, py + 49, 0x66203040);
        ctx.fill(bx, py + 45, bx + (int) (bw * progress), py + 49, 0xFFFF8A00);
        ctx.drawText(tr, l5, px + 6, py + 53, 0xFFFFFFFF, false);
    }
}
