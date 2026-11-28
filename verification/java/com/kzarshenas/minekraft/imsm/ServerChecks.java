package com.kzarshenas.minekraft.imsm;

import com.mojang.authlib.GameProfile;
import java.nio.file.*;
import java.util.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = Imsm.ID)
public class ServerChecks {
    private static ServerLevel level;
    private static ServerPlayer alice, bob;
    private static Generation.Owner a,b;
    private static int stage, ticks;
    private static final BlockPos HOUSE = new BlockPos(4,160,4), TREE = HOUSE.east(48), LIVE = TREE.east(64);
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }
    private static ServerPlayer player(String name, BlockPos pos) {
        var result = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()),name));
        result.setPos(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5);
        level.addNewPlayer(result);
        return result;
    }
    private static BlockHitResult hit(BlockPos pos) { return new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP,pos,false); }
    private static void place(ServerPlayer player,String id, BlockPos pos, boolean sneak) {
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
        var stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Imsm.ID,id)));
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);
        player.setShiftKeyDown(sneak);
        var result = stack.useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit(pos.below())));
        player.setShiftKeyDown(false);
        check(result.consumesAction(), "BlockItem placement " + id);
    }
    private static void use(ServerPlayer player,BlockPos pos, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);
        player.gameMode.useItemOn(player,level,stack,InteractionHand.MAIN_HAND,hit(pos));
    }
    private static void landscapes() {
        var pos = HOUSE.east(192);
        for (String id : List.of("blockcheckerboard", "blockbigworld", "blockcloud")) {
            a.rows.put(id, 1);
            a.scale = 3;
            place(alice,id,pos,false);
            var plan = LandscapeBlock.plan(level,pos,id);
            check(plan.rows() == 1 && b.terrain.isEmpty() && level.getBlockEntity(pos) instanceof LandscapeBlock.Settings,
                id + " stores the plan without starting a job");
            var saved = level.getBlockEntity(pos).getUpdateTag(level.registryAccess());
            check(saved.getInt("Rows")==1 && saved.getLong("Seed")==plan.seed(),id + " settings available in chunk data");
            var predicted = plan.bounds(id,pos,name -> Template.get(name).dimensions,level.getMinBuildHeight(),level.getMaxBuildHeight());
            use(bob,pos,new ItemStack(Items.BOOK));
            var job = b.terrain.removeFirst();
            check(job.rows==1 && job.stride==plan.stride() && level.isEmptyBlock(pos),id + " confirms the placer's settings for another player");
            if (id.equals("blockcloud")) {
                var actual = new BuildBounds(level.getMinBuildHeight(),level.getMaxBuildHeight());
                int count = 0;
                boolean done;
                do {
                    done = job.step(b);
                    var cloud = b.builds.removeLast();
                    actual.include(cloud.template.dimensions.bounds(BlockPos.of(cloud.origin)));
                    if (++count == 1) job = Imsm.JSON.fromJson(Imsm.JSON.toJson(job),Landscape.class);
                } while (!done);
                check(count==3 && actual.writable().equals(predicted.writable()),"cloud jobs match seeded preview across a saved cursor");
            } else {
                int side = plan.stride() * 2;
                var low = id.equals("blockbigworld") ? pos.atY(0) : pos;
                var high = low.offset(side-1,id.equals("blockbigworld") ? 255 : 0,side-1);
                check(predicted.writable().equals(net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(low,high)),
                    id + " previews the legacy spiral extents");
                if (id.equals("blockcheckerboard")) {
                    while (!job.step(b)) { /* drain three tiles */ }
                    check(level.getBlockState(pos.offset(31,0,31)).is(Blocks.COAL_BLOCK)
                        && level.getBlockState(pos.offset(31,0,0)).is(Blocks.WHITE_WOOL),"confirmed checkerboard writes both far corners");
                }
            }
            a.rows.remove(id);
        }
        a.scale = 2;
    }

    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("imsmtest").requires(s -> s.hasPermission(4)).executes(ctx -> {
            level = ctx.getSource().getLevel();
            try {
                var path = Path.of("../../../src/main/resources/imsm/structs");
                int templates = 0;
                long cells = 0;
                try (var files = Files.list(path)) {
                    for (var file : files.sorted().toList()) {
                        var t = Template.get(file.getFileName().toString().replace(".structure",""));
                        for (int i=0;i<t.size;i++) t.state(i);
                        templates++; cells += t.size;
                    }
                }
                check(templates==952,"all 952 templates decoded and " + cells + " block states resolved");
                alice=player("IMSM-A",HOUSE); bob=player("IMSM-B",TREE);
                a=Generation.owner(alice); b=Generation.owner(bob);
                check(!Generation.canPlace(level,new BlockPos(0,-1,0)) && !Generation.canPlace(level,new BlockPos(0,256,0))
                    && Generation.canPlace(level,new BlockPos(0,255,0)),"original vertical placement bounds");
                int tabEntries = 0;
                for (var key : BuiltInRegistries.CREATIVE_MODE_TAB.keySet()) if (key.getNamespace().equals(Imsm.ID)) {
                    var tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(key);
                    tab.buildContents(new CreativeModeTab.ItemDisplayParameters(level.enabledFeatures(),true,level.registryAccess()));
                    tabEntries += tab.getDisplayItems().size();
                }
                check(tabEntries==852,"original creative groups contain all 852 items");
                long recipes = level.getRecipeManager().getRecipes().stream().filter(r -> r.id().getNamespace().equals(Imsm.ID)).count();
                check(recipes==55,"all 55 original crafting recipes loaded");
                var nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
                check(Generation.owner(nether,alice.getUUID())!=a,"dimensions have independent jobs and undo");
                // Use the upper build limit to count scheduler cells independently of terrain cost.
                var aJob = a.build("transporthighway2eastwest",HOUSE.atY(260),true,true);
                var bJob = b.build("transporthighway2eastwest",TREE.atY(260),true,true);
                Generation.tick(new ServerTickEvent.Post(() -> true,level.getServer()));
                int processed = aJob.cursor+bJob.cursor;
                check(processed>0 && processed<=Imsm.CELLS.get(),"shared schematic budget: "+processed+" cells in one server tick");
                a.builds.remove(aJob); b.builds.remove(bJob);
                a.last=null; b.last=null; a.pendingUndo=null; b.pendingUndo=null;
                check(!Imsm.INSTANT_BUILD.get(), "two-step placement is the server default");
                var staged = HOUSE.east(20);
                Imsm.INSTANT_BUILD.set(true);
                place(alice,"blockhouse",staged,true);
                var obstacle = staged.west();
                level.setBlockAndUpdate(obstacle,Blocks.DIAMOND_BLOCK.defaultBlockState());
                use(alice,staged,new ItemStack(Items.REDSTONE));
                check(!a.glass.isEmpty() && level.getBlockState(obstacle).is(Blocks.DIAMOND_BLOCK),"legacy outline only in air");
                use(alice,staged,new ItemStack(Items.BOOK));
                check(a.glass.isEmpty() && !a.replace.get("blockhouse") && b.replace.isEmpty(),"legacy preview cleanup and per-player settings");
                level.removeBlock(staged,false);
                place(bob,"blockhouse",staged,false);
                check(b.placements.size()==1,"instantBuild queues normal placement");
                b.step();
                check(b.last != null && b.last.name.equals("blockhouse") && level.isEmptyBlock(staged),"instantBuild activates without confirmation");
                b.builds.clear(); b.last=null;
                Imsm.INSTANT_BUILD.set(false);
                landscapes();

                place(bob,"blockhouse",HOUSE,false);
                place(bob,"blockgianttree",TREE,false);
                var cancel = HOUSE.east(14);
                place(alice,"blockcheckerboard",cancel,false);
                alice.setShiftKeyDown(true);
                use(alice,cancel,new ItemStack(Items.BRICK));
                alice.setShiftKeyDown(false);
                check(level.isEmptyBlock(cancel) && a.terrain.isEmpty(),"sneak-use with an item cancels a pending landscape");
                check(!level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new AABB(cancel).inflate(1),
                    e -> e.getItem().is(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Imsm.ID,"blockcheckerboard")))).isEmpty(),
                    "survival cancel drops the generator");
                place(alice,"blockhouse",cancel,false);
                alice.gameMode.destroyBlock(cancel);
                check(level.isEmptyBlock(cancel) && a.builds.isEmpty(),"breaking cancels a pending schematic");
                stage=6; ticks=0;
            } catch (Throwable ex) { stage=0; ex.printStackTrace(); System.out.println("IMSM_TEST_FAILED " + ex); }
            return 1;
        }));
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if (stage==0) return;
        try {
            if (++ticks>1000) throw new AssertionError("Timeout at stage "+stage);
            if (stage==6 && ticks >= 4) {
                check(level.getBlockState(HOUSE).getBlock() instanceof GeneratorBlock pending
                    && pending.generator.template().equals("blockhouse") && pending.generator.anchor(HOUSE).equals(HOUSE)
                    && level.isEmptyBlock(HOUSE.offset(-5,0,-7)) && !a.active() && !b.active(),
                    "pending house exposes its footprint key and anchor, with no generation after four ticks");
                use(alice,HOUSE,new ItemStack(Items.REDSTONE));
                use(bob,TREE,ItemStack.EMPTY);
                check(level.isEmptyBlock(HOUSE) && level.isEmptyBlock(TREE), "any item or empty hand confirms");
                stage=1;
            } else if (stage==1 && !a.active() && !b.active()) {
                check(level.getBlockState(HOUSE.offset(-5,0,-7)).is(Blocks.COBBLESTONE),"staged house built");
                check(level.getBlockState(TREE.offset(-8,0,-10)).is(Blocks.OAK_LOG),"pending tree generated on confirmation");
                check(a.last.name.equals("blockhouse") && b.last.name.equals("blockgianttree"),"separate undo targets");
                place(alice,"removerlast",HOUSE.east(3),false);
                stage++;
            } else if (stage==2 && !a.active()) {
                check(level.isEmptyBlock(HOUSE.offset(-5,0,-7)) && level.getBlockState(TREE.offset(-8,0,-10)).is(Blocks.OAK_LOG),"undo block preserved other player's build");
                place(alice,"liveboat",LIVE,false);
                check(a.live.isEmpty() && level.getBlockState(LIVE).getBlock() instanceof GeneratorBlock, "live boat waits for confirmation");
                use(alice,LIVE,ItemStack.EMPTY);
                alice.setPos(LIVE.getX()+200,LIVE.getY(),LIVE.getZ());
                stage++;
            } else if (stage==3 && !a.live.isEmpty()) {
                check(a.live.getFirst().frame==null && a.live.getFirst().phase==0,"owner outside activation distance");
                bob.setPos(LIVE.getX(),LIVE.getY(),LIVE.getZ());
                var cmd=event.getServer().getCommands();
                cmd.performPrefixedCommand(bob.createCommandSourceStack(),"removelive");
                check(a.live.size()==1 && b.live.isEmpty(),"remove-live isolated by owner");
                alice.setPos(LIVE.getX(),LIVE.getY(),LIVE.getZ());
                stage++;
            } else if (stage==4 && a.live.getFirst().slide==1) {
                var live = a.live.getFirst();
                check(live.waiting && live.phase==1,"live frame zero placed and advanced");
                var chat = new ServerChatEvent(alice,"8",net.minecraft.network.chat.Component.literal("8"));
                Controls.chat(chat);
                check(chat.isCanceled() && !live.waiting && live.distance==8,"owner's distance dialogue");
                event.getServer().getCommands().performPrefixedCommand(alice.createCommandSourceStack(),"removelive");
                check(a.live.isEmpty(),"remove-live stopped animation");
                event.getServer().getCommands().performPrefixedCommand(alice.createCommandSourceStack(),"maze");
                for (int n : new int[]{2,8,1,1,1,4,2}) {
                    String text = ""+n;
                    Controls.chat(new ServerChatEvent(alice,text,net.minecraft.network.chat.Component.literal(text)));
                }
                check(a.maze!=null && a.maze.setup.wall==3 && b.maze==null,"maze manual settings isolated");
                stage++;
            } else if (stage==5 && a.maze==null) {
                check(level.getBlockState(LIVE.offset(-13,0,-13)).is(Blocks.GLASS),"maze wall built");
                stage=0;
                System.out.println("IMSM_PLAYER_CHECKS_OK");
            }
        } catch (Throwable ex) { stage=0; ex.printStackTrace(); System.out.println("IMSM_TEST_FAILED " + ex); }
    }
}
