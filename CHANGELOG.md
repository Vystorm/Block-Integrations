## 2.59.0-26.2 — 2026-12-27

- New languages: Dutch, Polish, Indonesian, Japanese, Korean, Turkish, Vietnamese and Greek. All texts are translated, 16 languages in total. Players get the language of their Minecraft client automatically or pick one with `/language`. Vystorm Core 0.92.0 has the same languages for its own menus and the language selection.
- Permission descriptions are in English. Utility upgrades and spawner pickup are now part of `blockintegrations.*` and `blockintegrations.admin`.

## 2.58.0-26.2 — 2026-12-26

- Needs Vystorm Core 0.91.0 or newer.
- YAML error handling now comes from Vystorm Core: a config.yml with a typo is still left as it is, reported with line and column, and the settings menu still does not save over it.
- The build checks of machines, warp pads, upgrades and grenades (may this player build here?) now ask protection plugins through Vystorm Core. The answer is the same as before, but block loggers such as CoreProtect no longer see these checks as placed blocks.

## 2.57.1-26.2 — 2026-12-26

- `/bi towers list <name>` with a name this server has never seen now says so ("No player named ... has played here.") instead of showing an empty list, and no longer asks Mojang for the name, which could make the server wait.
- config.yml: the settings that had no explanation of their own (upgrade prices and scaling of the block combos, tower values, traps, anvils, fuel machines, grenades and more) now have a short comment. No setting, default or behaviour changed, and an existing config.yml is kept as it is.

## 2.57.0-26.2 — 2026-12-20

- Building guide (`/bi menu`): the tabs have short names (Combos, Towers, Traps, Workshop) so they stay readable on small screens and in every language.
- Tower pages in the guide start with "Build: ..." like the combo pages, without repeating the tower name or the upgrade note that the page already shows below.
- Portuguese: the tower structure line in `/bi towers` has its missing colon after the tower name again.

## 2.56.1-26.2 — 2026-12-17

- Inside: the code is split into smaller parts by feature, the way Vystorm Core is. Commands, permissions, configs and saved data stay exactly the same.
- Requires Vystorm Core 0.88.0 or newer.

## 2.56.0-26.2 — 2026-12-16

- Runs on Folia: machines, towers, traps, furnaces, guard hives and grenades work on the thread of the area they stand in. On Folia the web page lists your machines with their saved state, and upgrades and taking tower loot happen in the game only. Paper, Purpur and Spigot keep everything as before.
- Requires Vystorm Core 0.88.0 or newer.
- Machine guard (`combos.guard.enabled`, on): no block of a finished combo, neither the top block nor the blocks under it that belong to the build, can be blown up, moved by pistons, washed away or burnt, so a machine keeps its upgrades, stored items and XP. Blocks around the build stay ordinary; breaking a machine by hand works as before.

## 2.55.3-26.2 — 2026-12-12

- Minecraft 1.20.6 only: the "Sorter Locks" and "Chest priorities" menus in `/bi menu` work again. Their buttons did nothing and every click wrote an error to the console.

## 2.55.2-26.2 — 2026-12-12

- Warp pads read properly in French, Italian, Brazilian Portuguese and Russian: the old machine translation ("warts", "cushions", "distortion pads") is replaced by one plain name per language in chat, menus, the config editor, the web guide and the command help.
- A few click hints that were still English ("Click:") or garbled in Russian and Portuguese now read in the player's language.

## 2.55.1-26.2 — 2026-12-10

- Everything is on by default again (with Vystorm Core 0.85.0 or newer): a new install starts with all features on, exactly as shipped, and there is no "click to set it up" line any more. Switch off what you do not want in `/vadmin features BlockIntegrations` or in the setup wizard (`/vadmin setup BlockIntegrations`), which is now optional. Noisy chat messages are off by default. A server that installed this plugin with Core 0.84.0 and never changed it gets its features switched on once when Core 0.85.0 starts; anything you chose yourself stays as it is.
- The chat lines "nothing was sorted" (sorter) and "nothing was picked up" (vacuum) are off on new installs (`messages.show-when-nothing-moved`, `vacuum.messages.show-when-nothing-moved`; existing servers keep their setting). The config editor names them plainly.

## 2.55.0-26.2 — 2026-12-09

- New installs start with all gameplay features off. They switch on when you run the setup wizard: Vystorm Core shows admins a "Click to set it up" line when they join, or type `/vadmin setup BlockIntegrations` (from the console `/vadmin setup BlockIntegrations all`). Existing servers keep their current settings.
- Needs Vystorm Core 0.84.0.

## 2.54.1-26.2

- Requires Vystorm Core again (the no-Core Lite mode was removed).

## 2.54.0-26.2 — 2026-12-06

- Sneak and right-click with an empty hand to spend XP on a hive, dispenser, enchanting table or spawner.
- Hive bees can defend against nearby monsters. Planter dispensers sow wheat, then carrots, potatoes and beetroot at the second tier.
- Extra bookshelves can raise the third enchanting offer to level 50 or 100. Server owners can set a separate limit for each enchantment.
- Upgraded spawners show their spawn timer. With pickup permission, players can mine a top-tier spawner without Silk Touch and place it again with its mob and settings.

## 2.53.0-26.2 — released with 2.54.0-26.2 (2026-12-06)

- Tower loot that does not fit stays at the kill site. Towers wait for room and notify their owner once. City access checks town membership.
- Moving machines preserves more of their setup. Returning owners can review tower sharing and warp pad invitations. Sneak to discard an empty furnace’s ownership or deliberately mine an upgraded ice booster or campfire without Silk Touch.
- Furnace owners can transfer a smelter to a nearby player and collect its whole XP points. Ordinary furnaces no longer increase the upgraded-furnace count.
- Blueprints survive restarts and are saved per machine type. A purchase beyond your XP balance shows the affordable part before spending.
- Harvesters try adjacent containers and leave crops standing when their drops cannot fit. Warp pads show one-way trips and allow a retry after a failed teleport.
- Sneak when designating an overflow chest to accept unmatched items. Sneak on a vacuum plate to collect leftovers in your inventory. Freshly thrown and reserved items stay on the ground.
- Dashboard alerts include the world and machine type. Players can hide tower markers, and admins can adjust tower, harvester and XP collector sounds. Tutorial visibility updates on reload.
- A syntax error in the startup configuration suspends gameplay. Stored tower and combo ranks survive a lower configured cap.
- Right-click an anvil or brewing stand for ordinary use. Sneak-right-click with an empty hand for upgrades.
- Blocks & Upgrades shows enabled guides, including anvils, plus My Machines, sorter slot and item locks, and chest priorities. You can set an overflow chest from the menu.
- Page through your combos, nearby towers and tower owners’ lists. Admins can complete offline owner names. Use `/vblocks` as another name for `/bi`.
- Tower sharing lets you pick online players and existing offline members. Tower removal and group deletion now ask first. Machine details return to the page or group you opened them from.

- BlockIntegrations now starts even when Vystorm Core is missing or older than 0.65.0. In Lite mode, jump on a slime block above a redstone block to launch in the direction you are looking. A flat 3×3 slime pad also works with redstone under its centre. Install Core 0.65.0 or newer and restart to use the other machines, upgrades, commands and menus.

## 2.52.2-26.2 — released with 2.54.0-26.2 (2026-12-06)

- The XP burner now prices all 26.3 items, including seeds. One cycle works on one stack. At default speed, 64 cobblestone finish in two seconds and a diamond block takes twelve. The menu shows progress and XP per minute. Unfinished work survives restarts.
- Upgrade the XP store and the input inventory separately. Input starts at nine slots and can grow to 54. Speed shortens cycles and Throughput raises the work per cycle. Existing Parallel levels carry over.
- Set price overrides in `xp-burner.values`. A value of zero refuses insertion by players and hoppers. Previously inserted items can still be removed.

- Sneak-right-click the XP burner's grindstone with an empty hand to open its menu. “Take 1 level” and “Take all” are always visible. If the burner has less than one XP point, it tells you how much it has stored. The owner and admins can withdraw whole points, and the burner keeps the fraction for later.

## 2.52.1-26.2 — 2026-11-29

- Building guide (`/bi menu`): the build pictures can now show the **real block textures** (copper, diamond, magma, nether bricks, end stone bricks and so on) instead of flat colours, still built up step by step on the same map picture. No Minecraft files come with the plugin. The textures are read from `plugins/BlockIntegrations/textures.zip` (your own copy of a client jar's block textures, models and blockstates), or from Vystorm Snapshot's texture zip when Snapshot is installed on the same server (no second opt-in needed), or the plugin downloads them from Mojang once you set both `guide.vanilla-textures.download` and `guide.vanilla-textures.accept-download` to `true` (accepting the Minecraft EULA; the same flow as Vystorm Snapshot: the client jar is checked against Mojang's SHA-1, only the block files are kept, the jar is deleted again). Without textures the pictures stay exactly as before. `guide.textures: false` keeps the flat colours.
- Each picture is drawn once per texture set, off the main thread, and kept in `cache/guide-pictures/`. Heads, skulls, chests and the thin chains and lightning rods keep their flat colour (the game draws them without block textures). The legend beside the picture is unchanged (colour swatch, the block as drawn by the player's game, count).
- The tutorial pages in the Vystorm Core menu keep the flat pictures.
- With Vystorm Core 0.74.0 or newer and Vystorm Protect, admins can allow or deny BlockIntegrations features per area under **Plugins** in Protect's menu. The flags cover combo placement and upgrades, machine operation, tower construction and attacks, traps, workstation and furnace bonuses, anvil rules and grenades. Without this integration, all features follow their existing settings.

## 2.52.0-26.2 — released with 2.52.1-26.2 (2026-11-29)

- Building guide (`/bi menu`): every build picture now has a **legend on its left**. One row per block of the build: a colour swatch in exactly the colour the picture draws that block, the block itself as an icon drawn by the player's own game, and how many you need, for example "2× Diamond Block". Block names come from the game in the player's language; blocks where the exact type or state matters get their own names ("Any full copper block", "Cauldron with lava", "Respawn Anchor (uncharged)", "Any chain", "Any container", "Any button", the optional slime field of the launcher). Numbered tower pictures say which number the rows belong to.
- So that no two blocks of one build share a colour, a few blocks are drawn in new colours: the chain lift's chest, the zombie tower's crafting table, the recruit tower's stone, the cannon tower's blast furnace, the flame tower's magma block and wither skull, the heal block's honey and the traps' button.
- The tutorial pages (`/vmenu` → Tutorials → BlockIntegrations) show copies of the pictures with a small key drawn in on the left (colour swatch and short English name per block), because a tutorial page has room for a picture and text only.
- The text guide without the resource pack (dialogs, chat, Spigot, Paper 1.20.6) lists the blocks of every combo, tower and trap with their counts.
- Experimental: `guide.picture-style: displays` shows the selected build as small real blocks in front of the picture area instead of the flat picture (only for the viewer, removed when the screen closes). Default `map` (the flat picture). Still requires Vystorm Core 0.65.0 or newer.

## 2.51.1-26.2 — released with 2.52.1-26.2 (2026-11-29)

- Fixed: the **Use anvil** button in the anvil menu did nothing on a chipped or damaged anvil, so once an anvil chipped through use (or was placed or fell as a chipped or damaged one) players could not use it at all while BlockIntegrations was running. Chipped and damaged anvils now open the normal anvil screen like a fresh one; owner, upgrades, cheaper repairs, higher enchantment caps and the no-wear upgrade apply to them as before.

## 2.51.0-26.2 — released with 2.52.1-26.2 (2026-11-29)

- Five new machines, built like the other block combos (sneak + right-click the top block with an empty hand for the menu, upgrades with XP, owner, dashboard, building guide with picture, web page).
- **Chunk loader**: a respawn anchor on crying obsidian. It burns XP to keep its own chunk, or with the Range upgrade a 3×3 or 5×5 square of chunks around it, loaded. Put items into its fuel slots through the menu or a hopper pointing into the anchor: each is worth exactly the XP the XP burner gives for it (same table, same refusals). The owner can also put XP from his own bar in (**Put 1 level in**, **Put all my XP in**); nothing comes back out, and breaking the anchor drops the items and the stored XP as orbs. It keeps working while the owner is offline and comes back after a restart (the chunks are loaded again a few per tick, not all at once).
- Use: `chunk-loader.xp-per-chunk-minute` (0.1) per held chunk and minute, so one coal (0.1 XP) holds one chunk for one minute and a 3×3 square needs 9 coal a minute. The **Efficiency** upgrade lowers the use by 4 % per level, down to 60 %; **Capacity** raises the XP store (100 points, +100 per level). The menu shows how long the XP lasts at the chosen range, the XP store, the chunks it holds and the fuel slots; **Range** cycles through the squares you unlocked, **Switch off** saves XP. Out of XP, the loader lets its chunks go; a watched loader shows "Fuel" in your dashboard and alerts you.
- The anchor of a chunk loader can never be charged: glowstone clicks and dispensers are refused in every dimension, and an anchor that still holds charges does not become a loader, so a loader cannot explode.
- What a held chunk does (checked on Purpur 26.3 and Paper 1.20.6): blocks, hoppers, furnaces and entities keep ticking. Natural mob spawning and spawners only run near a real player. Crops grow by random ticks in held chunks on 26.x; on Paper 1.20.6 random ticks need a player within 128 blocks, so crops do not grow there without one.
- **Player mode** of the chunk loader: an expensive one-time unlock (3000 XP, the "Player mode" upgrade). Switched on in the menu, the loader spawns hostile mobs at dark places in the chunks it holds as if a player stood there, up to 3 per chunk and 24 per loader, never within 24 blocks of a real player, inside a mega torch or in a protected spawn or safe area. It uses 10 times the XP (not while the world is on peaceful or the server has monsters switched off; then it spawns nothing). The plugin spawns these mobs itself through the server with spawn reason NATURAL (Paper; CUSTOM on Spigot); they do not despawn while the mode runs and get the normal despawn rules back when it ends. It does not make crops grow on 1.20.6 and does not run spawners. One loader in player mode per player, ten on the server.
- Limits: 2 chunk loaders per player, 200 chunks held by all loaders on the server (a loader over the limit holds what fits, its own chunk first), largest range 5×5. Chunks inside a protected spawn or safe area the loader does not stand in, and chunks where the owner may not build (asked when the owner sets the range), are left out.
- **XP burner**: a grindstone on a lapis block. Put items in through its menu (**Input**) or a hopper pointing into the grindstone; it burns them one after another into XP points stored in the block, and the owner takes 1 level or everything in the menu as at the XP collector. The values in `xp-burner.values` are deliberately small for bulk blocks and crops (cobblestone 0.02 points, so a stack gives about one point) and stay below what vanilla gives for smelting the same thing; coal and charcoal 0.1, ores, ingots and gems more, blocks of them nine times, enchanted items a little extra. Items that are not in the table, and shulker boxes or bundles with something inside, are refused. Upgrades: **Parallel** (items per cycle), **Speed** (shorter cycle) and **Capacity**; a full store pauses the burner. A normal right-click still opens the grindstone. Breaking it drops the items and spills the XP. A burner next to a chunk loader does not feed it.
- **Mega torch**: a cauldron filled with lava on two stacked diamond blocks. No hostile mob spawns naturally within 32 blocks around it and 32 blocks up and down (Range upgrade: +4 per level up to 64). It works only while the cauldron holds lava and both diamond blocks are there: emptied, filled with water or powder snow, or with a diamond block broken, it stops at once and keeps its owner and upgrades until lava is back. Pouring lava into a cauldron on two diamond blocks builds it. Only the owner, an admin or a player who may build there can change the lava. Spawners, raids, patrols, trial spawners, spawn eggs, commands, breeding, bosses and other plugins' spawns are not touched, nor are animals (switch `mega-torch.block-animals`). The check is one chunk-indexed lookup per spawn, on Paper already before the mob is created. Sneak + right-click the cauldron with an empty hand to see its radius. It needs no fuel unless `mega-torch.needs-fuel` is switched on (then it burns XP like the loader, `mega-torch.xp-per-minute`). 3 per player.
- **Chain lift (items)**: a column of chains standing on a barrel (up to 64 chains), with a chest, barrel, hopper or other container directly above the top chain. Items in the barrel (put in by hand or by a hopper) travel up the chains into that container, 8 per trip at first, a trip every second, 2 ticks per chain of climbing; no item entities fly around, small particles climb the chain. Only as many items as fit at the top leave the barrel, the rest waits. Breaking a chain or the barrel sends the items on their way back into the barrel (or drops them at the barrel when it is full or gone); a chunk that unloads does the same. Upgrades: **Items per trip** (+8 per level, up to 64) and **Speed**. Containers in a protected area the lift does not stand in, in another city or where the city plugin denies the owner are not used. 10 per player. It is not the float lift for players and is named differently everywhere.
- **Float lift with a chain**: the float lift for players (white terracotta, copper block, redstone block) also accepts a chain (iron or copper, any stage) instead of the copper block (`float-launcher.chain-variant`, on). Same lift, same upgrades.
- **Mob gripper**: a lightning rod on a lodestone. Once a second it gives the hostile mobs within 12 blocks (Range up to 24) a gentle push toward itself (Strength upgrade), for example into the killing spot of a farm; no teleport, and the upward push is capped so mobs are not lifted through floors. Never players, villagers, wandering traders, pets, named mobs, bosses, mobs in a vehicle or on a lead, and never mobs in a protected area it does not stand in; animals only with `mob-gripper.pull-animals`. It works only while a player is within 64 blocks (`mob-gripper.player-distance`, 0 = always). 2 per player. The lightning rod keeps its vanilla job.
- Hoppers feed the fuel and input slots only when they point into the block (from above or a side) and stand in the same city and not in a protected area the machine does not stand in, as with the harvester's hoppers. The slots can be opened by the owner, players the owner shares all warp pads with, and admins.
- New switches in `/vadmin features`: `chunk-loader.enabled`, `chunk-loader.player-mode.enabled`, `xp-burner.enabled`, `mega-torch.enabled`, `item-lift.enabled`, `mob-gripper.enabled`. New config sections `chunk-loader`, `xp-burner`, `mega-torch`, `item-lift` and `mob-gripper` (the last two in the config editor only) (all in the config editor and a new "Fuel machines" settings page except the value table and the mob list). The new data file `fuel-machines.json` holds fuel items, inputs and stored XP; an older version does not read it. `/bi status` shows the held chunks, torches and blocked spawns. All seven languages, five new tutorial pages and guide pictures (the respawn anchor is drawn purple and the lava cauldron orange, so the pictures read). Still requires Vystorm Core 0.65.0 or newer.

## 2.50.0-26.2 — released with 2.52.1-26.2 (2026-11-29)

- New: throwable grenades. Craft one TNT in the middle of the crafting grid with eight of the same item around it and you get one grenade. Throw them with right-click like a snowball (same arc, same sound, same range); dispensers shoot them too. A grenade hurts and pushes nobody and only changes the ground where it lands. Grenades stack to 16 and are recognised by their item data, never by their name.
- **Fill grenades** (8 dirt, sand, stone, deepslate or grass blocks around the TNT): each pours 32 blocks of its material like loose earth within 4 blocks of where it lands. A hole is filled first, up to its rim; on flat ground the ground rises as a low mound with steps of one block; thrown at the foot of a slope the material leans against it and raises the foot. A grenade that hits a wall pours in front of the wall. Every block rests on solid ground, so sand never falls and nothing floats. The pile never rises more than 3 blocks above the ground around it, only fills air, water and replaceable plants (grass, flowers, snow layers), never goes under a roof it did not land under and never into a cave below, and leaves the cells where players or animals stand free. The grass grenade pours dirt with a grass block on top of every column. Blocks that find no room are given back at the landing point, but never more than the 8 blocks the grenade was made of: the unplaced share of those 8 (16 of 32 unplaced gives 4 back, nothing placed gives all 8). One fill grenade from 8 blocks places up to 32 on purpose; lower `grenades.fill.blocks` for less.
- **Dig grenade** (8 flint): takes up to 32 blocks of natural ground within 4 blocks, always the highest first, so a knoll is flattened toward the ground around it; on flat ground it digs one shallow layer, on a slope it cuts terraces without cliffs. It never digs more than one block below the surrounding ground, never takes built blocks, containers, machines, bedrock or liquids, leaves blocks beside water or lava alone and leaves ores in place unless `grenades.dig.ores` is on. The blocks drop at the landing point as normal drops (grass gives dirt, stone gives cobblestone). Which blocks count as natural ground is the list `grenades.dig.materials`.
- **Growth grenade** (8 bone meal): one bone-meal step for every crop and sapling within 5 blocks (nearest first), bone meal on up to 3 grass blocks at least 4 blocks apart, so grass and flowers grow around them as with vanilla bone meal, and bare dirt next to grass turns to grass by chance. 24 of these in total per grenade.
- **Seed grenades** (8 wheat seeds, carrots, potatoes or beetroot seeds): plant that crop on up to 16 empty farmland blocks within 5 blocks, nearest first.
- **Light grenade** (8 torches): puts up to 8 torches on dark floor spots within 8 blocks (block light below 8), spread out so they light the area instead of standing in a cluster. Torches that find no spot drop at the landing point (never more than the 8 it was made of).
- Protection: every block a grenade changes passes the same build check the plugin's machines use, with the thrower as the player, so claims and region plugins decide as for a block the thrower places by hand. Grenades never change anything inside a Vystorm Core region of kind spawn or safe whose `build` flag is denied. A grenade from a dispenser (or from a thrower who went offline before it landed) only works where no Core region denies building. Refused fill blocks and torches are given back at the landing point within the same limit.
- With the Vystorm resource pack each grenade has its own small item model (a little block of its material with a TNT band and a fuse or a plant on top), also while it flies. The models only refer to Minecraft's own textures; no picture is shipped. Without the pack, on Paper 1.20.6 or with `grenades.pack-models: false`, grenades look like snowballs with a coloured name and work the same. The pack part needs clients from 1.21.4 on; it adds the file `assets/minecraft/items/snowball.json` to Core's pack (a plain snowball still looks like a snowball).
- The recipes are added to the recipe book of every player who may craft grenades when they join. Grenades cannot be used as snowballs in other recipes. Landed grenades are handled at most 4 per tick (`grenades.max-per-tick`).
- New switches in `/vadmin features`: `grenades.enabled` and one per kind (`grenades.fill.enabled`, `grenades.dig.enabled`, `grenades.growth.enabled`, `grenades.seeds.enabled`, `grenades.light.enabled`). Off: the grenades of that kind cannot be crafted, thrown or dispensed; grenades in inventories stay and work again when switched back on.
- New permissions: `blockintegrations.grenade.use` (throw) and `blockintegrations.grenade.craft` (craft), both for everyone by default.
- New config keys under `grenades:` with the numbers above: `max-per-tick`, `pack-models`, and per kind `yield` (grenades per craft, 1), `blocks`/`applications`/`plants`/`torches` (what one grenade does), `radius`, `fill.max-rise`, `fill.drop-leftovers`, `dig.ores`, `dig.materials`, `growth.grass-spots`, `growth.dirt-to-grass-chance`, `light.light-below`, `light.spacing`, `light.drop-leftovers`. All seven languages. Still requires Vystorm Core 0.65.0 or newer.

## 2.49.0-26.2 — released with 2.52.1-26.2 (2026-11-29)

- The harvester has its own storage. What it harvests goes into a chest (or barrel, hopper or other container) touching the composter or the hay bale first, as before, and then into the harvester's own inventory of 27 slots. Only what fits in neither drops on top. A harvester without any chest now works on its own instead of dropping everything on the ground.
- Open the storage with a plain right-click on the composter with an empty hand, or with the new **Storage** button at the top of the harvester's menu (sneak + right-click the composter with an empty hand). The menu and the machine dashboard show how many slots are in use. Right-clicking the composter with an item still composts it, a full composter still gives its bone meal, and sneak + right-click with an item in hand stays vanilla.
- The storage can be opened by the harvester's owner, by players the owner shares all warp pads with (`/bi warppads share NAME` or Core's player menu) and by admins. Everyone looking at it sees the same slots at the same time, so nothing can be taken twice. Breaking the composter, or the composter being blown up or pushed away, closes the storage for everyone and drops its contents at the composter. The contents are saved in the new file `harvester-storage.json` (written within two seconds of a change and on server stop).
- A hopper touching the composter or the hay bale (beside them, or below the hay bale) takes items out of the storage at normal hopper speed, one item every 8 ticks, as from a chest. A powered hopper is locked as in vanilla. Hoppers in a protected area the harvester does not stand in, in another city, or where VystormCityClaim denies the owner containers get nothing.
- With `pause-when-full` (on by default) a harvester now waits only when the touching container and its storage are both full. The dashboard reports "Output full" only then.
- The item vacuum has an automatic mode. The owner opens the vacuum's menu (sneak + right-click the plate with an empty hand) and clicks **Automatic: turn on**. The vacuum then collects matching dropped items in its radius by itself every 5 seconds, into the same chests as a jump on the plate: only chests that already hold the same item, in the owner's chest order, never in protected areas or chests the owner may not use in a city. In automatic mode it never puts anything into a player's inventory and writes no chat lines; its menu and the dashboard show the last run. Jumping on the plate works as before.
- Each vacuum starts in manual mode. A player can run up to 5 automatic vacuums (admins are not limited). Automatic vacuums run whenever their chunk is loaded; the owner does not need to be online. They are spread over the interval, look for chests only when items lie around, and stop for the tick when their shared time budget (2 ms per tick) is used up. `/bi status` shows their runs, moved items, waits and time per run, and how many items hoppers took out of harvester storages.
- A machine blueprint of a vacuum also copies its automatic mode (within the same limit). The harvester storage is never copied.
- New config keys: `combos.harvester.storage-slots` (27; 0 = no storage as before, otherwise 9 to 54; a lower value never deletes items), `vacuum.automatic.enabled` (new switch in `/vadmin features`), `vacuum.automatic.interval-ticks` (100, at least 20), `vacuum.automatic.max-per-player` (5, 0 = no limit), `vacuum.automatic.player-distance` (0 = whenever the chunk is loaded) and `vacuum.automatic.max-millis-per-tick` (2.0). The guide screen, the tutorial pages of the harvester and the vacuum and the web building guide describe both. All seven languages.
- Going back to 2.48.0 is safe: it does not read `harvester-storage.json`, so the stored items come back with 2.49.0; vacuums are simply manual again. Still requires Vystorm Core 0.65.0 or newer.

## 2.48.0-26.2 — 2026-11-28

- The building guide itself now shows the build pictures. `/bi menu` and the "Blocks & Upgrades" entry in `/vmenu` → Building open a guide screen: tabs for block combos, attack towers, traps and furnaces & workstations, the builds of the tab as a list on the left, and on the right the chosen build as an animated picture beside its text, its blocks and the upgrade costs of this server. Every combo, the tower parts, all seven towers and all four traps have a picture; furnaces and workstations are text only. Long pages scroll with the mouse wheel or the Up and Down buttons.
- The pictures are the same ones the tutorial pages got in 2.47.0 (drawn from the plugin's own build data in plain map colours, no game textures). Before, they were only in `/vmenu` → Tutorials → BlockIntegrations, and the guide you open with `/bi menu` was text only.
- The guide screen needs the Vystorm resource pack, as every Vystorm screen. Where no screen can open (pack declined or not loaded, screens switched off by the server, spectator mode, Spigot, Paper 1.20.6) you get the dialog guide of earlier versions. It now has one line that says where the pictures are and a **Tutorial with pictures** button that opens Core's tutorial for BlockIntegrations. With classic menus chosen in `/screen settings` the screen opens without the picture and says so in its place.
- **More options** in the screen opens that dialog with the chest order, the web page, the server settings (admins) and the old text pages, and leads back to the picture guide. The guide shows only what you may build and what is switched on: the part permissions (`blockintegrations.combos`, `.towers`, `.traps`, `.furnaces`, `.workstations`) and the feature switches (each combo, towers, traps, furnaces, brewing stands and campfires, `blocks.enabled`) decide which entries and tabs appear.
- The "Building guide" tab of the web page now names where the animated pictures are in game.
- No new config keys or permissions. All seven languages. Still requires Vystorm Core 0.65.0 or newer; the guide screen uses only Core's public screen API, which every supported Core has.

## 2.47.0-26.2 — 2026-11-27

- Your personal chest order for the sorter and the vacuum now has a menu, so you no longer have to type `/bi chestpriority add` while looking at a chest. Open it with the **Chest order** button in `/bi menu` or in the menu of your sorter or vacuum (sneak + right-click the top function block). It lists your preferred chests in the order they are filled and the overflow chest, with **Remove** for the chosen chest and **Clear all**; both ask first.
- **Add a chest** closes the menu; point at a chest and left-click it. Only chests the sorter can fill are outlined green (trapped chests when `include-trapped-chests` allows them). You come back to the list with the result. This needs Vystorm Core 0.71.0 or newer. With an older Core the button adds the chest you are looking at (within 6 blocks), as the command does, or tells you to look at a chest and click again.
- The menu works as a Vystorm Screen and as a chest menu (Spigot, Paper 1.20.6, screens switched off). In the chest, click a chest to remove it.
- `/bi chestpriority add|overflow|remove|list|clear` keeps working as before; setting the overflow chest stays a command. The menu and the command use the same stored order, the same 8-chest limit, the same permission (`blockintegrations.use`) and the same switch (`sort-locks.enabled`). No new config keys. Still requires Vystorm Core 0.65.0 or newer.
- The tutorials show how each build is put together as a picture instead of only as text. In `/vmenu` → Tutorials → BlockIntegrations, the pages for the sorter, vacuum, launcher and slime field, booster, float lift and heal block, harvester, warp pad, XP collector, the four tower pages and both trap pages play a small animation next to the text: the build appears layer by layer, slightly pulled apart so the block in the middle is visible, then closes. Towers on a shared page are numbered as in the text.
- The pictures are drawn by the plugin's own code from the same block lists it uses to detect the builds, in plain map colours (no game textures), so they always match. They need the Vystorm resource pack and fixed screens, as the pictures in other Vystorm tutorials; without the pack the pages show their text as before. About 80 KB in the jar.
- New tutorial pages for the harvester, the warp pad and the XP collector (they were missing), and the first page now says nine block combos instead of six. All seven languages; the tutorial now also exists in Simplified Chinese (Chinese players got the English one before). French and Italian tutorial lines that translated "chest" as the body part now say chest (coffre, cassa).
- Sneak + right-click with an item in your hand works as in vanilla again: a hopper (or any other block) is placed against a furnace, brewing stand, campfire, anvil, combo block, tower head or trap button instead of opening the BlockIntegrations menu, and buckets, flint and steel, bone meal, spawn eggs and other items do what they normally do. The upgrade and settings menus open with sneak + right-click and an empty hand; plain right-clicks (anvil, brewing stand, trap button) are unchanged.
- Still requires Vystorm Core 0.65.0 or newer. Tutorial pictures exist since Core 0.59.0, so every supported Core shows them.

## 2.46.0-26.2 — 2026-11-24

- Warp pads reach much farther: 1500 blocks at level 0 and 10,000 blocks at level 10 (850 more per Distance level). Before, a pad reached 256 blocks and 1536 at level 10. The XP costs of the Distance levels stay the same.
- Servers that kept the old default distances get the new ones at the first start: `combos.warp-pad.base-distance: 256` becomes 1500 and `distance-per-level: 128` becomes 850. A value you changed yourself stays. The old file is kept as `config.yml.before-2.46.0`, the console says what changed, and the update runs only once (noted in `config-updates.txt`), so you can set the old values back.
- Public warp pads: the owner opens the pad's menu (sneak + right-click the lodestone) and clicks *Make public*. After a confirm page every player who may use warp pads can travel there from a pad within reach. The travel menu shows such pads as "[Public] name" with the owner's name, nearest first like the others, twelve per page with Next and Previous. How far you can travel still depends on the Distance level of the pad you stand on; the cooldown is the same as before.
- Only the owner or an admin can rename, upgrade or break a public pad or make it private again. Warp pads with an owner are now upgraded by the owner or an admin only.
- New settings: `combos.warp-pad.public.enabled` (switch in `/vadmin features`; off means no pad can be made public and public pads count as private, the setting is kept) and `combos.warp-pad.public.max-per-player` (3, `-1` = no limit, admins exempt).
- Share by click: the pad's menu has a *Share* page with the players online and everybody who already has access (offline players by name). Each player has two buttons: **this pad** lets them travel to this one pad only, **all pads** is the same as `/bi warppads share`. `/bi warppads share` and the entry in Core's player menu work as before. `/bi warppads` also names public pads and the players of single pads.
- New placeholder `warp_pads_public`: public warp pads on the server.
- A warp pad that is broken and placed again starts private and without single pad shares, the same way its name is not carried along.
- `combos.json` keeps the public flag and the players of single pads in two new keys. Older versions ignore them, so going back to 2.45.0 works, but public pads and single pad shares are lost on the next save there.
- Harvesters, XP collectors, vacuums and sorters leave protected areas alone. A protected area is a spawn or safe area where building is denied, such as the areas of Vystorm Protect. A harvester outside such an area no longer harvests the crops inside it, an XP collector leaves the orbs inside, a vacuum leaves the dropped items inside, and sorters and vacuums do not put items into chests inside. A machine that staff placed inside the area keeps working there. Traps and towers already stayed out of these areas.
- Still requires Vystorm Core 0.65.0 or newer.

## 2.45.0-26.2 — 2026-11-22

- New ranking `blocks:machines`: the players who own the most machines, counting block combos, attack towers and upgraded furnaces as the machine dashboard lists them. Vystorm Boards shows it on a board with `{type: top, source: "blocks:machines", rows: 10}`, and the same values are placeholders, for example `%vystorm_blocks_top_machines_1_name%` and `%vystorm_blocks_rank_machines%`. It is counted from the machines the plugin already stores, so offline owners are listed from the first start. Only names and numbers are shown, never positions.
- The plugin stores machine owners by UUID only, so it looks up an owner's name once, a few per second, when the ranking first lists that owner; until then the first eight characters of the UUID show, as in the tower and furnace messages. Owners who join are known at once. Nothing new is saved.
- Towers count while `towers.enabled` is on, upgraded furnaces while `furnaces.enabled` is on.
- Showing the ranking on a board needs Vystorm Core 0.67.0 or newer and Vystorm Boards 1.21.0 or newer. The plugin itself still runs with Vystorm Core 0.65.0 or newer; with an older Core it offers no ranking and everything else works as before.
- New switch `rankings.enabled`, on by default and listed in `/vadmin features` as "Rankings" in seven languages. Off, or with `blocks.enabled` off, the ranking is not offered; the change applies on `/bi reload` without a restart.

## 2.44.2-26.2 — 2026-11-20

- Fixed: `/bi status` ended with "Sorter/vacuum/launcher/booster/float lift/heal block/furnaces active" even when some of them were switched off. The status now has a second line that names every switched-off feature ("Switched off: Sorter, Towers") or says that every feature is switched on.
- A language file already on your server keeps its own `status.line`, so the old fixed list can still show there above the new line.

## 2.44.1-26.2 — 2026-11-20

- Fixed: a `config.yml` with a YAML mistake no longer resets the settings on `/bi reload`, and the settings menu no longer saves over it. The file is left as it is, the console and the reload answer name the line and column of the mistake, and the last working settings stay active (at start: the default settings).
- `/vadmin features` names every switch of the plugin in seven languages ("Heal block", "Warp pads", "Tower effects") instead of the key path ("Combos › Heal"). Switches that had a name in `/vadmin config` had lost it there as well; they show a name again.
- A feature that needs another switch now names it in full: "This needs “BlockIntegrations” (blocks.enabled), which is switched off on this server." Before, the message only gave the key. A language file already on your server keeps its own text.
- `combos.enabled` is called "Combo upgrades" everywhere, and its description says what it has switched since 2.44.0: only the XP upgrade menus of the block combos, while the heal block, harvester, warp pads and XP collector have their own switches. Before, it read "Combo upgrades enabled: upgrade menus and heal block".
- README: the supported servers are written as tested: Paper and Purpur 26.2, Paper 1.20.6 and Spigot 26.2.

## 2.44.0-26.2 — 2026-11-18

- Requires Vystorm Core 0.65.0 or newer. Update Core before you update this plugin.
- Every feature can now be switched on and off in `config.yml`. All switches are on by default, so a server that updates keeps working as before; the new keys are added to your existing `config.yml` with their comments. Each switch is listed in Core's `/vadmin features` with a one-line description in seven languages and applies at once, without a restart (only `tutorial.enabled` needs one).
  - The whole plugin: `blocks.enabled`. Off: no combo, tower, trap, furnace, workstation or anvil reacts; `/bi status` and `/bi reload` still work.
  - Combos, each on its own: `sorter.enabled`, `sort-locks.enabled` (off: locks and chest order stay saved but are not applied), `vacuum.enabled`, `launcher.enabled`, `booster.enabled`, `float-launcher.enabled`, `combos.heal.enabled`, `combos.harvester.enabled`.
  - `combos.enabled` now switches only the combo upgrades (menus and the effect of bought levels; levels stay saved). Before, it also switched off the heal block, the harvester, warp pads and the XP collector. A config from 2.43.0 or older with `combos.enabled: false` gets those four switched off once when the server starts, so nothing that was off turns on.
  - Around the machines: `dashboard.enabled`, `menu.enabled` (the overview menu), `web.enabled` (the web page), `tutorial.enabled` (needs a restart).
  - Keys that already existed keep their names and are now listed as switches too: `combos.warp-pad.enabled`, `combos.xp-collector.enabled`, `towers.visual-effects`, `workstations.brewing-stands`, `workstations.campfires`, `client.tower-markers`, `client.portable-tooltips`. `include-trapped-chests` is a sorter option and no longer shows as a feature row.
- A switched-off feature answers one shared message, "This feature is switched off on this server.", its subcommands are hidden from help and tab completion and its menu entries disappear. A feature that needs another switch names it.
- Tab completion and help follow a switch at once, without registering the command again.
- New keys are now added to an existing `config.yml` by Vystorm Core with their comments (before, the plugin added the values without comments).
- Placeholders: the plugin registers its values with Vystorm Core under the namespace `blocks`: combos, warp pads (owned, limit, shared), towers and furnaces of the player, and the totals on the server. Examples: `%vystorm_blocks_towers_owned%` (the player's attack towers) and `{blocks:combos_total}` (all combos on the server). `/vadmin placeholders blocks` lists them. A value of a switched-off feature is empty.
- Fixed: the brewing stand and anvil menus recognise their own menu through Core's `menuHolder`, without asking the inventory holder of other plugins' inventories.
- README: seven languages instead of three.

## 2.43.0-26.2 — 2026-11-17

- Requires Vystorm Core 0.64.0 or newer. Update Core before you update this plugin.
- The order in which Vystorm plugins react to the same event is now set in one place, Vystorm Core (`event-order` in Core's `config.yml`). The protection of towers (explosions, pistons, liquids and breaking by other players) now denies before other plugins act.
- License: GPL-3.0 from this version. Earlier versions stay under the MIT License.

## 2.42.0-26.2 — 2026-11-16

- `/bi status` (admins) now also shows how many upgraded furnaces the server has, in all seven languages.

## 2.41.2-26.2 — 2026-11-14

- Performance: the block-physics check for sorter and vacuum plates (block physics fires constantly) now returns at once for every other block, and the ice booster checks the block under the player before the permission.

## 2.41.1-26.2 — 2026-11-14

- Fixed: On Spigot, `/blockintegrations combos`, `traps`, `towers`, `furnaces` and `workstations` failed with an internal error instead of showing their guide. They now work on Spigot too.

## 2.41.0-26.2 — 2026-11-12

- Machine blueprints: in a furnace or combo menu, **Save as blueprint** remembers its upgrade levels (and a harvester's profile). On another machine of the same type, **Apply blueprint** buys the missing upgrades one by one at the normal price and shows the total first; nothing is ever lowered. Setting `machine-blueprints.enabled`, also in the first-run setup.

## 2.40.0-26.2 — 2026-11-11

- Machine groups: in `/bi dashboard` → Groups, put machines that belong together (a farm, a smeltery, the base defence) into named groups – up to 8 groups of 32 machines. A group shows all its machines with a state summary ("3× Ready, 1× No fuel"), pauses and resumes all its harvesters from anywhere (each gets its previous harvest profile back) and switches alerts for all members at once. Add machines from their detail page.

## 2.39.0-26.2 — 2026-11-10

- First-run setup: when the plugin is installed for the first time, admins answer a few questions or take the recommended settings, with a preview before anything is saved (needs Vystorm Core 0.54.0 or newer).
- All settings, including extra configuration files, appear in Core's new `/vadmin config` menu.

## 2.38.0-26.2 (2026-11-07)

Add `/bi dashboard`, a paginated live view of the current player's owned combos, towers and indexed upgraded furnaces. Category permissions and ownership are checked again on every detail action. The dashboard reads existing registries; it does not scan or load world chunks.

Furnaces show missing input, missing fuel, full output, actual cooking progress or waiting for a valid recipe/output. Harvesters report paused profiles and full adjacent output containers; towers report disabled targets/redstone controls and incomplete structures. Ready means the structure can be activated, not that an idle tower currently has a target.

Each machine detail has an explicit alert subscription. Up to 32 targets per player are stored in player PDC and survive normal restarts. Only online owners with the relevant permissions receive state-change alerts, checked every 10 seconds, with a two-minute per-target cooldown; initial observation does not send an alert. Disabling the plugin cancels polling, and offline tracking state is released. The interface uses Core's existing portable dialogs on Spigot/CraftBukkit and Paper.

## 2.37.0-26.2 (2026-11-07)

- Add genuine Spigot and CraftBukkit 26.3 support through Core 0.51.0: portable messages, menus, XP and entity helpers, plus native furnace recipes, recipe XP accounting, merged experience-orb counts and location-bound anvils. Paper keeps its existing native paths.
- Protect upgraded anvils after completed Bukkit result takes; cancelled takes and explicitly replaced or broken blocks are left alone. The Paper damage listener loads only when its event exists.
- Fix tower collection losing XP from merged orbs. Protect player-death orbs on Bukkit using persistent markers, including when XP collectors are disabled.
- Verify native furnace and orb behavior on official Spigot/CraftBukkit 26.3 and anvil opening with a connected client. Add regression tests for orb counts, furnace snapshot accounting and cancelled/completed anvil uses; retain the Paper 1.20.6 compile and linkage checks.

## 2.36.0-26.2 (2026-11-06)

- Add complete French (`fr`), Brazilian Portuguese (`pt_br`), Italian (`it`) and Russian (`ru`) language bundles. Minecraft client locales and the Core language selector choose them automatically.
- Include translated tutorials in all four languages.
- Validate packaged language keys, placeholders, formatting and tutorial coverage in server-loader tests.

## 2.35.0-26.2 (2026-11-05)

- Furnace menus show the owner's queued skill XP across all furnaces when any is pending. This read-only amount is separate from withdrawable vanilla XP; existing owner/admin menu permissions apply. Includes English, German and Simplified Chinese labels.
- Legacy furnace XP migration now persists the merged balance and an import marker before archiving the YAML source. Interrupted startup no longer loses imported XP; an archive failure no longer imports it repeatedly. Failed writes and malformed YAML leave the source available for retry. The pending state format is now schema 2; schema 1 balances upgrade automatically.

## 2.34.0-26.2 (2026-11-03)

- Runs on Paper 1.20.6 – 26.x. Java 21 bytecode throughout; requires Vystorm Core 0.48.0 for portable dialogs and compatibility helpers.
- Older servers use Core's clickable chat menus, including text input, instead of native dialogs. Anvil cost, rename and maximum-cost handling and brewing speed use the older APIs; newer servers retain native behavior through a separately compiled adapter in the same jar. Health attributes and inventory views use compatibility helpers.
- On 1.20.6 the native anvil enchantment-restriction bypass is unavailable: enchantment upgrades apply to valid vanilla results; combinations rejected by vanilla cannot be unlocked. No entire machine feature is disabled.
- Added offline `compat1206` compilation and compatibility/linkage tests against the actual 1.20.6 libraries to `check`.

## 2.33.0-26.2 (2026-11-03)

- New: persistent harvester operating profiles in the Core upgrade menu: all plants, replanted crops, melons/pumpkins, sugar cane/bamboo, or pause. Owners and admins can select a profile within the normal menu range; actions recheck ownership, permissions and the original complete machine. Filtering leaves other crops untouched and preserves existing maturity, region, replanting and cooldown rules.
- Existing harvesters default to all plants; profiles are an optional field in `combos.json`. Breaking and replacing the composter resets its profile. English, German and Simplified Chinese menus and feedback; no new commands, permissions or config keys.

## 2.32.0-26.2 (2026-11-02)

- New: personal sorter item-type locks. Hold an item and use `/bi sortlock item` to keep every item of that type in your inventory, regardless of its slot, name, enchantments or other metadata. Repeat to unlock; `/bi sortlock items` lists protected types and `/bi sortlock clearitems` clears them. Existing slot locks and their `clear` command stay independent. Preferences persist on the player; no config migration or new permission is needed. Commands and feedback are available in English, German and Simplified Chinese.

## 2.31.0-26.2 (unreleased)

- New: `/bi combos mine` (German `/bi kombos meine`, Chinese `/bi 组合 我的`) lists the block combos you built: type, coordinates and distance, nearest first in your world, then your combos in other worlds, each with a clickable location button (up to 20 lines, then "and N more"). Combos built before 2.20.0 have no builder recorded and appear once you have used them.

## 2.30.0-26.2 (unreleased)

Needs Vystorm Core 0.45.0.

- Simplified Chinese (zh_cn) translation.
- `/blockintegrations` (`/bi`, `/blockint`) now runs through Vystorm Core's command system: subcommands, help, tab completion and error messages in the player's language (`/bi tuerme liste`, `/bi truhenvorrang ueberlauf`, `/bi 传送垫 共享 Alex` work next to the English names for everyone), a clickable `/bi help` (`hilfe`, `帮助`), a "did you mean" for typos and an entry in `/vhelp`. The old German names (`menue`, `kombos`, `fallen`, `tuerme`, `oefen`, `ofen`, `werkstationen`, `warpfelder`) keep working. New localized root commands `/blockkombos` (German) and `/方块组合` (Chinese) from the language files (`commands.blockintegrations.*`); which languages are active is set server-wide in Core (`commands.localized-aliases`). All English subcommands, arguments and permissions are unchanged; an unknown second word after `towers` or `warppads` now gets Core's "unknown subcommand" hint instead of the guide or usage text. The command is no longer declared in plugin.yml.

## 2.29.0-26.2 (2026-10-30)

- **New block combo: Warp Pad** – lodestone on crying obsidian. Stand on it and sneak to open a travel menu with your other pads in the same world (nearest first, up to 24); one click teleports you on top of the chosen pad. The target chunk is loaded asynchronously, the pad must still be complete and the two blocks above it free. Owners rename pads in the upgrade menu (sneak + right-click). Share all your pads with a player through Vystorm Core's player menu (Core 0.43.0: sneak + right-click the player → *Warp pads*) or `/bi warppads share|unshare NAME`; `/bi warppads` lists your pads and guests. Upgrades: distance (256 blocks + 128 per level) and cooldown (5 s). At most 10 pads per player (admins exempt). New permission `blockintegrations.warppads` (default: everyone), settings under `combos.warp-pad`.
- **New block combo: XP Collector** – enchanting table on a lapis block. Pulls experience orbs within 6 blocks into the block every half second, up to 1500 XP points (+1500 per capacity level). The owner (or an admin) takes one level or everything in its menu; a normal right-click still opens the enchanting screen. Orbs within 3 blocks of a player and orbs in another city stay where they are. Breaking the table spills the stored XP. Upgrades: range and capacity. Settings under `combos.xp-collector`.
- Both are on by default, have their own `enabled` switch and appear in Settings → Server → Block combos and in Core's config editor. Existing `combos.json` files load unchanged; pad names, stored XP and warp access are added as new optional fields.

Fixed:

- XP collector no longer pulls a player's death drop: orbs spawned by a player's death and every orb within 8 blocks of a death place stay for 5 minutes, so the player can come back for them.
- An ownerless combo (an XP collector or warp pad built before this version, or any combo from before 2.20.0) is only taken over on sneak + right-click by a player who could build at that spot (protection plugins decide through a test placement). Otherwise it stays ownerless and only admins can take its XP.

## 2.28.0-26.2 (2026-10-29)

- Harvester now also picks ripe cocoa pods around it and replants them on the same jungle log side.
- Harvester pauses while its touching chest or barrel has no free slot, so a full chest no longer turns the farm into a pile of dropped items; the crops wait until there is room again. New switch `combos.harvester.pause-when-full` (default `true`; `false` restores the old drop-on-top behaviour).

## 2.27.1-26.2 (2026-10-28)

- Registers itself for the Vystorm Core update check (Core 0.40.2+); older Cores are unaffected.

## 2.27.0 - Harvester combo

- New block combo: **Harvester** – a composter on a hay bale. Every 10 seconds it harvests ripe wheat, carrots, potatoes, beetroot and nether wart, stem-grown melons and pumpkins and the upper segments of sugar cane and bamboo within 4 blocks (one block above to two below the composter), replants the crops with a seed from the harvest (or from its chest) and puts the yield into a chest, barrel or other container touching the composter or the hay bale; without one it drops on top. Up to 64 blocks per pass, never across a city border. Range and cooldown are upgradable like the other combos (sneak + right-click the composter). Settings under `combos.harvester`.
- Spike traps in automatic mode no longer count as the owner's kill, so they cannot run AFK loot/XP farms with player-only drops. Firing a trap by hand still credits the owner.

## 2.26.0 - Brewed potion bonuses

- Add extra-effect chance (5 x 1%), strength chance (10 x 10%, +1 level), and duration (10 x 25 seconds) upgrades.
- Use configurable quadratic XP prices, a positive extra-effect pool and one persisted roll per finished bottle; no rerolls when brewing further.
- Preserve upgrades in portable brewing stands; leave managed Items potions to their provider.

## 2.25.1 - Brewing stand menu

- Add a bottom-left brewing stand upgrade button and a center entry to the native brewing inventory.
- Reuse owned speed/fuel upgrades and XP payments; preserve shift-right-click access and normal use by other players.
- Reject stale/distant menu actions, protect menu items and close menus on disable.

## 2.25.0 - Upgradeable anvils

- Add bottom-left upgrade entry, XP efficiency, raised enchantment caps and unlimited use durability.
- Preserve owned upgrades in block drops and falling anvils; expose bilingual server settings.
- Integrate managed item previews and delivery through Core item-anvil (Core 0.40.1 / Items 0.8.1).

## 2.24.0 - Sling traps

- Add slime-core sling traps with floor/ceiling direction controlled by a single frame button, plus wall-mounted arcs.
- Expose sling power and lift in server settings and the config editor; reuse automatic/button triggering, protection and persistent cooldowns.
- Extend bilingual guides and tutorials and test direction, ambiguous buttons and protected automatic activation.

## 2.23.0 - Monster traps

- Add 3×3 obsidian-frame throw, spike and tar traps for floors, walls and ceilings.
- Button activation and automatic hostile-mob detection share a persisted 10/15 second cooldown.
- Owner settings, loaded-only checks, protected-region filtering, line of sight and cancellable effect events.
- Add bilingual guide and /blockintegrations traps (fallen).

## 2.22.0 (2026-10-25)

- Add owner-managed XP upgrades for brewing stands (speed and fuel efficiency), campfires and soul campfires (speed and bonus yield). Sneak-right-click for the Core dialog; `/bi workstations` opens the guide.
- Preserve upgrades and ownership on matching native block drops. Campfires require Silk Touch to drop their block. Reject stale purchases, out-of-range purchases and unloaded chunks; refund XP when persisting an upgrade fails.
- Give each tower a distinct shot trail and muzzle effect, including arcing cannon shots and expanding area-hit rings. Hit particles require actual health or absorption damage. Animation tasks stop on shutdown; cosmetics can be disabled with `towers.visual-effects`.
- Reuse Core XP transactions, dialogs, translations, particle budget and animation scheduling. Vanilla continues handling workstation recipes and ingredients.

## 2.21.5 (2026-10-25)

- Return permission-filtered command suggestions for completion requests with no arguments, matching completion of an empty first argument.

# Changelog

## 2.21.4 (2026-10-24)

- `towers near` lists the closest towers first and shows at most 30 entries, while the header retains the total nearby count. This bounds chat output in tower-dense bases.

## 2.21.3 (2026-10-22)

- Build against the older Paper/Adventure API and allow servers from 1.21.8; Java 25 remains required. Use Core 0.28.1 or newer. Generate the plugin descriptor version from Gradle to keep JAR and runtime versions consistent.

## 2.21.2-26.2 — 2026-10-18

- **Konfiguration im Core-Editor:** ab Vystorm Core 0.27.0 ist die ganze `config.yml` unter `/vadmin config BlockIntegrations` bearbeitbar (Recht `vystorm_core.config.blockintegrations`); 49 Werte tragen die deutschen/englischen Beschriftungen und Bereiche der Einstellungsabschnitte. Speichern lädt wie `/blockintegrations reload` neu. Ältere Cores überspringen das still. `towers.experience.player-radius` steht jetzt als Dezimalwert (`48.0`) in der Vorlage.

## 2.21.1-26.2 — 2026-10-18

- **Rechte:** alle Knoten mit deutscher Beschreibung, neuer Sammelknoten `blockintegrations.*`; `blockintegrations.admin` enthält jetzt `.use` und `.furnaces.manage-others`; `/blockintegrations` trägt `permission: blockintegrations.use`.
- **Tab-Vorschläge:** jede Ebene nach Rechten und Präfix (Groß-/Kleinschreibung egal) gefiltert, inklusive deutscher Aliase, `sortlock`/`chestpriority`, `web guide`; `towers remove` und Spielernamen nur für Admins. Test `BlockCommandsTest`.

## 2.21.0-26.2 — 2026-10-13

- **Machine diagnostics:** sneak-interaction reports the exact missing or wrong block and coordinates for incomplete registered towers/combos, using loaded chunks only and without repair; eligible players can preview bounded effect radii privately.
- **Tower controls:** owners/admins can filter eligible hostile targets, select a separate redstone-control input, and grant bounded per-player use, loot and upgrade rights. These controls and sharing apply to towers; redstone control is not extended to every combo or furnace.
- **Loot and furnace visibility:** towers can pause new attacks when their loot chest is full; furnace menus show a bounded recent activity window for accepted smelts, fuel-consuming burn events, output items and observed yield events. The output count includes multismelt and is not labeled as free bonus yield.
- **Personal routing controls:** sorters can protect selected main-inventory slots; players can prioritize personal sorter/vacuum chests. These preferences do not transfer ownership or grant access.
- **Chest protections and preview tools:** sorter/vacuum insertion checks the optional CityClaim container permission; legacy combo conversion can be previewed without applying it. Other claim providers are not automatically integrated.
- Machine configuration/schema updates preserve supported older data; personal slot and chest preferences remain per-player.

## Unreleased

- **Reichweitenvorschau:** Sneak + Rechtsklick zeigt den aktuellen Wirkungsradius von Angriffstürmen, Heilblock, Sortierer und Vakuum für vier begrenzte Partikeldurchläufe (etwa zwei Sekunden bei 20 TPS) nur dem berechtigten Betrachter.
- **Turm bei voller Lootkiste pausieren:** Standardmäßig beginnen keine neuen Angriffe, sobald alle Slots bis zum Stack-Limit belegt sind; nach dem Entnehmen von Loot geht es automatisch weiter. Bereits fliegende Geschosse können weiter Drops erzeugen, und nicht stapelbare Drops können auch vorher überlaufen.

## 2.20.5

- Die Turm-Bauanleitungen in Chat und Dialogen verwenden die Minecraft-Blocknamen in der Sprache des Spielers. Die Konsole behält lesbare englische Namen.

## 2.20.4

### Client-Mod
- **Stufen im Tooltip** tragbarer Blöcke (Client ab 0.9.0): Beim Abbauen bekommen Türme, Kombinationen und Öfen zusätzlich lesbare Zahl-Tags je Upgrade (`blockintegrations:lvl_damage` …); der Tooltip zeigt sie über Platzhalter (`ClientElement.data`) in der Sprache des Betrachters, z. B. „Schaden: 3“. Nicht vorhandene Upgrades blendet der Client aus; Start-Türme ohne Upgrades behalten die zwei Zeilen. Ältere Clients bekommen die bisherige Regel. Maßgeblich beim Setzen bleibt die binäre Nutzlast.
- **Toast „Lootkiste voll“ mit Aktion** „[Y] Beute öffnen“: dieselben Prüfungen wie der Chat-Knopf (Turm vollständig, Besitzer/Admin, Entfernung). Ohne Aktion-Unterstützung der bisherige Toast, bei ausgeblendeter UI (`ClientUi.visible`) gar keiner – die Chat-Meldung mit Knopf kommt immer.
- Marker werden beim Abschalten über `ClientUi.clear(player, "tower/")` entfernt.
- Tests über Cores öffentliche Test-API (`ClientUiTesting`) statt über Core-Interna.

## 2.20.3

### Client-Mod
- **Turm-Markierungen** (Core `web-client-ui`): Spieler mit Vystorm-Client sehen über ihren eigenen Türmen in der aktuellen Welt eine Wegmarke (nächste 16, bis 512 Blöcke, Typfarbe und Kopf-Symbol, abhebbare XP im Text). Neu gebaut, versetzt, aufgewertet oder abgebaut → spätestens nach einer Sekunde aktualisiert (gebündelt, nur der Text per PATCH), sonst alle fünf Sekunden abgeglichen; Weltwechsel und Abmelden räumen auf. Abschaltbar mit `client.tower-markers`.
- **Toast „Turm-Lootkiste voll“** zusätzlich zur Chat-Meldung (die ihre Knöpfe behält); nicht bei ausgeblendeter UI (H).
- **Tooltips für tragbare Blöcke**: Türme, Kombinationen und aufgewertete Öfen bekommen beim Abbauen zusätzlich das String-Tag `blockintegrations:portable_kind` (`tower:archer` …); Spieler mit Mod sehen dazu zwei Zeilen in ihrer eigenen Sprache (was es ist, was beim Setzen übernommen wird) – die Lore bleibt in der Sprache dessen, der den Block abgebaut hat. 16 Regeln je Spieler, gesendet beim Handshake. Abschaltbar mit `client.portable-tooltips`. Ältere tragbare Items ohne Tag zeigen nur die Lore.
- Ohne Mod oder mit abgeschaltetem Client-Kanal (`web.client.enabled: false`) ändert sich nichts. Texte in `lang/*.yml` (`client.*`).
- Tests: Marker/Patch/Toast/Tooltip-Regeln gegen Core's Client-Schema, Marker-IDs, Beschriftung mit und ohne XP.

## 2.20.2
- Start-Prüfung über die Capability-Flags von Vystorm Core (`CoreApi.has(...)`: settings, chat-actions, regions, task-groups, localization) statt Reflection-Proben einzelner Methoden/Klassen; die API kommt aus `CoreApi.api()` statt `main.getApi()`. Mindestversion bleibt Core 0.22.0.
- Angriffsschleife der Türme und Heil-Aura laufen in einer Core-`TaskGroup`: Beim Abschalten werden genau diese Timer beendet, Fehler in einem Tick werden gedrosselt geloggt.
- `towers.yml`, `combos.yml`, `furnaces.yml` und die offene Skills-XP werden über Core-`AtomicFiles` geschrieben (Temp-Datei, fsync, atomarer Austausch); `combos.yml` und die Skills-XP-Datei wurden vorher direkt überschrieben. Dateiformat unverändert.
- **Neues Speicherformat:** Türme, Kombinationen, Ofen-Index und offene Skills-XP liegen als Core-`VersionedStore` in `towers.json`, `combos.json`, `furnaces.json` und `pending-furnace-skill-xp.json` (Schema-Umschlag, atomar geschrieben, unlesbare Dateien werden gesichert und nie überschrieben; Turm-Loot als Core-kodierte Items). Die alten `*.yml`-Dateien werden **nicht automatisch importiert**.
- Mindestversion Vystorm Core 0.26.4 (Capabilities `atomic-files`, `tutorials`, `versioned-store`, `task-group-one-shots`); alle Einmal-Tasks (verzögerte Prüfungen, gebündeltes Speichern, XP-Zustellung) und der Web-Flush laufen in Core-`TaskGroup`s. Konsolenmeldungen über Core-`DebugMessages`.
- Eigenes `/vadmin`-Modul `blocks` (ersetzt den Core-Katalogeintrag): Status, Türme (alle, eines Spielers, in der Nähe), anvisierten Turm entfernen, Neu laden, Knopf zum nativen Menü.

## 2.20.1
- Behoben: Türme griffen keine SpawnDirector-Mobs an. Diese tragen einen Namen („[Lv. 5] Zombie“, „[Elite] …“) und fielen deshalb unter `towers.targeting.ignore-named-mobs`. Mobs mit SpawnDirector-Markierung (`spawndirector:director_mob`, `spawndirector:structure_slot`) gelten jetzt trotz Namen als Ziel; Haustiere und andere benannte Mobs bleiben ausgenommen.

## 2.20.0-26.2

- **Optional web page "Blocks & Towers"** (Vystorm Core 0.24.0+ with `web.enabled`, module `blocks`): my towers,
  furnaces and block combos with type, levels, location and state, live refresh; upgrades from the web through the same
  check-and-apply code as the in-game dialogs (online only, owner/admin, chunk must be loaded); tower loot chest view and
  taking items within 64 blocks (same rule as the loot chat button); building guides with block diagrams and upgrade
  tables from the plugin's definitions; admin list of all structures. In-game overlay with the Vystorm client mod.
- "🌐 Open in web" button in `/bi menu` and the upgrade dialogs, new command `/bi web [guide]` (only shown/active while
  Core's web platform runs; without it nothing changes).
- Block combos remember their builder (`owner` in `combos.yml`); older combos are claimed on the first sneak +
  right-click (message shown). Only used by the web page.
- New `furnaces.yml`: index of owned furnaces (filled on place, claim, upgrade, use and when chunks load; pruned on
  break/explosion) so the page can list furnaces without loading chunks.
- Fix: claiming an existing furnace with sneak + right-click is now written to the block (the claim could be lost).
- Fix: default upgrade cost lists no longer fail when `config.yml` has no cost list.

## 2.19.0-26.2

First public release (SpigotMC, free, MIT license).

- **Localization:** all player and admin texts moved to `lang/en.yml` and `lang/de.yml` (Vystorm Core 0.22.0
  localization). Every player sees the plugin in their own language (Minecraft language or the choice in
  `/vsettings`); unknown languages fall back to English. New config key `language: auto` (or a fixed code such as
  `en`/`de`). Admins can edit the files in `plugins/BlockIntegrations/lang/` or add languages; `/bi reload` reloads them.
- English tutorial (`tutorial_en.yml`); German players keep `tutorial.yml`.
- Menus, dialogs, chat buttons, server settings (labels and descriptions), item lore of moved blocks and the tower
  loot chest title are localized per viewer.
- `plugin.yml` command/permission descriptions and console messages in English.
- The sorter/vacuum message texts are no longer read from `config.yml` (`messages.success`, `messages.nothing`,
  `vacuum.messages.chests|inventory|nothing`); they are now `sorter.*` / `vacuum.*` in the language files. The
  `show-when-nothing-moved` switches stay in `config.yml`. Old keys in an existing config are ignored.
- `config.yml` comments translated to English (existing configs are not rewritten; values are unchanged).
- Requires **Vystorm Core 0.22.0** or newer; with an older Core the plugin disables itself with a clear console message.
- Removed the unused chest-style upgrade menus of towers, furnaces and combos (replaced by native dialogs since 2.17.0).
- Tutorial/README: removed outdated mcMMO references; furnace skill XP comes from the optional Vystorm Skills plugin.
- MIT `LICENSE` added (also inside the jar).

## 2.18.0-26.2

- Clickable chat actions for tower, furnace and combo messages (Vystorm Core 0.8.0 `ChatActions`).

## 2.17.0-26.2

- Block menus moved to native Core dialogs; server settings section.

## 2.16.0-26.2

- Furnaces award smelting/cooking XP through Vystorm Skills instead of mcMMO; mcMMO dependency removed.

## 2.15.0-26.2

- Towers: owner and town access, kill XP only with a player nearby, line of sight and target filters, protected
  structures, admin commands.
