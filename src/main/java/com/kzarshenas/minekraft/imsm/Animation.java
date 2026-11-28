package com.kzarshenas.minekraft.imsm;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

final class Animation {
    UUID id = UUID.randomUUID(), base;
    String generator;
    int x, y, z, slide, phase, repetitions, distance = 100, delay;
    int dx, dy, dz, prevX, prevY, prevZ;
    long next;
    boolean done, waiting;
    BuildJob frame;
    transient boolean ready;
    transient Integer ride;
    transient Double syncY;
    transient boolean finalLift;

    Animation(Imsm.Generator def, BlockPos anchor) {
        generator = def.id();
        x = anchor.getX() - def.shift()[0]; y = anchor.getY() - def.shift()[1]; z = anchor.getZ() - def.shift()[2];
        delay = def.delay();
        waiting = moving();
    }
    String name() { return Imsm.CATALOG.get(generator).template(); }
    boolean aircraft() {
        return switch (name()) {
            case "liveplane", "liveairplane", "liveflyingship1", "liveflyingship2", "liveairballoon", "live_flying_helicopter" -> true;
            default -> false;
        };
    }
    boolean moving() { return aircraft() || name().equals("liveboat") || name().startsWith("live_bus"); }
    boolean wheel() { return name().equals("live_ferriswheel"); }
    boolean drop() { return name().equals("live_fair_freefall"); }
    boolean near(Vec3 pos, int margin) {
        var t = Template.get(name());
        return pos.x - margin <= x && pos.x + margin >= x - t.width && pos.y + margin >= y
            && pos.y - margin <= y + t.height && pos.z - margin <= z && pos.z + margin >= z - t.length;
    }
    void depart(Generation.Owner owner, int requested) {
        if (requested < (aircraft() ? 61 : 0)) {
            owner.tell(aircraft() ? "Enter a flight distance above 60." : "Enter a non-negative distance.");
            return;
        }
        distance = aircraft() ? requested - 60 : requested;
        waiting = false;
        next = 0;
        owner.distanceInput = null;
        owner.tell("Please hop aboard. Departure in 10 seconds.");
    }

    boolean tick(Generation.Owner o, ServerPlayer p) {
        ready = false;
        if ((int)Math.sqrt(p.distanceToSqr(x,y,z)) > 100) return false;
        if (syncY != null) teleport(p, p.getX(), syncY, p.getZ());
        if (base != null) {
            if (o.builds.stream().anyMatch(j -> j.id.equals(base))) return false;
            base = null;
        }
        if (frame != null) { ready = true; return false; }
        if (System.currentTimeMillis() < next || waiting && phase > 0) return false;
        if (moving() && !advanceMotion()) { done = true; return true; }
        if (ride != null && (ride == -1 || ride == path().length - 1)) {
            driveRide(o, p);
            next = System.currentTimeMillis() + delay;
            return true;
        }
        var pos = new BlockPos(x,y,z);
        frame = new BuildJob(name() + slide, pos, true);
        Generation.write(o.level, pos, Blocks.AIR.defaultBlockState());
        ready = true;
        return true;
    }
    private boolean advanceMotion() {
        dx = dy = dz = 0;
        boolean flight = aircraft();
        int last = flight ? 5 : 3;
        int count;
        switch (phase) {
            case 0 -> { count = 1; delay = waiting ? Integer.MAX_VALUE : 0; }
            case 1 -> { count = 1; delay = 10000; }
            default -> {
                delay = switch (name()) { case "liveplane" -> 100; case "live_flying_helicopter" -> 200;
                    case "liveairplane", "liveboat", "live_bus", "live_bus2" -> 300; default -> 500; };
                if (phase == last) count = 1;
                else {
                    count = flight ? switch (phase) { case 2 -> 30; case 3 -> distance; default -> 31; } : distance;
                    dy = flight ? (phase == 2 ? 1 : phase == 4 ? -1 : 0) : 0;
                    switch (name()) {
                        case "liveplane" -> dx = -1;
                        case "liveflyingship2" -> dx = 1;
                        case "liveflyingship1","liveairballoon","live_flying_helicopter" -> dz = -1;
                        default -> dz = 1;
                    }
                }
            }
        }
        if (++repetitions >= count) { repetitions = 0; phase++; }
        return phase <= last;
    }

    void step(Generation.Owner o) {
        if (!frame.step(o.level)) return;
        var t = frame.template;
        frame = null;
        ready = false;
        x += dx; y += dy; z += dz;
        slide = (slide + 1) % Imsm.CATALOG.get(generator).slides();
        if (drop()) delay = switch (slide) {
            case 1 -> 500; case 2 -> 3000; case 3 -> 800; case 11 -> o.level.random.nextInt(15000); case 12 -> 250; default -> delay;
        };
        var p = o.player();
        if (p != null && moving()) {
            carry(p, o, t);
            if (collision(o, t)) {
                o.level.explode(null, x - t.width / 2, y + t.height / 2, z - t.length / 2, 25F, true, Level.ExplosionInteraction.TNT);
                done = true;
            } else clearTrail(o, t);
        }
        if (p != null && ride != null) driveRide(o,p);
        next = phase == 1 && !waiting ? 0 : System.currentTimeMillis() + delay;
    }
    private void carry(ServerPlayer p, Generation.Owner o, Template t) {
        var pos = p.blockPosition();
        if (pos.getX() > x+1 || pos.getX() < x+1-t.width || pos.getY() < y-2 || pos.getY() > y+t.height+5
            || pos.getZ() > z || pos.getZ() < z-t.length) { syncY = null; return; }
        double targetY = p.getY();
        if (dy > 0) {
            if (syncY != null && (!o.level.isEmptyBlock(pos.below()) || !o.level.isEmptyBlock(pos))) targetY = syncY + 1;
            syncY = targetY;
        } else if (syncY != null) {
            if (finalLift) { syncY = null; finalLift = false; }
            else { syncY++; finalLift = true; }
        }
        teleport(p,p.getX()+dx,targetY,p.getZ()+dz);
    }
    private boolean collision(Generation.Owner o, Template t) {
        if (dx == 0 && dz == 0) return false;
        for (int i=-2; i<=2; i++) {
            int cx = dx != 0 ? (dx > 0 ? x+1 : x-t.length-1) : x-t.width/2+i+(dz>0 ? 1 : 0);
            int cz = dx != 0 ? z-t.width/2+i : (dz > 0 ? z+1 : z-t.length-1);
            if (!o.level.isEmptyBlock(new BlockPos(cx,y+t.height/2,cz))) return true;
        }
        return false;
    }
    private void clearTrail(Generation.Owner o, Template t) {
        if (dx != 0 || prevX != 0)
            clear(o,x+dx+(dx<=0 && prevX<=0 ? 3 : -t.width-1),y-dy,z+dz,1,t.height,t.length);
        if (dy != 0 || prevY != 0)
            clear(o,x+dx,y-dy+(dy<=0 && prevY<=0 ? t.height : -1),z+dz,t.width,1,t.length);
        if (dz != 0 || prevZ != 0) {
            if (dz<=0 && prevZ<=0) clear(o,x+dx,y-dy,z+dz+4,t.length,t.height,1);
            else if (name().equals("liveboat") || name().equals("liveairplane")) clear(o,x+dx,y-dy+2,z+dz-t.length-1,t.width,t.height,1);
            else clear(o,x+dx+1,y-dy,z+dz-t.length-2,t.width,t.height,1);
        }
        prevX=dx; prevY=dy; prevZ=dz;
    }
    private static void clear(Generation.Owner o, int x,int y,int z,int w,int h,int l) {
        for (int i=0;i<w;i++) for (int j=0;j<h;j++) for (int k=0;k<l;k++)
            Generation.write(o.level,new BlockPos(x-i,y+j,z-k),Blocks.AIR.defaultBlockState());
    }
    private int[] path() { return wheel() ? RidePath.WHEEL_Y : RidePath.DROP_Y; }
    private boolean dropSeat(ServerPlayer p) {
        double px = p.getX()-x, pz = p.getZ()-z;
        return (Math.abs(px-.5)<=.9 || Math.abs(px+6.5)<=.9) && Math.abs(pz+3)<=2.9
            || Math.abs(px+3)<=2.9 && (Math.abs(pz+6.5)<=.9 || Math.abs(pz+.5)<=.9);
    }
    void dismount() { ride = null; syncY = null; }
    private void driveRide(Generation.Owner o, ServerPlayer p) {
        if (ride == -2) {
            if (slide == (wheel() ? 1 : 2)) { ride = -1; if (drop()) delay = 500; }
        } else if (ride == -1) {
            if (wheel() ? p.distanceToSqr(x-4,y+1,z-36) < 1 : dropSeat(p) && Math.abs(p.getY()-y-2.75)<=1) {
                ride = 0;
                syncY = wheel() ? p.getY() : y+2.5;
            }
        } else if (wheel() ? p.distanceToSqr(x-4.5,y+1+path()[ride],z-35.5-RidePath.WHEEL_Z[ride])>=4 : !dropSeat(p)) {
            dismount();
            o.tell("Thanks for your visit!");
        } else if (ride < path().length-1) {
            ride++;
            syncY = y+(wheel() ? 1.0 : 2.5)+path()[ride];
            double zMove = wheel() ? RidePath.WHEEL_Z[ride-1]-RidePath.WHEEL_Z[ride] : 0;
            teleport(p,p.getX(),syncY,p.getZ()+zMove);
        }
    }
    private static void teleport(ServerPlayer player, double x,double y,double z) {
        player.teleportTo(x,y,z);
        player.fallDistance=0;
    }
}
