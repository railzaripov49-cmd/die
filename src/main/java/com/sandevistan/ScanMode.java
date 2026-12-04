package com.sandevistan;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Режим сканирования (клавиша Z). Никак не связан с энергией импланта:
 * включается и выключается свободно, заряда у него нет.
 */
public final class ScanMode {
    /** Радиус поиска без приближения и при максимальном приближении, блоков. */
    private static final double RANGE_MIN = 12.0;
    private static final double RANGE_MAX = 64.0;

    private static boolean on;
    private static boolean addedNightVision;
    private static double zoom;
    private static double zoomTarget;
    private static int igniteCd;
    private static KeyBinding igniteKey;

    /** Что сейчас под прицелом сканера: существо или блок (или ничего). */
    public record Target(LivingEntity entity, BlockHitResult block) {}

    private ScanMode() {}

    public static boolean isOn() {
        return on;
    }

    public static void setIgniteKey(KeyBinding key) {
        igniteKey = key;
    }

    public static KeyBinding igniteKey() {
        return igniteKey;
    }

    public static int igniteCooldown() {
        return igniteCd;
    }

    /** Радиус поиска: мал без приближения, растёт вместе с приближением. */
    public static double range() {
        return RANGE_MIN + zoom * (RANGE_MAX - RANGE_MIN);
    }

    /** Во сколько раз приближать картинку (1 = без приближения, максимум 4). */
    public static double zoomFactor() {
        return 1.0 + zoom * 3.0;
    }

    public static void addZoom(double scroll) {
        zoomTarget = MathHelper.clamp(zoomTarget + scroll * 0.12, 0.0, 1.0);
    }

    public static void toggle(MinecraftClient mc) {
        if (mc.player == null) return;
        on = !on;
        if (on) {
            mc.player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.9f);
        } else {
            zoomTarget = 0.0;
            removeNightVision(mc);
            mc.player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 0.9f);
        }
    }

    public static void tick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) {
            on = false;
            addedNightVision = false;
            zoom = 0.0;
            zoomTarget = 0.0;
            igniteCd = 0;
            return;
        }

        if (!on) zoomTarget = 0.0;
        zoom += (zoomTarget - zoom) * 0.25;
        if (zoom < 0.001) zoom = 0.0;
        if (igniteCd > 0) igniteCd--;
        if (!on) return;

        // Ночное зрение: локальный эффект, сервер о нём не знает.
        // Если игрок уже под настоящим ночным зрением, ничего не добавляем.
        if (!mc.player.hasStatusEffect(StatusEffects.NIGHT_VISION)) {
            mc.player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.NIGHT_VISION, StatusEffectInstance.INFINITE, 0, false, false, false));
            addedNightVision = true;
        }
    }

    private static void removeNightVision(MinecraftClient mc) {
        if (addedNightVision && mc.player != null) {
            mc.player.removeStatusEffect(StatusEffects.NIGHT_VISION);
        }
        addedNightVision = false;
    }

    /** Нужна ли этому существу красная обводка. Вызывается из миксинов отрисовки. */
    public static boolean isOutlined(Entity e) {
        if (!on) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity self = mc.player;
        if (self == null) return false;
        if (!(e instanceof LivingEntity le) || e instanceof PlayerEntity || e instanceof ArmorStandEntity) {
            return false;
        }
        if (e == self || !le.isAlive()) return false;
        double r = range();
        return e.squaredDistanceTo(self) <= r * r;
    }

    /** Ищет цель по взгляду в пределах радиуса сканера. Существо побеждает, если оно ближе блока. */
    public static Target findTarget(MinecraftClient mc, float tickDelta) {
        Entity cam = mc.cameraEntity;
        if (cam == null || mc.world == null) return new Target(null, null);

        double range = range();
        Vec3d eye = cam.getCameraPosVec(tickDelta);
        Vec3d look = cam.getRotationVec(tickDelta);
        Vec3d end = eye.add(look.multiply(range));

        HitResult bh = cam.raycast(range, tickDelta, false);
        boolean blockHit = bh.getType() == HitResult.Type.BLOCK;
        double blockDist = blockHit ? bh.getPos().squaredDistanceTo(eye) : range * range;

        Box box = cam.getBoundingBox().stretch(look.multiply(range)).expand(1.0);
        EntityHitResult eh = ProjectileUtil.raycast(cam, eye, end, box,
                e -> !e.isSpectator() && e.canHit() && e instanceof LivingEntity
                        && e != mc.player && !(e instanceof ArmorStandEntity),
                range * range);

        if (eh != null && eh.getEntity() instanceof LivingEntity le
                && eh.getPos().squaredDistanceTo(eye) <= blockDist) {
            return new Target(le, null);
        }
        if (blockHit && bh instanceof BlockHitResult b) {
            return new Target(null, b);
        }
        return new Target(null, null);
    }

    /** Скрипт «Поджог»: поджигает существо под прицелом. */
    public static void tryIgnite(MinecraftClient mc) {
        if (!on || mc.player == null || igniteCd > 0) return;
        Target t = findTarget(mc, 1.0f);
        if (t.entity() == null) return;
        ClientPlayNetworking.send(new IgnitePayload(t.entity().getId()));
        igniteCd = SandevistanMod.IGNITE_COOLDOWN_TICKS;
        mc.player.playSound(SoundEvents.ITEM_FIRECHARGE_USE, 0.8f, 1.2f);
    }
}
