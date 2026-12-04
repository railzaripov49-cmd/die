package com.sandevistan;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class SandevistanMod implements ModInitializer {
    public static final String MOD_ID = "sandevistan";

    // --- настройки (тики: 20 тиков = 1 секунда) ---
    public static final float MAX_ENERGY = 100f;
    public static final float ACTIVATE_MIN = 1f;                  // включать можно с любого ненулевого процента
    public static final int DURATION_TICKS = 300;                 // 15 с работы с полной энергии
    public static final int RECHARGE_TICKS = 600;                 // 30 с полной зарядки
    public static final float DRAIN = MAX_ENERGY / DURATION_TICKS;
    public static final float REGEN = MAX_ENERGY / RECHARGE_TICKS;
    public static final int SLOW = 6;                             // мир идёт в 6 раз медленнее
    public static final double ZONE = 32.0;                       // радиус действия, блоков
    public static final float DASH_COST = 4f;                     // рывок стоит 4% энергии
    public static final int DASH_COOLDOWN = 10;                   // пауза между рывками, тики
    public static final double DASH_SPEED = 1.3;                  // сила рывка
    public static final int FIRE_SECONDS = 5;                     // сколько секунд горит цель после удара
    public static final float HEAL_ON_KILL = 0.33f;               // лечение за убийство: 33% от максимума
    public static final int IGNITE_SECONDS = 8;                   // скрипт «Поджог»: сколько горит цель
    public static final int IGNITE_COOLDOWN_TICKS = 100;          // перезарядка скрипта, 5 секунд
    private static final double MAX_STEP = 4.0;                   // шаги больше этого считаем телепортом

    static final class State {
        boolean active;
        float energy = MAX_ENERGY;
        int dashCd;
        boolean airJumpUsed;
        int safeTicks;   // защита от урона падением после выключения
    }

    /** Снимок обычной сущности перед тиком мира. */
    static final class Snap {
        final double x, y, z, vx, vy, vz;
        final float yaw, pitch, bodyYaw, headYaw;

        Snap(Entity e) {
            x = e.getX();
            y = e.getY();
            z = e.getZ();
            Vec3d v = e.getVelocity();
            vx = v.x;
            vy = v.y;
            vz = v.z;
            yaw = e.getYaw();
            pitch = e.getPitch();
            if (e instanceof LivingEntity le) {
                bodyYaw = le.bodyYaw;
                headYaw = le.headYaw;
            } else {
                bodyYaw = 0f;
                headYaw = 0f;
            }
        }
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final List<ServerPlayerEntity> ACTIVE_PLAYERS = new ArrayList<>();
    private static final Map<UUID, Integer> IGNITE_READY = new HashMap<>();
    private static final Map<Entity, Snap> SNAPS = new IdentityHashMap<>();
    /** Настоящая (полная) скорость снарядов, пока они замедлены. */
    private static final Map<Entity, Vec3d> TRUE_VEL = new IdentityHashMap<>();
    /** Скорость снаряда, с которой он тикает в этом тике. */
    private static final Map<Entity, Vec3d> PRE = new IdentityHashMap<>();

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playC2S().register(ActivatePayload.ID, ActivatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(StatePayload.ID, StatePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(DashPayload.ID, DashPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(DoubleJumpPayload.ID, DoubleJumpPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(IgnitePayload.ID, IgnitePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(ActivatePayload.ID,
                (payload, context) -> toggle(context.player()));
        ServerPlayNetworking.registerGlobalReceiver(DashPayload.ID,
                (payload, context) -> dash(context.player(), payload.forward(), payload.sideways()));
        ServerPlayNetworking.registerGlobalReceiver(DoubleJumpPayload.ID,
                (payload, context) -> doubleJump(context.player()));
        ServerPlayNetworking.registerGlobalReceiver(IgnitePayload.ID,
                (payload, context) -> ignite(context.player(), payload.entityId()));

        ServerTickEvents.START_WORLD_TICK.register(SandevistanMod::beginSlow);
        ServerTickEvents.END_WORLD_TICK.register(SandevistanMod::endSlow);
        ServerTickEvents.END_SERVER_TICK.register(SandevistanMod::tickPlayers);

        // Урон: пока имплант включён (и ещё пару секунд после), падение и удар о землю или стену
        // игроку урона не наносят. Всё, что бьёт игрок (в том числе его стрелы), загорается.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayerEntity self) {
                State st = STATES.get(self.getUuid());
                if (st != null && (st.active || st.safeTicks > 0)
                        && (source.isOf(DamageTypes.FALL) || source.isOf(DamageTypes.FLY_INTO_WALL))) {
                    return false;
                }
            }
            if (source.getAttacker() instanceof ServerPlayerEntity attacker && attacker != entity) {
                State st = STATES.get(attacker.getUuid());
                if (st != null && st.active) {
                    entity.setOnFireFor(FIRE_SECONDS);
                }
            }
            return true;
        });

        // Убийство при включённом импланте возвращает часть здоровья.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            ServerPlayerEntity killer = null;
            if (source.getAttacker() instanceof ServerPlayerEntity a) {
                killer = a;
            } else if (entity.getAttacker() instanceof ServerPlayerEntity b) {
                killer = b;
            }
            if (killer == null || killer == entity || !killer.isAlive()) return;
            State st = STATES.get(killer.getUuid());
            if (st != null && st.active) {
                killer.heal(killer.getMaxHealth() * HEAL_ON_KILL);
            }
        });

        // Механика булавы: удар в падении даёт бонусный урон, как у булавы, и ударную волну.
        // Сам игрок урона от падения не получает (см. выше).
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient || !(player instanceof ServerPlayerEntity sp)) return ActionResult.PASS;
            State st = STATES.get(sp.getUuid());
            if (st == null || !st.active || !(entity instanceof LivingEntity target) || !target.isAlive()) {
                return ActionResult.PASS;
            }
            float fall = (float) sp.fallDistance;
            if (fall <= 1.5f || sp.isOnGround() || sp.isFallFlying() || sp.getAbilities().flying) {
                return ActionResult.PASS;
            }

            // как у булавы: 4 за каждый из первых 3 блоков, 2 за следующие 5, потом 1
            float bonus = Math.min(fall, 3f) * 4f
                    + MathHelper.clamp(fall - 3f, 0f, 5f) * 2f
                    + Math.max(fall - 8f, 0f);
            target.damage(sp.getDamageSources().playerAttack(sp), bonus);
            target.timeUntilRegen = 0; // чтобы обычный удар тоже прошёл

            if (fall >= 3f) {
                for (LivingEntity o : sp.getServerWorld().getEntitiesByClass(LivingEntity.class,
                        target.getBoundingBox().expand(3.5),
                        x -> x != sp && x != target && x.isAlive())) {
                    o.takeKnockback(0.9, sp.getX() - o.getX(), sp.getZ() - o.getZ());
                }
            }
            sp.fallDistance = 0f;
            sp.getServerWorld().playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.ENTITY_PLAYER_ATTACK_KNOCKBACK, SoundCategory.PLAYERS, 1.2f, 0.6f);
            return ActionResult.PASS;
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ACTIVE_PLAYERS.remove(handler.player);
            STATES.remove(handler.player.getUuid());
            IGNITE_READY.remove(handler.player.getUuid());
        });
    }

    // ------------------------------------------------------------------ активация

    private static void toggle(ServerPlayerEntity p) {
        State s = STATES.computeIfAbsent(p.getUuid(), k -> new State());

        if (s.active) {
            stop(p, s);
            return;
        }
        if (!p.isAlive() || p.isSpectator()) return;
        if (s.energy < ACTIVATE_MIN) {
            p.sendMessage(Text.translatable("msg.sandevistan.recharging", Math.round(s.energy)), true);
            return;
        }

        s.active = true;
        ACTIVE_PLAYERS.add(p);
        s.dashCd = 0;
        s.airJumpUsed = false;
        // Скорость бега не трогаем: вместо неё рывки. Сила, сопротивление урону и быстрые удары.
        int ticks = DURATION_TICKS + 40;
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, ticks, 2, false, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, ticks, 2, false, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.HASTE, ticks, 2, false, false, true));

        ServerWorld w = p.getServerWorld();
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.2f, 1.9f);
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 2.0f, 0.8f);
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 1.4f, 0.7f);
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 1.2f, 1.6f);

        broadcast(p, new StatePayload(p.getUuid(), true, s.energy));
    }

    private static void stop(ServerPlayerEntity p, State s) {
        s.active = false;
        s.safeTicks = 80;
        ACTIVE_PLAYERS.remove(p);
        p.removeStatusEffect(StatusEffects.HASTE);
        p.removeStatusEffect(StatusEffects.STRENGTH);
        p.removeStatusEffect(StatusEffects.RESISTANCE);

        ServerWorld w = p.getServerWorld();
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 1.2f, 1.4f);

        broadcast(p, new StatePayload(p.getUuid(), false, s.energy));
    }

    // ------------------------------------------------------------------ скрипт «Поджог»

    private static void ignite(ServerPlayerEntity p, int entityId) {
        MinecraftServer server = p.getServer();
        if (server == null) return;
        int now = server.getTicks();
        Integer ready = IGNITE_READY.get(p.getUuid());
        if (ready != null && now < ready) return;

        Entity target = p.getServerWorld().getEntityById(entityId);
        if (!(target instanceof LivingEntity le) || !le.isAlive() || le instanceof PlayerEntity) return;
        if (p.squaredDistanceTo(le) > 72.0 * 72.0) return;

        le.setOnFireFor(IGNITE_SECONDS);
        IGNITE_READY.put(p.getUuid(), now + IGNITE_COOLDOWN_TICKS);
        p.getServerWorld().playSound(null, le.getX(), le.getY(), le.getZ(),
                SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 1.0f, 1.0f);
    }

    // ------------------------------------------------------------------ рывок

    private static void dash(ServerPlayerEntity p, float fwd, float side) {
        State s = STATES.get(p.getUuid());
        if (s == null || !s.active || s.dashCd > 0) return;
        if (!p.isAlive() || p.isSpectator()) return;
        if (s.energy < DASH_COST) return;
        if (Float.isNaN(fwd) || Float.isNaN(side)) return;

        fwd = MathHelper.clamp(fwd, -1f, 1f);
        side = MathHelper.clamp(side, -1f, 1f);

        // направление по WASD относительно взгляда; без клавиш рывок идёт вперёд
        Vec3d forward = Vec3d.fromPolar(0f, p.getYaw());
        Vec3d left = Vec3d.fromPolar(0f, p.getYaw() - 90f);
        Vec3d dir = forward.multiply(fwd).add(left.multiply(side));
        if (dir.lengthSquared() < 1.0E-4) dir = forward;
        dir = dir.normalize();

        s.energy -= DASH_COST;
        s.dashCd = DASH_COOLDOWN;

        double vy = p.isOnGround() ? 0.2 : p.getVelocity().y;
        p.setVelocity(dir.x * DASH_SPEED, vy, dir.z * DASH_SPEED);
        p.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(p));

        ServerWorld w = p.getServerWorld();
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_TRIDENT_RIPTIDE_1,
                SoundCategory.PLAYERS, 1.0f, 1.6f);
    }

    // ------------------------------------------------------------------ второй прыжок

    private static void doubleJump(ServerPlayerEntity p) {
        State s = STATES.get(p.getUuid());
        if (s == null || !s.active || s.airJumpUsed) return;
        if (!p.isAlive() || p.isSpectator() || p.isOnGround() || p.isTouchingWater()
                || p.isClimbing() || p.hasVehicle() || p.isFallFlying() || p.getAbilities().flying) {
            return;
        }

        s.airJumpUsed = true;
        Vec3d v = p.getVelocity();
        p.setVelocity(v.x, 0.62, v.z);
        p.fallDistance = 0f;
        p.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(p));

        ServerWorld w = p.getServerWorld();
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_BREEZE_JUMP,
                SoundCategory.PLAYERS, 1.0f, 1.4f);
    }

    // ------------------------------------------------------------------ тик игроков

    private static void tickPlayers(MinecraftServer server) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            State s = STATES.get(p.getUuid());
            if (s == null) continue;

            if (!s.active && s.safeTicks > 0) s.safeTicks--;

            if (s.active) {
                if (!p.isAlive() || p.isSpectator()) {
                    stop(p, s);
                    continue;
                }
                s.energy -= DRAIN;
                if (s.dashCd > 0) s.dashCd--;
                if (p.isOnGround()) s.airJumpUsed = false;
                ServerWorld w = p.getServerWorld();

                // убираем кадры неуязвимости у мобов рядом, чтобы можно было бить подряд
                Box near = p.getBoundingBox().expand(12.0);
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, near,
                        x -> x != p && x.isAlive() && !(x instanceof PlayerEntity))) {
                    e.timeUntilRegen = 0;
                }

                if (p.age % 12 == 0) {
                    w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_WARDEN_HEARTBEAT,
                            SoundCategory.PLAYERS, 1.5f, 0.9f);
                }

                if (s.energy <= 0f) {
                    s.energy = 0f;
                    stop(p, s);
                }
            } else if (s.energy < MAX_ENERGY) {
                float before = s.energy;
                s.energy = Math.min(MAX_ENERGY, s.energy + REGEN);
                if (before < MAX_ENERGY && s.energy >= MAX_ENERGY) {
                    sendTo(p, new StatePayload(p.getUuid(), false, s.energy));
                }
            }

            if ((s.active || s.energy < MAX_ENERGY) && p.age % 5 == 0) {
                sendTo(p, new StatePayload(p.getUuid(), s.active, s.energy));
            }
        }
    }

    // ------------------------------------------------------------------ замедление времени

    private static boolean isSlowable(Entity e) {
        if (e instanceof PlayerEntity || e.isRemoved() || e.hasVehicle()) return false;
        // транспорт, в котором сидит игрок, не трогаем
        for (Entity passenger : e.getPassengerList()) {
            if (passenger instanceof PlayerEntity) return false;
        }
        // снаряды самого игрока летят на полной скорости
        if (e instanceof ProjectileEntity pr
                && pr.getOwner() instanceof ServerPlayerEntity sp
                && ACTIVE_PLAYERS.contains(sp)) {
            return false;
        }
        return true;
    }

    private static void beginSlow(ServerWorld world) {
        SNAPS.clear();
        PRE.clear();
        if (ACTIVE_PLAYERS.isEmpty() && TRUE_VEL.isEmpty()) return;

        Set<Entity> found = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ServerPlayerEntity p : ACTIVE_PLAYERS) {
            if (p.getServerWorld() != world) continue;
            Box box = p.getBoundingBox().expand(ZONE);
            found.addAll(world.getEntitiesByClass(Entity.class, box, SandevistanMod::isSlowable));
        }

        // снаряды, вышедшие из зоны или оставшиеся после выключения: возвращаем полную скорость
        Iterator<Map.Entry<Entity, Vec3d>> it = TRUE_VEL.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Entity, Vec3d> me = it.next();
            Entity e = me.getKey();
            if (e.isRemoved()) {
                it.remove();
                continue;
            }
            if (e.getWorld() != world || found.contains(e)) continue;
            e.setVelocity(me.getValue());
            it.remove();
        }

        final double f = 1.0 / SLOW;
        for (Entity e : found) {
            if (e instanceof ProjectileEntity) {
                // Снаряд тикает с уменьшенной скоростью: столкновения считаются в правильном месте,
                // а клиент предсказывает полёт по той же (уменьшенной) скорости.
                Vec3d vt = TRUE_VEL.getOrDefault(e, e.getVelocity());
                Vec3d vs = vt.multiply(f);
                TRUE_VEL.put(e, vt);
                PRE.put(e, vs);
                e.setVelocity(vs);
            } else {
                SNAPS.putIfAbsent(e, new Snap(e));
            }
        }
    }

    private static void endSlow(ServerWorld world) {
        if (SNAPS.isEmpty() && PRE.isEmpty()) return;
        final double f = 1.0 / SLOW;
        final float ff = (float) f;

        // --- обычные сущности: оставляем 1/SLOW сдвига, скорости и поворота ---
        for (Map.Entry<Entity, Snap> me : SNAPS.entrySet()) {
            Entity e = me.getKey();
            Snap s = me.getValue();
            if (e.isRemoved() || e.getWorld() != world || e.hasVehicle()) continue;

            double dx = e.getX() - s.x;
            double dy = e.getY() - s.y;
            double dz = e.getZ() - s.z;
            if (dx * dx + dy * dy + dz * dz > MAX_STEP * MAX_STEP) continue; // телепорт

            Vec3d v1 = e.getVelocity();

            e.setPosition(s.x + dx * f, s.y + dy * f, s.z + dz * f);
            if (!world.isSpaceEmpty(e)) {
                e.setPosition(s.x, s.y, s.z);
            }
            e.setVelocity(new Vec3d(
                    s.vx + (v1.x - s.vx) * f,
                    s.vy + (v1.y - s.vy) * f,
                    s.vz + (v1.z - s.vz) * f));

            e.setYaw(s.yaw + MathHelper.wrapDegrees(e.getYaw() - s.yaw) * ff);
            e.setPitch(s.pitch + (e.getPitch() - s.pitch) * ff);
            if (e instanceof LivingEntity le) {
                le.bodyYaw = s.bodyYaw + MathHelper.wrapDegrees(le.bodyYaw - s.bodyYaw) * ff;
                le.headYaw = s.headYaw + MathHelper.wrapDegrees(le.headYaw - s.headYaw) * ff;
            }
        }
        SNAPS.clear();

        // --- снаряды: пересчитываем настоящую скорость с учётом сопротивления и гравитации за 1/SLOW тика ---
        for (Map.Entry<Entity, Vec3d> me : PRE.entrySet()) {
            Entity e = me.getKey();
            Vec3d vs = me.getValue();
            if (e.isRemoved()) {
                TRUE_VEL.remove(e);
                continue;
            }
            if (e.getWorld() != world) continue;

            // снаряд врезался или вот-вот врежется: дальше не трогаем
            if (hitsBlock(world, e, vs)) {
                TRUE_VEL.remove(e);
                continue;
            }

            Vec3d vt = TRUE_VEL.get(e);
            if (vt == null) continue;
            Vec3d vo = e.getVelocity();

            double hs = Math.hypot(vs.x, vs.z);
            double ho = Math.hypot(vo.x, vo.z);
            double drag = hs > 1.0E-4 ? MathHelper.clamp(ho / hs, 0.5, 1.0) : 1.0;
            double grav = MathHelper.clamp(vs.y * drag - vo.y, -0.1, 0.2);

            double dp = Math.pow(drag, f);
            Vec3d vt2 = new Vec3d(vt.x * dp, vt.y * dp - f * grav, vt.z * dp);
            TRUE_VEL.put(e, vt2);
            e.setVelocity(vt2.multiply(f));
        }
        PRE.clear();
    }

    private static boolean hitsBlock(ServerWorld world, Entity e, Vec3d v) {
        double len = v.length();
        if (len < 1.0E-4) return false;
        Vec3d start = e.getPos();
        Vec3d end = start.add(v.multiply(0.3 / len));
        BlockHitResult r = world.raycast(new RaycastContext(start, end,
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, e));
        return r.getType() == HitResult.Type.BLOCK;
    }

    /**
     * Ближний бой мобов в зоне замедления проходит реже: примерно один из SLOW ударов.
     * Вызывается из миксина. Тики мобов при этом не отменяются.
     */
    public static boolean shouldDropAction(Entity e) {
        if (e.getWorld().isClient || ACTIVE_PLAYERS.isEmpty()) return false;
        for (ServerPlayerEntity p : ACTIVE_PLAYERS) {
            if (p.getWorld() == e.getWorld() && p.squaredDistanceTo(e) <= ZONE * ZONE) {
                return e.getWorld().getRandom().nextInt(SLOW) != 0;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ сеть

    private static void sendTo(ServerPlayerEntity r, StatePayload payload) {
        if (ServerPlayNetworking.canSend(r, StatePayload.ID)) {
            ServerPlayNetworking.send(r, payload);
        }
    }

    private static void broadcast(ServerPlayerEntity src, StatePayload payload) {
        MinecraftServer server = src.getServer();
        if (server == null) return;
        for (ServerPlayerEntity r : server.getPlayerManager().getPlayerList()) {
            sendTo(r, payload);
        }
    }
}
