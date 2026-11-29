# Owner feature request (2026-11-28): placement preview box
"It would be so cool to have a boundary highlight box that represents the dimension of the building once we are placing
the block, before building it."
- While the player holds any IMSM generator block item and looks at a block face, render client-side the exact boundary
  box of the structure that WOULD be generated there: same origin/offset, size and orientation (facing/rotation) logic as the
  real generation code (reuse it, do not duplicate the math), updating live as the player moves/rotates.
- Style: thin coloured outline (like the vanilla block outline but larger), optional faint translucent faces, colour red if the
  area is obstructed/not allowed (if the generator checks that) else green; show the dimensions (W x H x D) as small text or in
  the action bar.
- Client-only rendering (RenderLevelStageEvent), no server load; toggleable with a client config option (default on).
- Verify with a headless client render or framebuffer check; document in README.

## Owner change (2026-11-28 19:20) — TWO-STEP BUILD (replaces "build immediately on placement")
"When I place the block it builds directly, whereas I would like to place first, with a preview highlight boundary box of
the size of this one, and if I click again on the block it builds it."
1. Placing ANY IMSM generator block (schematic + live + landscape generators; NOT the removers' undo behaviour unless the
   same pattern fits) must NOT generate. The block stays in the world as a "pending" generator.
2. Each player sees the staged boundary box and W × H × D label only while their crosshair targets the pending
   generator block. Empty hands work. Looking away hides both, and aiming back restores them while the block is
   still pending. Building or removing the generator ends its staged preview. Render it client-side from the block
   position, facing and any synced settings, using the same placement geometry as generation and the held-item preview.
3. Right-click (use, empty hand or any item) on the pending block => build exactly as before (same result as old instant
   placement, including undo/remover bookkeeping). Sneak + right-click or breaking the block => cancel (block drops/back
   to inventory in survival, no build).
4. Server-authoritative; works on the dedicated server (NAS) with many players; config option `instantBuild` (default
   false) restores the old behaviour.
5. Pending generator blocks that already exist in the migrated world (old 1.8 leftovers mapped to minekraft_imsm:*) must
   wait for a right-click and show the box when targeted. Loading their chunk must never start a build.
6. Verify: dedicated-server test (place -> nothing built + box data present; use -> structure built identical to before;
   sneak-use -> cancelled) and client framebuffer checks targeting a pending block, looking away, and targeting its site after building or removal. Update README + STATUS-CODEX.md, rebuild dist/.

## Owner change (2026-11-28 19:25) — creative tab order
"In inventory, put the IMSM group blocks at the end, next to the other groups."
- All 21 mk_imsm creative tabs must come LAST in the creative inventory, after every other tab (vanilla, BOP, Create,
  Create Aeronautics, Automobility, all other minekraft_* tabs...), contiguous, keeping their current internal order.
- Use NeoForge tab ordering (withTabsBefore/withTabsAfter against the actual registered tab ids at runtime, e.g. compute
  the last non-IMSM tab from BuiltInRegistries.CREATIVE_MODE_TAB / CreativeModeTabRegistry), not hard-coded page numbers;
  must stay correct if other mods are added. Verify in the client check (dump the sorted tab list: imsm tabs are the tail).
