package com.whitemode.client;

import com.whitemode.Net;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.*;

public final class ClientState {
    public static final class Info {
        public boolean white, offer, dashing, guardBack, frozen, locked;
        public int ticksLeft, shield, action, specialCd, guardAnim, variant;
        public int guardTicks;
        public int swingAge = 100, swingSide = 1, punchAge = 100, stabAge = 100;
        public float swingTilt;
        public boolean floorBroken;
        public int floorHits, parryAge = 100;
        public Vec3 floorPos = Vec3.ZERO;
        public int zone;
        public Vec3 up;
        public final Quaternionf look = new Quaternionf(), body = new Quaternionf(), bodyOld = new Quaternionf();
        public float forward, strafe, dashAmount, forwardOld, strafeOld, dashOld;
        public Vec3 lockPos = Vec3.ZERO;
        public final Deque<Vec3> trail = new ArrayDeque<>();

        public boolean low() { return shield < 1500; }

        /** Which guard animation is playing: 0-4 front, 5-7 back, 8-9 two handed front, 10-11 two handed back. */
        public int guardPose() {
            if (low()) return (guardBack ? 10 : 8) + variant % 2;
            return guardBack ? 5 + variant % 3 : variant % 5;
        }
    }

    private static final Map<UUID, Info> PLAYERS = new HashMap<>();
    static List<Net.Dot> dots = List.of();
    /** entity whose held item is being rendered right now (null = first person / GUI) */
    static LivingEntity rendering;

    public static Info get(UUID id) { return PLAYERS.computeIfAbsent(id, k -> new Info()); }

    public static Info local() {
        var p = Minecraft.getInstance().player;
        return p == null ? new Info() : get(p.getUUID());
    }

    private static boolean isLocal(UUID id) {
        var p = Minecraft.getInstance().player;
        return p != null && p.getUUID().equals(id);
    }

    static Set<Map.Entry<UUID, Info>> all() { return PLAYERS.entrySet(); }

    static void clear() { PLAYERS.clear(); dots = List.of(); }

    public static void onState(Net.State s) {
        Info i = get(s.id());
        i.white = s.white();
        i.offer = s.offer();
        i.ticksLeft = s.ticksLeft();
        i.shield = s.shield();
        i.action = s.action();
        if (!isLocal(s.id())) i.dashing = s.dashing(); // our own comes straight from the keyboard
        i.specialCd = s.specialCooldown();
        i.frozen = s.frozen();
        i.locked = s.locked();
        i.lockPos = s.lockPos();
        i.zone = s.zone();
        i.floorBroken = s.floorBroken();
        i.floorHits = s.floorHits();
        i.floorPos = s.floorPos();
        if (!i.white && isLocal(s.id())) dots = List.of();
    }

    public static void onUp(Net.Up up) { get(up.id()).up = up.up(); }

    public static void onRadar(Net.Radar radar) { dots = radar.dots(); }

    public static void onGuard(Net.Guard g) {
        Info i = get(g.id());
        i.guardAnim = 8;
        i.guardBack = g.back();
        i.variant++;
    }

    public static void onFx(Net.Fx fx) {
        Info i = get(fx.who());
        if (fx.kind() == Net.FX_FLURRY) {
            i.swingAge = 0;
            i.swingSide = fx.size() > 0 ? 1 : -1;
            i.swingTilt = fx.size() - i.swingSide * 1000;
        } else if (fx.kind() == Net.FX_PUNCH) i.punchAge = 0;
        else if (fx.kind() == Net.FX_RUSH) i.stabAge = 0;
        else if (fx.kind() == Net.FX_PARRY && fx.size() < 1.5f) i.parryAge = 0;
        WorldEffects.add(fx, isLocal(fx.who()));
    }
}
