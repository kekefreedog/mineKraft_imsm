# IMSM port status

Verified on November 28, 2026 with Temurin 21.0.13.1+2, Minecraft 1.21.1 and NeoForge 21.1.268. The [release JAR](dist/minekraft_imsm-1.0.0.jar) is 3,777,034 bytes. Its SHA-256 is `221d184e8b151996a39a2c240f2323b457d54c6e6bea51a6b31f35a131ce0bb3`.

## Port inventory

| Content | Result |
| --- | --- |
| Registry | 852 lowercase block IDs and 852 matching block items, including the original spelling of `residental`. [Complete ID map](research/ID-MAP.md) |
| Generator types | 827 ordinary schematic generators, 16 live generators, four volume removers, the last-build and live removers, and three procedural landscape generators |
| Resources | 952 byte-identical compressed templates, 852 blockstates, 852 block models, 852 item models, 81 original texture files, English names, 21 original tab groups and icons, and 55 crafting recipes |
| Runtime conversion | 42,297,461 template cells decoded. All 642 distinct ID/metadata pairs have entries in the supplied table. The packed table matches the reference byte for byte. |
| Distribution | Standalone Java 21 mod. Original Forge classes, the decompiler and verification classes are excluded from the JAR. |

## Evidence from the original port

The registration list comes from `IMSM` in the owner's server JAR. Java 21 `javap` and Vineflower 1.10.1 were used to inspect registrations, constructors and the generation algorithms. The 852 registrations select a subset of the original asset filenames. The creative tab, template name, default air mode, offsets and live settings follow the registered class, including cases where the registry and template names differ.

For example, `BlockHouse` passes `("BlockHouse", true, 0, 0, 0)` to `BlockStructure`. `StructureCreator`, `SchematicStructure.initSingleBlockPlacer`, `Structure.initCenterPos` and `StructureUtils.getWorldPos` together put the first cell at the following position. Here W and D are the NBT `Width` and `Length`, and the anchor includes the constructor offsets.

```text
X = anchorX + 1 - 2 × floor(W / 2)
Y = anchorY
Z = anchorZ + 1 - 2 × floor(D / 2)
index = localX + W × (localZ + D × localY)
```

The house is 6 × 8 × 9. At (0, 160, 0) its first cell is (−5, 160, −7). The tests also exercise the highway generator's +1 vertical offset. Doors and double plants combine metadata from both halves. Flower pots, skulls and note blocks recover state from their tile tags. Mojang's DataFixer upgrades legacy entity and block-entity NBT, including numeric item stacks. Generated entity copies receive fresh UUIDs.

The original mod JAR has SHA-256 `6255c8540849f9286e9410ab43aeb62c8fb19acd6d282bb907e722a4aad79f08`. The owner's server build has SHA-256 `6a57b15256cfecbd698b4ab4f553a0577a575579d20bb8b7530b6c9347010bd0`.

## Dedicated-server verification

A production NeoForge installation loaded the JAR from an isolated `mods/` directory. Both boots reached `Done`, both exited successfully following `stop`, and both saved all dimensions. The two console logs contained **zero ERROR or FATAL entries**.

| Generator | Anchor | Examples of world assertions |
| --- | --- | --- |
| `blockhouse` | (0, 160, 0) | Cobblestone at (−5, 160, −7), oak planks at (−1, 161, −7), north-facing chest at (−3, 160, 0) with mushroom stew in slot 5 |
| `transportroad1eastwest` | (32, 160, 0) | Stone at (17, 160, −15) and glowstone at (17, 160, −11) |
| `blockgianttree` | (64, 160, 0) | Vertical oak log at (56, 160, −10) |
| `publichospitalsmallwest` | (96, 160, 0) | Light gray wool at (84, 161, −13) and quartz at (84, 161, −12) |
| `transporthighway2eastwest` | (144, 160, 0) | Stone at (113, 161, −17) and glowstone at (113, 167, −30) |

Undo cleared both highway samples and preserved the house. A second highway build was stopped with a saved placement cursor of **16,384 of 19,456**. On restart the job completed, both samples were present, and undo cleared them again.

A mapped house-generator block also survived restart and stayed idle. Its expected first build cell remained air.

A separate dedicated-server fixture used two simulated players, actual block-item placement, server commands, chat and server ticks. It decoded every template, checked all creative-tab entries and recipes, and exercised both placement modes. With the default settings, ordinary schematic, live and landscape placement left a pending block. A second player confirmed the house with redstone and received the undo target. Empty-hand confirmation built the tree. Sneak-use cancelled a landscape and dropped its generator in survival. Breaking a pending schematic cancelled it. With `instantBuild` enabled, the suite verified automatic generation, legacy glass cleanup and the book setting. It also checked player and dimension isolation, the last-build remover and the legacy vertical limits. Two jobs shared **4,096** processed cells in one tick. A live boat paused outside the owner's range, drew a frame when the owner returned, accepted the owner's travel distance, and stopped on the owner's command. A second player's remove-live command left it running. Manual maze setup produced the selected wall material.

The headless client-data run used Minecraft's blockstate model loader for every registered state. It parsed item and parent model dependencies and decoded referenced PNGs. It resolved **852 blockstates, 852 item models, 1,707 distinct models including parents, 75 referenced textures, zero missing models or textures**.

## Placement preview verification

The client reads the three schematic dimensions and shares the generation code's anchor, corner and frame placement calculations. The preview audit compared all 827 ordinary generators, 16 live generators and four volume removers against their expected extents. For live generators it checked every frame at the initial position and included the stationary base when present. All 847 matched. The two history-dependent removers and three procedural landscape generators showed their labelled activation points. The audit also exercised partial and complete clipping at the legacy build limits.

An automated Minecraft client on Apple M2 OpenGL 4.1 captured the world framebuffer before and after the production render event and checked the HUD separately. Thirteen cases passed.

| Client case | Framebuffer result |
| --- | --- |
| House in main hand, house in offhand, side-face placement, replaceable short grass | Green outline and **6 × 8 × 9** below the crosshair |
| Player obstructing placement, volume remover clipped at Y 255 | Red outline and red explanatory HUD text |
| Preview disabled, ray miss, empty hands with no pending generator nearby | Zero preview pixels in both the world and the HUD |
| Empty-handed observer, pending house received with a full chunk | Green outline and **6 × 8 × 9** rendered above the generator. The test counted 456 world-label pixels. |
| Pending generator removed, or preview disabled with a generator still present | Zero preview pixels |
| Another pending generator received through an ordinary block update | The same outline and 456 world-label pixels appeared after the chunk mesh rebuilt. |

Every nearby client can derive the pending box from ordinary chunk and block updates. The server stores the generator as its existing block ID. A block entity, owner record or preview packet is unnecessary. The test capture shows a player looking away from the pending house generator with both hands empty. [Framebuffer capture](research/placement-preview.png)

The client also registered a separate verification tab named `zz_imsm_fixture:late`. The sorted NeoForge category list contained the ten vanilla groups, the foreign tab and all 21 IMSM groups in their original sequence from `structures` through `livestructures`. The check prints the full list as `IMSM_TAB_TAIL_OK`. NeoForge draws its pinned search, hotbar, operator and inventory controls separately. The tab-order test ran in an isolated client with the verification tab. The complete NAS modpack was outside that run.

## Behaviour differences and verification limits

- By default, schematic, live and landscape generators wait for a second click. The six remover blocks retain their original placement behaviour. The server setting `generation.instantBuild = true` restores next-tick builds and the original staged item controls.
- The scheduler also budgets live frame cells and procedural building work. Large frames can take extra ticks. Owner-only rides retain the legacy paths and boarding points. The runtime checks exercised a boat. Full flight routes, vehicle collisions and a complete occupied ferris-wheel or freefall ride still lack an in-game playthrough.
- The maze reports percentage progress in the owner's action bar. Chest selection samples eligible cells without replacement, so the job can finish if a small maze has fewer eligible locations than requested.
- Modern neighbor updates, fluids, lighting and entity physics follow Minecraft 1.21.1. Free entities use the coordinates stored by the schematic and the original placement translation. Some legacy templates contain entity coordinates outside their block volume.
- New progress is stored through NeoForge dimension SavedData. Importing 1.8 text checkpoints or assigning historical builds to a player is outside this port. The supplied conversion table covers the template corpus. The separate task of migrating an existing 1.8 world still requires its world-conversion tooling.
- Every template and registered model was decoded. World assertions sampled five named structures, player interactions and a live frame. Visual inspection in a graphical multiplayer session and a world-by-world comparison of all 952 structures remain unverified.

## Reproduce

Build the distribution with Java 21 and `./gradlew --no-daemon build`. The original verification used the shared Gradle cache named in the project request and also passed `--offline`.

Run the model audit with `./gradlew --no-daemon -I verification/check.gradle runModelCheck`. For the simulated-player suite, use a fresh `build/verification/server/` with the test installation's accepted EULA and run `./gradlew --no-daemon -I verification/check.gradle runServer`. At `Done`, enter `imsmtest`. Wait for `IMSM_PLAYER_CHECKS_OK`, then enter `stop`.

To repeat the framebuffer check, copy a disposable Minecraft 1.21.1 world into `build/verification/preview-client/saves/preview-test/` so that its `level.dat` is directly inside `preview-test/`. The fixture places its camera and test blocks in that copy. Set the following entries in `build/verification/preview-client/options.txt` for unattended startup.

```text
onboardAccessibility:false
pauseOnLostFocus:false
tutorialStep:none
graphicsMode:0
guiScale:2
```

Run `./gradlew --no-daemon -I verification/check.gradle runPreviewCheck` with a working OpenGL display. It prints `IMSM_PREVIEW_FRAMEBUFFER_OK` and saves `preview-*.png` in the isolated client directory. Pixel counts vary with the display. The assertions check colour, visibility and geometry.

The production smoke test accepts an installed NeoForge server, its existing EULA acknowledgement, the JAR, and a fresh working directory. It checks the world using vanilla console predicates and verifies the persisted checkpoint between two real server processes.

```sh
python3 verification/dedicated.py \
  --install /path/to/neoforge-21.1.268-server \
  --work build/verification/production-smoke \
  --jar dist/minekraft_imsm-1.0.0.jar
```
