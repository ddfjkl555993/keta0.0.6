package com.whitemode.server;

import com.whitemode.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Removes every kind of block (chests, bedrock, modded) spread over several ticks. */
final class BlockBreaker {
    private static abstract class Job {
        final ServerLevel level;
        int age;
        Job(ServerLevel level) { this.level = level; }
        /** Do work until the budget {changed, checked} is used up. True when finished. */
        abstract boolean run(int[] budget);
    }

    private static final List<Job> JOBS = new ArrayList<>();
    static void clear() { JOBS.clear(); }

    private static final java.util.Random RANDOM = new java.util.Random();
    private static int debrisLeft;
    static void newTick() { debrisLeft = 70; } // cap, so the server survives

    /** Throws a block out of the way of an attack. */
    private static void fling(ServerLevel level, BlockPos pos, Vec3 away) {
        BlockState state = level.getBlockState(pos);
        if (!Config.DEBRIS.get() || debrisLeft <= 0 || state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty()) return;
        debrisLeft--;
        net.minecraft.world.entity.item.FallingBlockEntity block =
                net.minecraft.world.entity.item.FallingBlockEntity.fall(level, pos, state);
        block.dropItem = false;
        Vec3 v = away.lengthSqr() < 1e-4 ? new Vec3(0, 1, 0) : away.normalize();
        block.setDeltaMovement(v.x * (.5 + RANDOM.nextDouble()) + (RANDOM.nextDouble() - .5) * .3,
                v.y * .5 + .4 + RANDOM.nextDouble() * .7,
                v.z * (.5 + RANDOM.nextDouble()) + (RANDOM.nextDouble() - .5) * .3);
        block.hurtMarked = true;
    }

    static void tick() {
        if (JOBS.isEmpty()) return;
        int limit = Config.BLOCKS_PER_TICK.get();
        int n = Math.min(JOBS.size(), 8);
        for (Job job : new ArrayList<>(JOBS.subList(0, n))) {
            job.age++;
            if (job.run(new int[]{limit / n, limit * 20 / n})) JOBS.remove(job);
        }
    }

    private static boolean ready(ServerLevel level, BlockPos pos, boolean load) {
        if (level.isOutsideBuildHeight(pos)) return false;
        if (level.isLoaded(pos)) return true;
        if (!load || !Config.LOAD_CHUNKS.get()) return false;
        level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        return true;
    }

    private static void remove(ServerLevel level, BlockPos pos, int[] budget) {
        if (level.getBlockState(pos).isAir()) return;
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        budget[0]--;
    }

    /** Scorched walls: magma, coal block, obsidian and a few lava spots. */
    private static void scorch(ServerLevel level, BlockPos pos, int[] budget) {
        BlockState old = level.getBlockState(pos);
        if (old.isAir() || old.is(Blocks.MAGMA_BLOCK) || old.is(Blocks.COAL_BLOCK) || old.is(Blocks.OBSIDIAN)
                || old.is(Blocks.LAVA)) return;
        int roll = Math.floorMod((int) (pos.asLong() * 0x9E3779B97F4A7C15L >>> 32), 100);
        BlockState next = (roll < 45 ? Blocks.MAGMA_BLOCK : roll < 70 ? Blocks.COAL_BLOCK
                : roll < 95 ? Blocks.OBSIDIAN : Blocks.LAVA).defaultBlockState();
        level.setBlock(pos, next, 2 | 16);
        budget[0]--;
    }

    /** Immediate clear, so you are never stuck against a block. */
    static void sphere(ServerLevel level, Vec3 c, double r) { capsule(level, c, c, r); }

    /** Immediate clear of everything within r of the segment a-b. */
    static void capsule(ServerLevel level, Vec3 a, Vec3 b, double r) {
        if (!Config.DESTROY_BLOCKS.get()) return;
        Vec3 ab = b.subtract(a);
        int steps = Math.max(1, (int) Math.ceil(ab.length() / Math.max(1, r)));
        int[] budget = {Integer.MAX_VALUE, 0};
        for (int s = 0; s <= steps; s++) {
            Vec3 c = a.add(ab.scale(s / (double) steps));
            for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(c.x - r, c.y - r, c.z - r),
                    BlockPos.containing(c.x + r, c.y + r, c.z + r))) {
                if (!ready(level, pos, false)) continue;
                double dist = Vec3.atCenterOf(pos).distanceTo(c);
                if (dist > r + .8) continue;
                if (dist > r * .7 && RANDOM.nextInt(12) == 0) fling(level, pos.immutable(), Vec3.atCenterOf(pos).subtract(c));
                else remove(level, pos.immutable(), budget);
            }
        }
    }

    /**
     * Exact round tunnel: walks slice by slice along the main axis and tests every block
     * in the slice, so no floating leftovers can remain inside the radius.
     */
    static void tunnel(ServerLevel level, Vec3 o, Vec3 d, double range, double radius, int duration, boolean lava) {
        double[] dv = {d.x, d.y, d.z}, ov = {o.x, o.y, o.z};
        int m = Math.abs(dv[0]) >= Math.abs(dv[1]) && Math.abs(dv[0]) >= Math.abs(dv[2]) ? 0 : Math.abs(dv[1]) >= Math.abs(dv[2]) ? 1 : 2;
        int a = (m + 1) % 3, b = (m + 2) % 3;
        double shell = radius + 1.8;
        int half = (int) Math.ceil(shell / Math.abs(dv[m])) + 1;
        int sign = dv[m] >= 0 ? 1 : -1;
        int start = (int) Math.floor(ov[m]) - sign * 2;
        int end = (int) Math.floor(ov[m] + dv[m] * range);
        int slices = Math.abs(end - start) + 1;
        JOBS.add(new Job(level) {
            int k, i = -half, j = -half;

            @Override boolean run(int[] budget) {
                double allowed = range * age / duration;
                while (budget[0] > 0 && budget[1] > 0) {
                    if (k >= slices) return true;
                    int major = start + sign * k;
                    double t = (major + .5 - ov[m]) / dv[m];
                    if (t > allowed) return false;
                    int[] c = new int[3];
                    c[m] = major;
                    c[a] = (int) Math.floor(ov[a] + dv[a] * t) + i;
                    c[b] = (int) Math.floor(ov[b] + dv[b] * t) + j;
                    budget[1]--;
                    double x = c[0] + .5 - o.x, y = c[1] + .5 - o.y, z = c[2] + .5 - o.z;
                    double along = x * d.x + y * d.y + z * d.z;
                    double dist = Math.sqrt(Math.max(0, x * x + y * y + z * z - along * along));
                    if (along >= -1 && along <= range && dist <= shell) {
                        BlockPos pos = new BlockPos(c[0], c[1], c[2]);
                        if (ready(level, pos, true)) {
                            if (dist <= radius) {
                                if (dist > radius * .75 && RANDOM.nextInt(20) == 0)
                                    fling(level, pos, new Vec3(x - d.x * along, y - d.y * along, z - d.z * along));
                                else remove(level, pos, budget);
                            } else if (along > radius) { // no lava around your feet
                                if (!lava) scorch(level, pos, budget);
                                else if (!level.getBlockState(pos).isAir()) {
                                    level.setBlock(pos, Blocks.LAVA.defaultBlockState(), 2 | 16);
                                    budget[0]--;
                                }
                            }
                        }
                    }
                    if (++j > half) { j = -half; if (++i > half) { i = -half; k++; } }
                }
                return false;
            }
        });
    }

    /** A flat fan cut following the recorded directions, spaced tightly enough to leave nothing behind. */
    static void sweep(ServerLevel level, Vec3 o, List<Vec3> dirs, double range, double radius, int duration, boolean lined) {
        double step = .55;
        List<Vec3> dense = new ArrayList<>();
        for (int i = 0; i + 1 < dirs.size(); i++) {
            int n = Math.max(1, (int) Math.ceil(dirs.get(i).distanceTo(dirs.get(i + 1)) * range / step));
            for (int k = 0; k < n && dense.size() < 6000; k++) dense.add(dirs.get(i).lerp(dirs.get(i + 1), k / (double) n).normalize());
        }
        dense.add(dirs.get(dirs.size() - 1));
        Vec3 plane = dirs.get(0).cross(dirs.get(dirs.size() - 1));
        Vec3 fixed = plane.lengthSqr() > 1e-3 ? plane.normalize() : null;
        double outer = lined ? radius + 1.6 : radius;
        int count = (int) Math.ceil(outer / step);
        JOBS.add(new Job(level) {
            int ray, offset = -count;
            double d = 0;

            @Override boolean run(int[] budget) {
                double allowed = range * age / duration;
                while (budget[0] > 0 && budget[1] > 0) {
                    if (d > range) return true;
                    if (d > allowed) return false;
                    Vec3 dir = dense.get(ray);
                    Vec3 normal = fixed;
                    if (normal == null) {
                        Vec3 side = dir.cross(new Vec3(0, 1, 0));
                        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
                        normal = side.cross(dir).normalize();
                    }
                    double off = offset * step;
                    BlockPos pos = BlockPos.containing(o.add(dir.scale(d)).add(normal.scale(off)));
                    budget[1]--;
                    if (ready(level, pos, true)) {
                        if (Math.abs(off) <= radius) {
                            if (Math.abs(off) > radius * .6 && RANDOM.nextInt(60) == 0) fling(level, pos, normal.scale(off));
                            else remove(level, pos, budget);
                        }
                        else if (d > radius + 4) scorch(level, pos, budget);
                    }
                    if (++offset > count) {
                        offset = -count;
                        if (++ray >= dense.size()) { ray = 0; d += step; }
                    }
                }
                return false;
            }
        });
    }

    /**
     * R skill terrain: everything within 120 vanishes, the rim turns to lava and the ground
     * from 122 to 160 becomes burning magma. Expands outwards with the shock wave.
     */
    static void nova(ServerLevel level, Vec3 c) {
        final int radius = 120, rim = 122, outer = 160;
        List<int[]> sections = new ArrayList<>();
        int sx = (int) Math.floor(c.x) >> 4, sy = (int) Math.floor(c.y) >> 4, sz = (int) Math.floor(c.z) >> 4;
        int reach = rim / 16 + 1;
        for (int x = sx - reach; x <= sx + reach; x++)
            for (int y = sy - reach; y <= sy + reach; y++)
                for (int z = sz - reach; z <= sz + reach; z++) {
                    if (y < level.getMinSection() || y >= level.getMaxSection()) continue;
                    double dist = new Vec3(x * 16 + 8, y * 16 + 8, z * 16 + 8).distanceTo(c);
                    if (dist <= rim + 14) sections.add(new int[]{x, y, z, (int) dist});
                }
        sections.sort(Comparator.comparingInt(a -> a[3]));
        int cx = (int) Math.floor(c.x), cz = (int) Math.floor(c.z), cy = (int) Math.floor(c.y);
        JOBS.add(new Job(level) {
            int section, block, column;

            @Override boolean run(int[] budget) {
                while (budget[0] > 0 && budget[1] > 0) {
                    if (section < sections.size()) {
                        int[] s = sections.get(section);
                        if (s[3] > age * 12 + 16) return false;
                        if (block == 0) { // skip sections that are empty sky
                            var chunk = level.getChunk(s[0], s[2]);
                            if (chunk.getSection(level.getSectionIndexFromSectionY(s[1])).hasOnlyAir()) {
                                section++;
                                budget[1] -= 20;
                                continue;
                            }
                        }
                        BlockPos pos = new BlockPos(s[0] * 16 + (block & 15), s[1] * 16 + (block >> 8), s[2] * 16 + (block >> 4 & 15));
                        double dist = Vec3.atCenterOf(pos).distanceTo(c);
                        budget[1]--;
                        if (dist <= radius) {
                            if (dist > radius - 6 && RANDOM.nextInt(40) == 0) fling(level, pos, Vec3.atCenterOf(pos).subtract(c));
                            else remove(level, pos, budget);
                        } else if (dist <= rim && !level.getBlockState(pos).isAir()) {
                            level.setBlock(pos, Blocks.LAVA.defaultBlockState(), 2 | 16);
                            budget[0]--;
                        }
                        if (++block >= 4096) { block = 0; section++; }
                    } else {
                        int width = outer * 2 + 1;
                        if (column >= width * width) return true;
                        burn(cx - outer + column % width, cz - outer + column / width, budget);
                        column++;
                    }
                }
                return false;
            }

            private void burn(int x, int z, int[] budget) {
                budget[1]--;
                double dist = Math.sqrt((double) (x - cx) * (x - cx) + (double) (z - cz) * (z - cz));
                if (dist < rim || dist > outer || !level.hasChunk(x >> 4, z >> 4)) return;
                int top = Math.min(level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), cy + 60);
                for (int y = top; y > Math.max(cy - 60, level.getMinBuildHeight()); y--) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()) continue;
                    level.setBlock(pos, Blocks.MAGMA_BLOCK.defaultBlockState(), 2 | 16);
                    level.setBlock(pos.above(), Blocks.FIRE.defaultBlockState(), 2 | 16);
                    budget[0] -= 2;
                    budget[1] -= top - y;
                    break;
                }
            }
        });
    }
}
