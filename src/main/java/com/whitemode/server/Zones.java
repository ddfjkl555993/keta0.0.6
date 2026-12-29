package com.whitemode.server;

import com.whitemode.Net;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** The places beyond the world: the white floor under bedrock, the far sky and the abyss. */
final class Zones {
    static final int SKY = 1, ABYSS = 2;

    private static double floor(ServerPlayer p) { return p.level().getMinBuildHeight() - 30; }

    static void tick(ServerPlayer p, Session s, CompoundTag d) {
        if (p.level().dimension() != Level.OVERWORLD) return;
        int zone = d.getInt("zone");
        double y = p.getY();
        if (zone == 0 && (y >= 10000 || y <= -13000)) {
            zone = y > 0 ? SKY : ABYSS; // there is no way back from here
            d.putInt("zone", zone);
            Skills.sound(p.serverLevel(), p.position(), SoundEvents.BEACON_ACTIVATE, 4f, .5f);
            Skills.sound(p.serverLevel(), p.position(), SoundEvents.ENDER_DRAGON_GROWL, 4f, .5f);
            ServerEvents.syncAll(p);
        }
        if (zone == SKY && y < 9998) p.connection.teleport(p.getX(), 10000, p.getZ(), p.getYRot(), p.getXRot());
        if (zone == ABYSS && y > -12998) p.connection.teleport(p.getX(), -13000, p.getZ(), p.getYRot(), p.getXRot());
        // ramming the white glass while dashing counts as a hit
        if (s.dashing && s.dashDir.y < 0 && y >= floor(p) - 1 && y + s.dashDir.y * 14 < floor(p))
            hit(p, d, new Vec3(p.getX(), floor(p), p.getZ()), 10);
    }

    /** An attack aimed downwards cracks the white floor if it reaches it. */
    static boolean attack(ServerPlayer p, Vec3 from, Vec3 dir, double range) {
        CompoundTag d = ServerEvents.data(p);
        if (p.level().dimension() != Level.OVERWORLD || d.getBoolean("floor") || dir.y > -.05 || from.y <= floor(p)) return false;
        double t = (floor(p) - from.y) / dir.y;
        if (t > range) return false;
        hit(p, d, from.add(dir.scale(t)), 2);
        return true;
    }

    /** The tenth hit opens a hole into the black void below. */
    private static void hit(ServerPlayer p, CompoundTag d, Vec3 at, int cooldown) {
        long now = p.serverLevel().getGameTime();
        if (d.getBoolean("floor") || now < d.getLong("nextHit")) return;
        d.putLong("nextHit", now + cooldown);
        int hits = d.getInt("hits") + 1;
        d.putInt("hits", hits);
        d.putDouble("fx", at.x);
        d.putDouble("fz", at.z);
        if (hits < 10) {
            Skills.fx(p, Net.FX_FLOOR, at, List.of(), 0);
            Skills.sound(p.serverLevel(), at, SoundEvents.GLASS_BREAK, 10f, 1.6f - hits * .1f);
            Skills.sound(p.serverLevel(), at, SoundEvents.AMETHYST_CLUSTER_BREAK, 10f, .5f);
        } else {
            d.putBoolean("floor", true);
            Skills.fx(p, Net.FX_FLOOR, at, List.of(), 1);
            for (float pitch : new float[]{.5f, .8f, 1.2f})
                Skills.sound(p.serverLevel(), at, SoundEvents.GLASS_BREAK, 10f, pitch);
            Skills.sound(p.serverLevel(), at, SoundEvents.ENDER_DRAGON_DEATH, 10f, .6f);
            Skills.sound(p.serverLevel(), at, SoundEvents.TOTEM_USE, 10f, .5f);
            Skills.sound(p.serverLevel(), at, SoundEvents.WARDEN_SONIC_BOOM, 10f, .5f);
        }
        ServerEvents.syncAll(p);
    }
}
