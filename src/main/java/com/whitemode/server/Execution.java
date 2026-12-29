package com.whitemode.server;

import com.whitemode.Config;
import com.whitemode.Net;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** The R skill: stop time, rush the target, stab, then the great explosion. */
final class Execution {
    private static final class Run {
        final ServerPlayer owner;
        final LivingEntity target;
        final ServerLevel level;
        final Vec3 from, to;
        final float yaw, pitch;
        final Map<ServerPlayer, Vec3> frozen = new HashMap<>();
        int age;

        Run(ServerPlayer owner, LivingEntity target) {
            this.owner = owner; this.target = target; this.level = owner.serverLevel();
            this.from = owner.position();
            Vec3 aim = target.getBoundingBox().getCenter();
            Vec3 dir = aim.subtract(owner.getEyePosition()).normalize();
            // stop close enough that the blade visibly goes in
            this.to = aim.subtract(dir.scale(1.3 + target.getBbWidth() / 2)).subtract(0, owner.getEyeHeight(), 0);
            this.yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
            this.pitch = (float) -Math.toDegrees(Math.asin(dir.y));
        }
    }

    private static final int STAB = 24; // 0.2 s rush + 1 s pause
    private static Run run;
    private static boolean wasFrozen;

    static boolean isCaster(ServerPlayer p) { return run != null && run.owner == p; }
    static boolean isFrozen(ServerPlayer p) { return run != null && run.frozen.containsKey(p); }

    static void start(ServerPlayer owner, LivingEntity target) {
        if (run != null || target.level() != owner.level()) return;
        run = new Run(owner, target);
        MinecraftServer server = owner.server;
        wasFrozen = server.tickRateManager().isFrozen();
        server.tickRateManager().setFrozen(true); // vanilla time stop: everything except players
        for (ServerPlayer other : run.level.players()) {
            if (other == owner) continue;
            run.frozen.put(other, other.position());
            ServerEvents.syncAll(other);
        }
        Vec3 a = owner.position().add(0, 1, 0), b = target.getBoundingBox().getCenter();
        Vec3 way = b.subtract(a);
        Skills.fx(owner, Net.FX_RUSH, a, List.of(way.normalize()), (float) way.length());
        Skills.fx(owner, Net.FX_DASH, a, List.of(way.normalize()), 2);
        // carve the way to the target and coat its walls in lava
        if (Config.DESTROY_BLOCKS.get())
            BlockBreaker.tunnel(run.level, a, way.normalize(), Math.max(1, way.length()), 3, 4, true);
        Skills.sound(run.level, owner.position(), SoundEvents.ENDER_DRAGON_FLAP, 6f, .5f);
    }

    private static void finish() {
        if (run == null) return;
        Run r = run;
        run = null;
        r.owner.server.tickRateManager().setFrozen(wasFrozen);
        r.frozen.keySet().forEach(ServerEvents::syncAll);
    }

    static void abort(UUID owner) { if (run != null && run.owner.getUUID().equals(owner)) finish(); }
    static void clear() { finish(); }

    static void tick() {
        if (run == null) return;
        Run r = run;
        int t = ++r.age;
        if (r.owner.isRemoved() || r.owner.isDeadOrDying() || r.owner.level() != r.level
                || (t <= STAB && (!r.target.isAlive() || r.target.level() != r.level))) { finish(); return; }
        r.frozen.forEach((p, at) -> {
            if (!p.isRemoved() && p.level() == r.level) p.teleportTo(at.x, at.y, at.z);
        });
        // 0.2 s rush straight through anything in the way
        Vec3 pos = r.from.lerp(r.to, Math.min(1, t / 4.0));
        r.owner.connection.teleport(pos.x, pos.y, pos.z, r.yaw, r.pitch);
        r.owner.fallDistance = 0;

        if (t == STAB) stab(r);
        if (t == STAB + 10) nova(r);
    }

    private static void stab(Run r) {
        LivingEntity target = r.target;
        Vec3 at = target.getBoundingBox().getCenter();
        // shields, totems and every piece of armour are destroyed first
        for (EquipmentSlot slot : EquipmentSlot.values()) target.setItemSlot(slot, ItemStack.EMPTY);
        Skills.fx(r.owner, Net.FX_STAB, at, List.of(r.owner.getLookAngle()), 1);
        Skills.sound(r.level, at, SoundEvents.GLASS_BREAK, 8f, .7f);
        Skills.sound(r.level, at, SoundEvents.GLASS_BREAK, 8f, 1.2f);
        Skills.sound(r.level, at, SoundEvents.PLAYER_ATTACK_CRIT, 8f, .5f);
        Skills.sound(r.level, at, SoundEvents.ANVIL_LAND, 3f, .6f);
        Skills.sound(r.level, at, SoundEvents.AMETHYST_BLOCK_BREAK, 8f, .5f);
        Skills.hit(r.owner, target, 5000);
    }

    private static void nova(Run r) {
        ServerPlayer owner = r.owner;
        ServerLevel level = r.level;
        Vec3 c = r.target.getBoundingBox().getCenter();
        finish(); // time flows again
        Zones.attack(owner, c, new Vec3(0, -1, 0), 120);
        Skills.fx(owner, Net.FX_NOVA, c, List.of(owner.getEyePosition().subtract(c)), 175);
        Skills.sound(level, c, SoundEvents.TOTEM_USE, 40f, .7f);
        Skills.sound(level, c, SoundEvents.WITHER_DEATH, 40f, 1f);
        Skills.sound(level, c, SoundEvents.LIGHTNING_BOLT_THUNDER, 40f, .5f);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(200))) {
            if (e == owner || !e.isAlive()) continue;
            Vec3 rel = e.getBoundingBox().getCenter().subtract(c);
            double dist = rel.length();
            if (dist > 200) continue;
            if (dist <= 30) Skills.hit(owner, e, 10000);
            if (e.isAlive() && dist >= 30) { // the wind starts at 30 and carries up to 200
                Waves.knock(owner, e, rel.normalize(), 200 - dist);
            }
        }
        if (Config.DESTROY_BLOCKS.get()) BlockBreaker.nova(level, c);
    }
}
