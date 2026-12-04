package com.sandevistan;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public final class ClientState {
    /** Сколько тиков живёт афтеимидж: 100 тиков = 5 секунд. */
    public static final int GHOST_LIFE = 100;
    /** Максимум афтеимиджей на игрока. */
    public static final int MAX_GHOSTS = 48;
    /** Новый афтеимидж появляется, когда игрок ушёл от предыдущего хотя бы на 0.7 блока (квадрат расстояния). */
    private static final double SPAWN_DIST2 = 0.5;
    /** И не чаще раза в 2 тика. */
    private static final int SPAWN_EVERY = 2;

    public static final Map<UUID, Data> TRAILS = new HashMap<>();
    public static final Local LOCAL = new Local();

    public static final class Ghost {
        public final Snap snap;
        public final int color;
        public int life = GHOST_LIFE;

        Ghost(Snap snap, int color) {
            this.snap = snap;
            this.color = color;
        }
    }

    public static final class Data {
        public boolean active;
        public final ArrayList<Ghost> ghosts = new ArrayList<>();
        int sinceSpawn;
        int counter;
        boolean hasLast;
        double lastX, lastY, lastZ;
    }

    public static final class Local {
        public boolean active;
        public float energy = SandevistanMod.MAX_ENERGY;
        public float overlay;
        public int flash;
        public int flashMax = 1;
        public int flashRgb;
    }

    public record Snap(double x, double y, double z, float bodyYaw, float headYaw,
                       float pitch, float limbPos, float limbSpeed, int age) {}

    private ClientState() {}

    public static void apply(StatePayload p) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Data d = TRAILS.computeIfAbsent(p.uuid(), k -> new Data());
        if (p.active() && !d.active) {
            d.hasLast = false;
            d.sinceSpawn = SPAWN_EVERY;
        }
        d.active = p.active();

        if (mc.player != null && p.uuid().equals(mc.player.getUuid())) {
            boolean flip = LOCAL.active != p.active();
            LOCAL.active = p.active();
            LOCAL.energy = p.energy();
            if (flip) {
                LOCAL.flashMax = p.active() ? 14 : 9;
                LOCAL.flash = LOCAL.flashMax;
                LOCAL.flashRgb = p.active() ? 0xBFF8FF : 0x2060FF;
            }
        }
    }

    public static void tick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) {
            TRAILS.clear();
            LOCAL.active = false;
            LOCAL.energy = SandevistanMod.MAX_ENERGY;
            LOCAL.overlay = 0f;
            LOCAL.flash = 0;
            return;
        }

        Local l = LOCAL;
        if (l.active) {
            l.energy = Math.max(0f, l.energy - SandevistanMod.DRAIN);
        } else if (l.energy < SandevistanMod.MAX_ENERGY) {
            l.energy = Math.min(SandevistanMod.MAX_ENERGY, l.energy + SandevistanMod.REGEN);
        }
        l.overlay += ((l.active ? 1f : 0f) - l.overlay) * 0.2f;
        if (l.flash > 0) l.flash--;

        Iterator<Map.Entry<UUID, Data>> it = TRAILS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Data> me = it.next();
            Data d = me.getValue();

            // афтеимиджи стоят на месте и тают сами, независимо от того, включён имплант или нет
            d.ghosts.removeIf(g -> --g.life <= 0);

            if (d.active) {
                PlayerEntity pl = mc.world.getPlayerByUuid(me.getKey());
                if (pl != null) {
                    d.sinceSpawn++;
                    double dx = pl.getX() - d.lastX;
                    double dy = pl.getY() - d.lastY;
                    double dz = pl.getZ() - d.lastZ;
                    boolean far = !d.hasLast || dx * dx + dy * dy + dz * dz >= SPAWN_DIST2;
                    if (far && d.sinceSpawn >= SPAWN_EVERY) {
                        Snap s = new Snap(pl.getX(), pl.getY(), pl.getZ(),
                                pl.bodyYaw, pl.headYaw, pl.getPitch(),
                                pl.limbAnimator.getPos(), pl.limbAnimator.getSpeed(), pl.age);
                        d.ghosts.add(new Ghost(s, d.counter++));
                        while (d.ghosts.size() > MAX_GHOSTS) d.ghosts.remove(0);
                        d.lastX = pl.getX();
                        d.lastY = pl.getY();
                        d.lastZ = pl.getZ();
                        d.hasLast = true;
                        d.sinceSpawn = 0;
                    }
                }
            } else if (d.ghosts.isEmpty()) {
                it.remove();
            }
        }
    }
}
