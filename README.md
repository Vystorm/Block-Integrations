# BlockIntegrations

BlockIntegrations turns ordinary blocks into small machines. Put a gold pressure plate on copper and you have an inventory sorter. Put a slime block on redstone and it launches you 15 blocks forward. Stack a skeleton skull on a fletching table and you get an archer tower that guards your base and collects the loot. Everything is upgraded with XP points through Core's dialog menus (clickable chat on older servers), no extra items or resource packs needed.

Player guide in game: `/vmenu tutorials` or `/bi` → Blocks & Upgrades. German guide as a file: [TUTORIAL.md](TUTORIAL.md).
Since 2.47.0 the tutorial pages of the combos, towers and traps show each build as an animated picture next to the text (with the Vystorm resource pack; drawn from the plugin's own build data with `./gradlew guidePictures`, checked byte for byte by the tests).
Since 2.48.0 `/bi menu` opens the building guide as a Vystorm screen with the same pictures beside the text, blocks and upgrade costs of each build; without the resource pack (or on Spigot and Paper 1.20.6) the dialog guide opens as before, with a button to the tutorial.

## Features

### Chunk loader, XP burner, mega torch, chain lift and mob gripper (2.51.0)

**Chunk loader** – a respawn anchor on crying obsidian. It burns XP: items in its fuel slots (menu, or a hopper pointing into it) count as much XP as in the XP burner, and the owner can put XP from his bar in. One coal holds one chunk for one minute; with the Range upgrade it holds 3×3 or 5×5 chunks (9 or 25 times the use), also while you are offline and after a restart. Efficiency saves up to 40 %, Capacity raises the XP store. Blocks, hoppers, furnaces and entities keep working in held chunks; natural mob spawning and spawners need a real player nearby, and on Paper 1.20.6 crops grow only near a player. The expensive **player mode** spawns hostile mobs in the held chunks as if a player stood there, at 10 times the use. The anchor can never be charged. 2 loaders per player, 200 chunks on the server.

**XP burner** – place a grindstone on a lapis block. Every two seconds it works on one input stack. A stack of 64 cobblestone gives 1.28 XP in one cycle. A diamond block gives 6.48 XP after six cycles. Progress survives restarts. Sneak-right-click to see the item, progress, XP per minute and stored XP, or to open the input and take XP. Throughput increases the XP budget per cycle and Speed shortens the cycle. XP capacity raises the store. Inventory capacity adds nine input slots per level, up to 54. Lowering the size keeps occupied slots accessible.

The bundled `xp-burner-values.yml` covers the 26.3 item list, including seeds. Override individual prices or wildcard groups under `xp-burner.values` in config.yml. Zero refuses an item. Players see its name, hoppers leave it in place, and old input can be taken out. The chunk loader and mega torch use these same prices for item fuel. The old `parallel` and `parallel-per-level` keys each translate to 1.28 XP of work per unit in the new `xp-per-cycle` and `xp-per-cycle-per-level` settings. Explicit new settings take priority.

**Chain lift (items)** – chains standing on a barrel with a container on top: items in the barrel travel up the chains into it, a few per trip, only what fits at the top. Not the float lift for players, which now also accepts a chain instead of its copper block.

**Mob gripper** – a lightning rod on a lodestone pulls hostile mobs within 12 blocks gently toward itself, never players, villagers, pets, named mobs or bosses.

**Mega torch** – a cauldron of lava on two diamond blocks. No natural hostile mob spawns within 32 blocks (up to 64 with Range) while the lava is there. Spawners, raids, patrols, spawn eggs, commands and animals are not affected. 3 per player.

### Grenades (2.50.0)

Throwable grenades change the ground where they land. Craft one TNT in the middle with eight of the same item around
it (one grenade per craft, `yield`) and throw them with right-click like a snowball; dispensers shoot them too. They hurt nobody.

| Grenade | Recipe (8 around the TNT) | What it does where it lands |
|---|---|---|
| Fill grenade | dirt, sand, stone, deepslate or grass block | Pours 32 blocks within 4 blocks like loose earth: fills a hole up to its rim, raises flat ground as a low mound, leans against a slope at its foot. Grass grenades put grass on top. |
| Dig grenade | flint | Takes up to 32 blocks of natural ground, highest first: flattens a knoll, never more than one block below the ground around it. Drops at the landing point. |
| Growth grenade | bone meal | 24 bone-meal steps within 5 blocks: crops, saplings, a few grass blocks (grass and flowers grow around them), bare dirt next to grass turns green. |
| Seed grenade | wheat seeds, carrots, potatoes or beetroot seeds | Plants that crop on up to 16 empty farmland blocks within 5 blocks. |
| Light grenade | torches | Puts up to 8 torches on dark floor spots within 8 blocks, spread out. |

Every changed block passes the same build check as the machines (the thrower counts as the player), never inside Core
spawn/safe regions with build denied; a dispenser's grenade only works where no Core region denies building. Fill
blocks never float, sand never falls, nothing goes under a roof the grenade did not land under. With the Vystorm
resource pack each grenade has its own small item model made only from Minecraft's own textures; without it (and on
Paper 1.20.6) it looks like a snowball with a coloured name. All numbers are in `config.yml` under `grenades:`.

On purpose a fill grenade made of 8 blocks places up to 32 (4x): it saves carrying and shoveling. Lower
`grenades.fill.blocks` if that is too generous for your server. What a grenade cannot place is given back as items,
never more than the 8 items it was made of (the unplaced share of them), so grenades cannot be used to copy blocks.

### Harvester profiles (2.33.0)

Sneak-right-click your harvester and choose **Choose harvest profile**: All plants (default), Replanted crops (wheat, carrots, potatoes, beetroot, nether wart and cocoa), Melons and pumpkins, Sugar cane and bamboo, or Paused. Excluded plants stay untouched. Maturity, replanting, city borders, output handling and upgrade cooldowns still apply. Changes take effect on the next scheduled pass; pausing does not reset the cooldown.

Only the owner or an admin may change the profile, with `blockintegrations.combos` and within the usual 64-block menu range. Profiles persist per machine in `combos.json` across restarts; existing machines default to All plants. Breaking and replacing the composter resets the profile to All plants (upgrades are retained as before). No new commands, permissions or configuration keys.

### Keep supplies when sorting (2.32.0)

Hold food, torches or a tool and run `/bi sortlock item` to toggle a personal exclusion for that entire item type. The sorter leaves all matching items in your inventory, even after you move them to another slot; names, enchantments and other metadata do not affect the exclusion. `/bi sortlock items` lists excluded types; `/bi sortlock clearitems` clears them. These preferences survive reconnects and restarts and work alongside slot locks. `/bi sortlock clear` still clears only slot locks. The item vacuum is unaffected.

### Your combos at a glance (2.31.0)

`/bi combos mine` lists every block combo you built – type, coordinates and distance, nearest first, then the ones in other worlds – with a clickable location button for each.

### Warp pads and XP collector (2.29.0)

**Warp pads** – put a lodestone on crying obsidian. Stand on it and sneak: a menu lists your other warp pads, the pads friends shared with you and public pads in the same world (nearest first, with name and distance, twelve per page). Click one and you are teleported on top of it. No commands, no coordinates to type.

- Name your pads: sneak-right-click the lodestone → *Rename* (owner only). Unnamed pads show their coordinates.
- Share with friends: sneak-right-click a player → *Warp pads* in Vystorm Core's player menu (Core 0.43.0), or `/bi warppads share NAME`. Shared players can travel on all your pads; one more click takes the access back. `/bi warppads` lists your pads with clickable coordinates and who you share them with.
- Share by click (2.46.0): sneak-right-click your lodestone → *Share*. The page lists the players online and everybody who already has access (offline players by name). Each player has two buttons: **this pad** lets them travel to this one pad only, **all pads** is the same as `/bi warppads share`. Click again to take it back.
- Public pads (2.46.0): *Make public* in the pad's menu (with a confirm page) lets every player who may use warp pads travel there. Public pads show as "[Public] name" in the travel menu with the owner's name. Only the owner or an admin can rename, upgrade or break a public pad or make it private again. 3 public pads per player by default (`combos.warp-pad.public.max-per-player`, -1 = no limit, admins exempt); `combos.warp-pad.public.enabled: false` turns the feature off and treats public pads as private without deleting the setting.
- Upgrades (XP, sneak-right-click, owner and admins): **Distance** (1500 blocks, +850 per level, 10,000 at level 10; the pad you stand on decides how far you can travel) and **Cooldown** (5 seconds between warps, shorter per level).
- Safe arrival: the target chunk is loaded without freezing the server, the pad must still be complete and the two blocks above it free (no lava, fire or walls). Same world only, 10 pads per player by default (admins exempt).

**XP collector** – put an enchanting table on a lapis block. Every half second it pulls experience orbs within 6 blocks into the block, up to 1500 XP points (+1500 per capacity level). Perfect under a mob farm: the XP waits in the block instead of despawning.

- Sneak-right-click the table: see the stored XP and take **1 level** or **everything** (owner and admins). A normal right-click still opens the vanilla enchanting screen.
- Fair by design: orbs within 3 blocks of a player stay for that player, orbs in another city's area are never taken, and a player's death drop is left alone (orbs from a player's death, and every orb within 8 blocks of where a player died, for 5 minutes).
- Ownership: whoever places the table (or the lapis) owns the collector. A collector built before 2.29.0 has no owner yet; the first player who sneak-right-clicks it takes it over only if they could build at that spot (protection plugins such as city claims decide), otherwise it stays ownerless and only admins can take its XP.
- Breaking the table spills the stored XP as orbs, so nothing is lost. Upgrades: **Range** and **Capacity**.

Both have their own switch and settings under `combos.warp-pad` and `combos.xp-collector` (also in Settings → Server → Block combos and `/vadmin config BlockIntegrations`).

### Workstations and tower effects (2.22.0)

Sneak-right-click a brewing stand, campfire or soul campfire to open its XP upgrade menu. Brewing stands gain speed (+12% per level) and fuel power (+10% per level). Both campfires gain speed (+12% per level) and a chance of one extra cooked item (+2.5 percentage points per level). Bonuses apply to newly started operations; vanilla recipes and ingredient consumption remain in charge. Defaults: ten levels, each next level costs `100 * nextLevel²` XP points. Stay within eight blocks while purchasing. Only the owner or an administrator can upgrade a workstation; ordinary use stays available.

Matching native block drops retain ownership and upgrades, including when that workstation feature is disabled. Campfires need Silk Touch to drop their block. `/bi workstations` shows the guide. Configure these features under `workstations` in `config.yml` or Core's `/vadmin config BlockIntegrations` editor.

Towers now have distinct muzzle flashes, four-frame shot trails, arcing cannon shots and hit bursts. Cannon and flame hits add expanding rings. Hit particles require actual health or absorption damage; attack timing and damage are unchanged. Disable cosmetics with `towers.visual-effects: false`. Particles and animation scheduling use Vystorm Core and its shared particle budget.

### Block combos

| Structure | How to build | What it does |
|---|---|---|
| Inventory Sorter | light (gold) pressure plate on a copper block | Jump on it and items from your main inventory go into chests within 10 blocks that already hold the same item. Hotbar and armour stay put. |
| Item Vacuum | heavy (iron) pressure plate on a copper block | Pulls dropped items within 20 blocks into matching chests, or into your inventory if there is no chest. Its owner can switch it to Automatic in its menu: it then collects into matching chests by itself every 5 seconds (2.49.0). |
| Directional Launcher | slime block on a redstone block | Launches you about 15 blocks in the direction you look. A 3x3 slime field with redstone under the centre works too. |
| Sprint Booster | ice, packed ice or blue ice on a redstone block | Speed boost while sprinting. The ice doesn't melt. |
| Float Lift | white terracotta on copper on redstone | Jump against it and you float straight up with Levitation for 5 seconds. |
| Heal Block | honey block on a redstone block | Heals players within 3 blocks by half a heart every 3 seconds, pausing 5 seconds after damage. At level 10: 3 hearts in a 13-block aura. |
| Harvester | composter on a hay bale | Every 10 seconds harvests ripe crops (wheat, carrots, potatoes, beetroot, nether wart, cocoa pods), melons, pumpkins and upper sugar cane/bamboo within 4 blocks, replants and fills a chest touching the composter or hay bale, then its own 27-slot storage (right-click the composter with an empty hand; a touching hopper empties it). Pauses while both have no free slot. |
| Warp Pad | lodestone on crying obsidian | Stand on it and sneak, pick another of your (or a friend's shared) pads in the same world and teleport there. |
| XP Collector | enchanting table on a lapis block | Pulls experience orbs within 6 blocks into the block; the owner takes the XP out in its menu. |

Sneak and right-click the top block to open its upgrade menu. Each path (range, power, cooldown and so on) goes up to level 10. The menu also shows the current radius as a short particle ring, only to you. If a structure is incomplete, the same click tells you which block is missing and where.

Your sorter can skip inventory slots you lock (`/bi sortlock`), and you can give sorter and vacuum a personal chest order with an overflow chest (`/bi chestpriority`, or the *Chest order* button in `/bi menu` and in the sorter's and vacuum's menu: point at a chest and left-click it to add it, with Vystorm Core 0.71.0 or newer).

Protected areas (2.46.0): harvesters, XP collectors, vacuums and sorters do not reach into a Core region of kind `spawn` or `safe` whose `build` flag is denied (such as the areas of Vystorm Protect): no crops harvested, no orbs or dropped items taken, no items put into chests there. A machine that stands inside that same area keeps working there. Traps and towers already stayed out of these areas.

### Attack towers

A tower is three blocks high (head, work block, foundation) with four matching blocks in a cross around the foundation. Place the head last. Towers shoot the nearest hostile mob, never players, animals or villagers, and by default need line of sight and leave named mobs alone.

| Tower | Top → bottom | Ring | Attack |
|---|---|---|---|
| Zombie Watchtower | zombie head, crafting table, cobblestone | oak planks | cheap starter |
| Recruit Tower | player head, barrel, stone | cobblestone | cheap starter |
| Archer Tower | skeleton skull, fletching table, copper block | stone bricks | fast single target |
| Cannon Tower | creeper head, dispenser, blast furnace | obsidian | slow area damage, no block damage |
| Flame Tower | wither skeleton skull, magma block, nether bricks | polished blackstone bricks | damage plus fire |
| Piglin Gold Tower | piglin head, smithing table, gold block | polished blackstone bricks | very fast precision |
| Dragon Tower | dragon head, respawn anchor, purpur block | end stone bricks | expensive long-range area damage |

- The five big towers upgrade damage, range and attack speed (up to 10) and looting (up to 3). The two starters can't be upgraded.
- Every tower has its own loot chest with up to 54 slots. When it's full, the tower stops starting new attacks until you empty it.
- Kill XP is stored in the tower and withdrawn in its menu while you're within 48 blocks. Spawner mobs give none.
- Towers belong to their builder, 8 per player by default. Owners can share use, loot and upgrade rights with up to 32 players, pick a target profile (undead, arthropods, raid mobs) and switch the tower on or off with redstone.
- Tower blocks resist explosions, pistons and liquids. Breaking the tower drops its loot and XP.

### Upgradable furnaces

Furnaces, blast furnaces and smokers belong to whoever places them (existing ones: first sneak-right-click claims them). Upgrades: up to 2.2x smelting speed, 2x burn time, 25 % chance of an extra result, up to 11 items per cycle and 2x XP. XP from hopper-fed smelting is stored in the furnace and paid out in its menu. With Vystorm Skills installed, the owner also gets smelting and cooking skill XP.

### Take your upgrades with you

Break the main block (combo top, tower head, furnace) and it keeps its upgrade levels as an item. Place it again and the upgrades are back; the rest you rebuild by hand.

Since 2.56.0 every block of a finished combo (the top block and the blocks under it that belong to the build) cannot be blown up, moved by pistons, washed away or burnt (`combos.guard.enabled`), so creepers, TNT, fire and piston contraptions can neither destroy its upgrades and storage nor take the machine apart. Blocks around the build stay ordinary.

### More

- With the Vystorm client mod you get waypoints over your towers, a toast when a loot chest is full, and tooltips on carried upgrade blocks.
- With Vystorm Core's web platform there is a "Blocks & Towers" page (`/bi web`) listing your structures, with upgrades, tower loot and a building guide.
- 16 languages (English, German, French, Spanish, Italian, Brazilian Portuguese, Russian, Simplified Chinese, Dutch, Polish, Indonesian, Japanese, Korean, Turkish, Vietnamese and Greek), per player.

## Area flags

With Vystorm Core 0.74.0 or newer and Vystorm Protect, open **Plugins → BlockIntegrations** in Protect's area menu. Each flag can turn off a feature enabled in the server config. Machines use their control block's location. Warp pads use the departure pad. Grenades check the throwing location and the blocks they change.

| Feature | Flag IDs |
|---|---|
| Building and travel | `combos`, `launcher`, `booster`, `float-lift`, `warp-pads` |
| Machine effects | `sorter`, `vacuum`, `heal-block`, `harvester`, `xp-collector`, `chunk-loader`, `xp-burner`, `mega-torch`, `item-lift`, `mob-gripper` |
| Towers, traps and grenades | `towers`, `traps`, `grenades` |
| Upgraded vanilla blocks | `furnace-upgrades`, `workstations`, `anvils` |

## Installation

Use **Vystorm Core 0.91.0 or newer**. The optional client mod has separate version requirements.


- **Tested on Paper and Purpur 26.2, Paper 1.20.6 and Spigot 26.2.** Java **21 or newer** (use the Java version required by your server release). See [compatibility checks](COMPATIBILITY.md).
- [Vystorm Core](https://github.com/Vystorm/VystormCore) 0.65.0 or newer, including its portable dialogs and compatibility helpers.
- Optional: Vystorm Skills (furnace skill XP), VystormCityClaim (sorter and vacuum respect its chest permissions)

Drop the jar into `plugins/` and start the server.

Changes: [CHANGELOG.md](CHANGELOG.md).

## Commands and permissions

All commands below require `blockintegrations.use`. Additional permissions are listed per command.

| Command | Permission | What it does |
|---|---|---|
| `/bi` (also `/blockintegrations`, `/blockint`, `/vblocks`) | `blockintegrations.use` | Overview menu for players, status for admins |
| `/bi menu` | | Enabled guides, sorter locks, chest priorities and My Machines |
| `/bi help` | | Show available commands |
| `/bi dashboard` | | View your machines, groups and alerts |
| `/bi combos mine [page]` | `blockintegrations.combos` | List your machines by distance |
| `/bi traps` | `blockintegrations.traps` | Trap building guide |
| `/bi workstations` | `blockintegrations.workstations` | Brewing stand and campfire guide |
| `/bi web [guide]` | | Open the web page |
| `/bi combos`, `/bi towers`, `/bi furnaces` | matching permission | Building guides in chat |
| `/bi towers list [player or *] [page]`, `/bi towers near [page]` | `blockintegrations.towers` | List towers or show towers within 48 blocks. An owner filter requires admin. Use `*` for the default list. |
| `/bi towers remove` | `blockintegrations.towers`, `blockintegrations.admin` | Remove the tower you're looking at |
| `/bi warppads [list]`, `/bi warppads share\|unshare NAME` | `blockintegrations.warppads` | Your warp pads with clickable locations; share all your pads with a player or take it back (also in Core's player menu) |
| `/bi sortlock list\|clear\|<slot>` | `blockintegrations.use` | Lock inventory slots (9 to 35) from the sorter |
| `/bi sortlock item\|items\|clearitems` | `blockintegrations.use` | Toggle the held item type, list excluded types, or clear item-type locks |
| `/bi chestpriority add\|overflow\|remove\|list\|clear` | `blockintegrations.use` | Personal chest order for sorter and vacuum (up to 8 chests) |
| `/bi status`, `/bi reload` | `blockintegrations.admin` | Status line, reload config and language files |

| Permission | Default | For |
|---|---|---|
| `blockintegrations.use` | everyone | Using sorter, vacuum, launcher, booster, lift, heal block |
| `blockintegrations.combos`, `.combos.upgrade` | everyone | Open, upgrade combos; owners/admins select harvester profiles |
| `blockintegrations.warppads` | everyone | Travel on, rename and share warp pads |
| `blockintegrations.towers`, `.towers.upgrade` | everyone | Build and use, upgrade towers |
| `blockintegrations.furnaces`, `.furnaces.upgrade` | everyone | Own, upgrade furnaces |
| `blockintegrations.furnaces.manage-others` | OP | Manage other players' furnaces |
| `blockintegrations.grenade.use`, `.grenade.craft` | everyone | Throw, craft grenades |
| `blockintegrations.admin` | OP | Status, reload, all towers, server settings |
| `blockintegrations.*` | OP | Everything |

German aliases work too (`menue`, `kombos`, `tuerme`, `oefen`, `warpfelder`). Clicking coordinates in chat teleports only with Core's `vystorm_core.chat.teleport`.

## Configuration

Admins can edit the whole `config.yml` in game with `/vadmin config BlockIntegrations` (Core 0.27, permission `vystorm_core.config.blockintegrations`). The main values are also in the menu under Settings → Server (Basic blocks, Block combos, Attack towers, Upgradable furnaces). Changes apply immediately.

`config.yml` covers radii, cooldowns, launcher and lift strength, the heal block, warp pads (`combos.warp-pad`: `enabled`, `base-distance`, `distance-per-level`, `cooldown-ticks`, `max-per-player`, `play-particles`, `public.enabled`, `public.max-per-player`), the XP collector (`combos.xp-collector`: `enabled`, `radius`, `capacity`, `capacity-per-level`, `player-safe-radius`, `play-particles`), upgrade costs, tower stats per type, `towers.max-per-player`, `towers.pause-when-loot-full` and furnace bonuses.

No database is needed. Data is stored as local JSON files in the plugin folder plus block and item data. Old YAML data files from before 2.20.2 are not imported automatically. Don't downgrade the plugin after towers were saved in the newer format.

`language: auto` follows each player's Minecraft language. Texts are in `plugins/BlockIntegrations/lang/`; copy `en.yml` to e.g. `fr.yml` to add a language and run `/bi reload`.

## Switches

Every feature has an on/off switch in `config.yml`, all on by default, listed in Core's `/vadmin features` with a
one-line description. They apply at once, except `tutorial.enabled` (restart). A switched-off feature answers "This
feature is switched off on this server.", its subcommands disappear from help and tab completion and its placeholders
are empty. Machines, upgrade levels, stored XP and loot stay saved.

- The whole plugin: `blocks.enabled`.
- Combos: `sorter.enabled`, `sort-locks.enabled`, `vacuum.enabled`, `launcher.enabled`, `booster.enabled`,
  `float-launcher.enabled`, `combos.heal.enabled`, `combos.harvester.enabled`, `combos.warp-pad.enabled`,
  `combos.warp-pad.public.enabled`, `combos.xp-collector.enabled`, `combos.guard.enabled` (2.56.0), and `combos.enabled` for the combo upgrades only. A config from 2.43.0 or older with
  `combos.enabled: false` keeps the heal block, harvester, warp pads and XP collector off.
- Machines: `towers.enabled`, `towers.visual-effects`, `traps.enabled`, `furnaces.enabled`,
  `workstations.brewing-stands`, `workstations.campfires`, `anvils.enabled`, `machine-blueprints.enabled`.
- Around them: `dashboard.enabled`, `menu.enabled`, `web.enabled`, `client.tower-markers`, `client.portable-tooltips`,
  `rankings.enabled` (the ranking below, 2.45.0), `tutorial.enabled`.
- Grenades (2.50.0): `grenades.enabled`, `grenades.fill.enabled`, `grenades.dig.enabled`, `grenades.growth.enabled`,
  `grenades.seeds.enabled`, `grenades.light.enabled`.

Portable upgrades (a broken machine keeps its levels on the item) and the admin commands have no switch: turning the
first off would lose the levels of every machine broken meanwhile, and the second is needed to turn things back on.

## Placeholders

Namespace `blocks`, listed by `/vadmin placeholders blocks`: `%vystorm_blocks_combos_owned%`, `warp_pads_owned`,
`warp_pads_max` (`-1` = no limit), `warp_pads_shared`, `warp_pads_public` (public pads on the server), `towers_owned`, `furnaces_owned`, `combos_total`, `towers_total`,
`furnaces_total`. Short form in Vystorm texts: `{blocks:towers_owned}`.

## Rankings (2.45.0)

With Vystorm Core 0.67.0 or newer the plugin offers one ranking in its namespace `blocks` (offline owners included,
only names and numbers, never positions):

| Source id | Counts |
| --- | --- |
| `blocks:machines` | Machines a player owns: block combos, attack towers and upgraded furnaces, as the machine dashboard lists them |

Vystorm Boards 1.21.0 or newer shows it on a board; put a text element above as heading:

```yaml
elements:
  - {type: text, text: "<gold>Machine builders", x: 16, y: 12, size: 22}
  - {type: top, source: "blocks:machines", x: 16, y: 48, width: 480, rows: 10, highlight: true}
```

Placeholders, with `<n>` = 1 to 100: `%vystorm_blocks_top_machines_<n>_name%`, `%vystorm_blocks_top_machines_<n>_value%`
(formatted in the viewer's language; `_raw` for the plain number, `_uuid` for the UUID), `%vystorm_blocks_rank_machines%`
and `%vystorm_blocks_value_machines%` for the viewer (`-` if none). Short form in Vystorm texts:
`{blocks:top_machines:1:name}`, `{blocks:rank_machines}`. `/vadmin placeholders rankings` lists it. Switch:
`rankings.enabled`. With an older Core the plugin offers no ranking and works as before.

## For developers

Build with JDK 25; all source sets emit Java 21 bytecode. Put the Vystorm Core jar at `libs/Vystorm_Core.jar` or pass it:

```
./gradlew build -PvystormCoreJar=/path/to/Vystorm_Core.jar
```

The offline `check` includes `compat1206` (main sources compiled against Paper 1.20.6) and `test1206` (adapter and linkage tests against that API). Set `-Ppaper1206Libraries=/path/to/smoke-1206/libraries` on other machines; the default is `<home>/source/tools/smoke-1206/libraries`. New API adapters live in `modern/` and are packaged in the same jar. On older servers menus use clickable chat, and anvil enchantment upgrades require a valid vanilla result because the native enchantment-restriction bypass is unavailable.

Output: `build/libs/BlockIntegrations-<version>.jar`. Sources live in `src/`, tests in `tests/`, and `plugin.yml`, `config.yml`, `tutorial*.yml` and `lang/` at the repository root.

Detailed rules for combos, towers, furnaces and portable blocks, plus storage, the client mod, the web page and the acceptance test plugin, are in [docs/TECHNICAL.md](docs/TECHNICAL.md).

## Monsterfallen

**Schleuderfalle:** Schleimblock als Kern im 3×3-Obsidianrahmen, genau ein Knopf vorne am Rahmen. Boden- und Deckenfallen schleudern vom Knopf weg; Wandfallen nach vorne und oben. Stärke und Höhe sind im Fallen-Bereich der Server-Einstellungen konfigurierbar.

3×3-Obsidianrahmen mit Kolben-, Eisen- oder Honigkern für Wurf-, Stachel- und Teerfallen. Knopf auf die Vorderseite des Rahmens setzen und rechtsklicken; Shift + Rechtsklick öffnet Automatik und 10/15 Sekunden Cooldown. Boden, Wand und Decke werden unterstützt. Anleitung: /blockintegrations traps und [docs/TRAPS.md](docs/TRAPS.md).

Amboss-Upgrades: [Bedienung, Abhängigkeiten und Abnahme](docs/ANVIL-UPGRADES.md).


## Free feature update 2.38.0-26.2

Add `/bi dashboard`, a paginated live view of the current player's owned combos, towers and indexed upgraded furnaces. Category permissions and ownership are checked again on every detail action. The dashboard reads existing registries; it does not scan or load world chunks.

Furnaces show missing input, missing fuel, full output, actual cooking progress or waiting for a valid recipe/output. Harvesters report paused profiles and full adjacent output containers; towers report disabled targets/redstone controls and incomplete structures. Ready means the structure can be activated, not that an idle tower currently has a target.

Each machine detail has an explicit alert subscription. Up to 32 targets per player are stored in player PDC and survive normal restarts. Only online owners with the relevant permissions receive state-change alerts, checked every 10 seconds, with a two-minute per-target cooldown; initial observation does not send an alert. Disabling the plugin cancels polling, and offline tracking state is released. The interface uses Core's existing portable dialogs on Spigot/CraftBukkit and Paper.

## License

Copyright (c) 2026 Esoren

Versions after 2.42.0 are licensed under the GNU General Public License v3.0 (GPL-3.0), see [LICENSE](LICENSE).
Version 2.42.0 and earlier were released under the MIT License ([LICENSE-MIT-until-2.42.0.txt](LICENSE-MIT-until-2.42.0.txt)) and stay available under those terms.

## Support

Questions, bug reports and update news: [Vystorm Discord](https://discord.gg/U9DK6Huv7z)
