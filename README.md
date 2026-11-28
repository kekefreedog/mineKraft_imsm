# mk_imsm

Instant Massive Structures Mod for Minecraft Java Edition 1.21.1 and NeoForge **21.1.268**. Install [minekraft_imsm-1.0.0.jar](dist/minekraft_imsm-1.0.0.jar) in the server and client `mods/` directories. Use Java 21. The JAR includes all 852 generator blocks and items, the original 952 templates, the legacy state table, and 55 crafting recipes.

## Build a structure

Place a generator to mark the build site. Release Use, then right-click the placed block with an empty hand or any item to start building on the server. Holding the placement button keeps the generator pending. Sneak-right-click or break it to cancel. In survival, a cancelled generator drops as an item. Anyone who can interact with the block can confirm it. The build and undo belong to the player who confirms. For example, use `/give @s minekraft_imsm:blockhouse` and place it on the ground. The 21 IMSM creative groups appear together at the end of the inventory tabs. **mk_imsm** is the first of these groups. Directional variants such as `publichospitalsmallwest` have their direction built into the template. Turning the player leaves that direction fixed.

Set `generation.instantBuild = true` to restore the original controls. In this mode, normal placement starts the build on the next server tick. **Sneak-place** a generator to stage it. The following right-click controls then apply to ordinary schematic generators.

| Held item | Action |
| --- | --- |
| Redstone dust | Show the original three glass outline planes. Glass occupies empty cells and is cleared on the next interaction or when the generator is removed. |
| Book | Toggle whether schematic air clears existing blocks. This setting belongs to the player, generator type, and dimension. |
| Fire charge | Erase the old port's removal volume at this generator. Its axes can differ from the visible building. |
| Empty hand or another item | Generate the structure using the current settings. |

Live generators animate for their owner within the original 100-block activation distance. Aircraft, boats and buses ask the owner for a distance in chat. Aircraft accept distances of 61 blocks and up. Use `/imsm ride` by your ferris wheel or freefall, then step into the boarding position. Use the command again to leave the ride.

## Placement preview

Hold a generator in either hand and aim at a block face. A green outline shows the space the structure will occupy. The numbers below the crosshair give its width (X), height (Y) and depth (Z) in blocks. The outline follows your aim, including side faces and replaceable blocks such as short grass. The held variant determines the orientation. If both hands hold a generator, the main hand takes priority.

The outline turns red when the client detects a blocked placement or a build limit. A partly clipped structure shows the writable dimensions. When the entire footprint is outside the build limits, the marker stays at the placement point. Existing terrain inside the outline is allowed because IMSM can build through it.

Live generators show the initial frame and any stationary base. The four volume removers show the area they clear. While held, the three landscape generators show their activation point. Once placed, the checkerboard, world magnifier and cloud field show their full planned dimensions. The placer’s row count and magnifier scale are saved with the block. A cloud generator also saves its random seed, so another player can confirm exactly the layout everyone previewed. Undo and live removal mark the activation point for the player’s existing target.

Once a generator is placed, everyone within 64 blocks can see its outline and a world label above the generator, even with empty hands. Pending generators survive chunk unloads and restarts. Existing generator blocks in migrated worlds are ready to preview and confirm. A migrated landscape block without saved settings uses the original default row count and scale. For clouds, its position supplies a repeatable seed. Removers retain their immediate placement behaviour.

The preview is local to your client and enabled by default. Set `placementPreview = false` in `config/minekraft_imsm-client.toml` to hide both the outline and the dimensions. Aiming sends no packets. Placed landscape settings travel with ordinary Minecraft chunk and block-entity updates.

## Undo, removers and commands

**Undo clears blocks.** Replacing terrain or an inventory discards its previous contents. The last-build target belongs to the acting player and dimension. Removing a live animation stops its motion and leaves the current frame in the world.

| Command or block | Effect |
| --- | --- |
| `/undo`, `/imsm undo`, `removerlast` | Cancel or erase the last schematic using its generated footprint. |
| `/removelive`, `/imsm removelive` | Stop all the owner's animations in the current dimension. |
| `livestructureremover` | Stop one of the owner's animations within two blocks of its bounds. |
| `remover8`, `remover16`, `remover32`, `remover64` | Clear 16 × 1 × 16, 16 × 256 × 16, 32 × 256 × 32, or 64 × 256 × 64 cells respectively. Volumes extend towards negative X, positive Y and negative Z. |
| `/maze`, `/imsm maze` | Open the owner's default or six-step manual maze dialogue. |
| `/ride`, `/imsm ride` | Board or leave the owner's ride. Vanilla's argument-taking ride commands are also available. |
| `/imsm generate <id> <x> <y> <z>` | Activate a generator at the given position. Requires permission level 2. The console has its own undo target per dimension. Use the lowercase ID without its namespace. |

For example, run `imsm generate transporthighway2eastwest 144 160 0` from the console. Original aliases include `/ridethis`, `/ridestructure`, `/mazegen`, `/generatemaze`, `/liveremove`, `/removelivestructures` and `/livestructuresremove`.

The checkerboard, giant-block landscape and cloud generators retain their spiral traversal and redstone row settings. Dye changes the giant-block scale. Their legacy item-based settings are available when `instantBuild` is enabled. Sneak-place the generator first to configure it.

## Configuration and saves

NeoForge writes `config/minekraft_imsm-server.toml` on first launch. The test server used these defaults.

```toml
[generation]
instantBuild = false
blocksPerTick = 4096
maxGenerationMillisPerTick = 10
```

The ranges are 200–65,536 work units and 1–40 ms. All players and dimensions share one tick budget. Template cells, block entities, entities and queued neighbor updates each consume work. Chunk loads, lighting, template decoding and a single world operation can take longer than the time allowance. IMSM preserves the server port's block placement limits of Y 0 through 255.

Each dimension stores its player jobs and animations in `data/minekraft_imsm.dat` under its save directory. After a restart, a player's unfinished work resumes when they enter that dimension. Console jobs resume on server startup. A completed build's undo target lasts for the current server session.

## Build and verification

```sh
./gradlew --no-daemon build
```

The build produces `build/libs/minekraft_imsm-1.0.0.jar` using the pinned NeoForge version and Java 21 toolchain. The source package is `com.kzarshenas.minekraft.imsm`. The conversion data and original templates are included as resources, so building and playing require no legacy installation.

See [the ID map](research/ID-MAP.md) for every migrated block and item. [The verification report](STATUS-CODEX.md) records the dedicated-server checks, client model audit, reproducible commands and compatibility differences.

Original IMSM by **SimJoo**. The 1.8 credits acknowledge Alex from the Lucky Block Mod. This standalone port follows the owner's `1.0-server.1` server build.
