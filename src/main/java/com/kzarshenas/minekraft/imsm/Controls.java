package com.kzarshenas.minekraft.imsm;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.*;
import static net.minecraft.commands.Commands.*;

final class Controls {
    static void activate(Generation.Owner owner, Imsm.Generator def, BlockPos pos, ItemStack held) {
        activate(owner, def, pos, held, null);
    }

    static void activate(Generation.Owner owner, Imsm.Generator def, BlockPos pos, ItemStack held, LandscapePlan plan) {
        owner.clearPreview();
        var level = owner.level;
        String id = def.id();
        if (def.template() == null) {
            if (id.equals("removerlast")) { owner.undo(); return; }
            if (id.equals("livestructureremover")) {
                for (var it = owner.live.iterator(); it.hasNext();) {
                    var a = it.next();
                    if (a.near(Vec3.atLowerCornerOf(pos),2)) {
                        it.remove();
                        if (a.id.equals(owner.distanceInput)) owner.distanceInput = null;
                        owner.tell("Removed this structure's movements.");
                        break;
                    }
                }
                return;
            }
            if (def.remove() == null && held.is(Items.REDSTONE)) {
                int rows = owner.rows.getOrDefault(id, Landscape.defaultRows(id)) * 2;
                if (rows > (id.equals("blockbigworld") ? 20000 : 2000)) rows = 1;
                owner.rows.put(id, rows);
                owner.tell("Landscape rows: " + rows);
                return;
            }
            if (id.equals("blockbigworld") && held.getItem() instanceof DyeItem) {
                owner.scale = owner.scale == 64 ? 2 : owner.scale + 1;
                owner.tell("Block scale: " + owner.scale);
                return;
            }
            level.removeBlock(pos,false);
            owner.terrain.add(new Landscape(def,pos,owner,plan));
            return;
        }

        var anchor = def.anchor(pos);
        boolean air = owner.replace.getOrDefault(id, def.air());
        if (def.slides() > 0) {
            var a = new Animation(def, anchor);
            if (!a.moving()) a.base = owner.build(def.template(),anchor,air,true).id;
            owner.live.add(a);
            level.removeBlock(pos,false);
            if (a.moving()) {
                owner.mazeSetup = null;
                owner.distanceInput = a.id;
                owner.tell(a.aircraft() ? "How many blocks would you like to fly? Enter a distance above 60." : "Enter the travel distance in blocks.");
            } else if (a.wheel() || a.drop()) owner.tell("Use /ride to ride this structure.");
        } else if (held.is(Items.BOOK)) {
            owner.replace.put(id,!air);
            owner.tell(air ? "Schematic air will leave existing blocks in place." : "Schematic air will clear existing blocks.");
        } else if (held.is(Items.REDSTONE)) {
            var t = Template.get(def.template());
            var offset = def.offset();
            owner.previewAnchor = pos.asLong();
            for (int i=0;i<t.length;i++) for (int j=0;j<t.height;j++) {
                // The 1.8 outline consists of the three planes touching the generator.
                int count = i == 0 || j == 0 ? t.width : 1;
                for (int k=0;k<count;k++) {
                    if (i==offset[0] && j==offset[1] && k==offset[2]) continue;
                    var cell = anchor.offset(-i,j,-k);
                    if (Generation.canPlace(level,cell) && level.getBlockState(cell).is(Blocks.AIR) && level.setBlock(cell, Blocks.GLASS.defaultBlockState(),2))
                        owner.glass.add(cell.asLong());
                }
            }
        } else if (held.is(Items.FIRE_CHARGE)) {
            Generation.write(level,anchor,Blocks.AIR.defaultBlockState());
            owner.eraseFallback(def.template(),anchor);
            owner.last = null;
            owner.pendingUndo = null;
        } else {
            owner.build(def.template(),anchor,air,true);
            level.removeBlock(pos,false);
        }
    }

    static void chat(ServerChatEvent event) {
        var o = Generation.dialogue(event.getPlayer());
        if (o == null) return;
        event.setCanceled(true);
        try {
            int n = Integer.parseInt(event.getRawText().strip());
            if (o.mazeSetup != null) o.mazeSetup.answer(o,n);
            else for (var a : o.live) if (a.id.equals(o.distanceInput)) { a.depart(o,n); return; }
        } catch (NumberFormatException ignored) { o.tell("Enter a whole number."); }
    }

    private static Generation.Owner owner(CommandSourceStack src) throws CommandSyntaxException {
        if (src.getEntity() instanceof ServerPlayer p) return Generation.owner(p);
        if (!src.hasPermission(2)) throw CommandSourceStack.ERROR_NOT_PLAYER.create();
        return Generation.owner(src.getLevel(),Generation.CONSOLE);
    }
    static void register(RegisterCommandsEvent event) {
        var d = event.getDispatcher();
        var root = literal("imsm");
        for (String action : new String[]{"undo","maze","ride","removelive"}) {
            var node = literal(action).executes(ctx -> action(ctx,action));
            root.then(node);
            d.register(node);
        }
        for (String alias : new String[]{"ridethis","ridestructure"}) d.register(literal(alias).executes(c -> action(c,"ride")));
        for (String alias : new String[]{"mazegen","generatemaze"}) d.register(literal(alias).executes(c -> action(c,"maze")));
        for (String alias : new String[]{"removelivestructures","liveremove","livestructuresremove"}) d.register(literal(alias).executes(c -> action(c,"removelive")));
        root.then(literal("generate").requires(src -> src.hasPermission(2))
            .then(argument("id",StringArgumentType.word()).suggests((c,b) -> SharedSuggestionProvider.suggest(Imsm.CATALOG.keySet(),b))
            .then(argument("pos",BlockPosArgument.blockPos()).executes(ctx -> {
                String id = StringArgumentType.getString(ctx,"id");
                var def = Imsm.CATALOG.get(id);
                if (def == null) { ctx.getSource().sendFailure(Component.literal("Unknown IMSM generator " + id)); return 0; }
                var pos = BlockPosArgument.getSpawnablePos(ctx,"pos");
                activate(owner(ctx.getSource()),def,pos,ItemStack.EMPTY);
                ctx.getSource().sendSuccess(() -> Component.literal("Activated " + id + " at " + pos.toShortString()),false);
                return 1;
            }))));
        d.register(root);
    }

    // Vanilla's argument-taking /ride branch has a level-two permission requirement.
    // Route only the bare IMSM spelling for ordinary players.
    static void legacyRide(CommandEvent event) {
        var parsed = event.getParseResults();
        var src = parsed.getContext().getSource();
        if (parsed.getReader().getString().trim().equals("ride") && src.getEntity() instanceof ServerPlayer p && !src.hasPermission(2)) {
            event.setCanceled(true);
            ride(Generation.owner(p),p);
        }
    }
    private static int action(CommandContext<CommandSourceStack> ctx, String action) throws CommandSyntaxException {
        var src = ctx.getSource();
        var o = owner(src);
        switch (action) {
            case "undo" -> o.undo();
            case "maze" -> {
                var p = src.getPlayerOrException();
                if (o.maze != null) { o.tell("Your maze is still generating."); return 0; }
                o.distanceInput = null;
                o.mazeSetup = new Maze.Setup();
                o.mazeSetup.anchor = BlockPos.containing(p.position()).asLong();
                o.tell(o.mazeSetup.prompt());
            }
            case "ride" -> ride(o,src.getPlayerOrException());
            case "removelive" -> {
                o.tell("Removed " + o.live.size() + " live structures.");
                o.live.clear();
                o.distanceInput = null;
                o.framesReady = false;
            }
        }
        return 1;
    }
    private static void ride(Generation.Owner o, ServerPlayer p) {
        for (var a : o.live) if (a.ride != null) { a.dismount(); return; }
        for (var a : o.live) if ((a.wheel() || a.drop()) && a.near(p.position(),5)) {
            a.ride = -2;
            o.tell(a.wheel() ? "Hop aboard the bottommost cart." : "Hop aboard on the next ride.");
            return;
        }
        o.tell("Step closer to your ferris wheel or freefall.");
    }
}
