# Black Gate usecode audit

**All 147 intrinsic IDs in the installed program now have Java dispatch.** The final encounter resumes after the Guardian's text and both ending actions work in a restored world. Full playthrough verification remains open.

Usecode is the game's compiled scripting language. A **function** contains a script. An **event** tells it why it was called. The port's usecode virtual machine (VM) executes each instruction, or **opcode**. When the script needs the engine to move the party or play speech, it calls a numbered service called an **intrinsic**. An **egg** is a world trigger that can start a script when its conditions are met.

The original audit covers Java revision `6f49b42` and `D:/ultima/ULTIMA7/STATIC`. The `IDENTITY` member of `INITGAME.DAT` is `FORGE`, which [Exult identifies as The Black Gate with Forge of Virtue][identity]. The reference is the clean local checkout of [exult/exult at 2326d68][exult]. The comparisons use Exult source and Java probes. They do not include a full playthrough or a side-by-side Exult run.

See the [complete inventory](usecode-inventory.md) for the hash, all opcodes, intrinsic counts, missing call sites and recovered scheduled commands. Function IDs, action IDs and code offsets below are hexadecimal. Shape numbers, event numbers and map coordinates are decimal.

## Implementation follow-up

The [regenerated inventory](usecode-inventory.md) counts 15 session IDs and 132 world IDs. The following changes apply to the original findings below. No installed data files were modified.

| Priority | Java behavior and verification | Remaining limits |
|---|---|---|
| 1. Endgame | Speech calls play available recordings from `U7SPEECH.SPC` at the Effects volume. Original functions `0940` and `0941` call `0614` for text. Voice eggs and scheduled speech use the same track selection. [Restored-world checks](../src/test/java/ultima7/GameDataTest.java) interrupt and retry `0608`, advance its dialogue, enter `06DC` and use the wand with a controlled gate target. | Interrupted eggs rearm on the next crossing. Earlier world mutations are retained. Both endings show a message on the menu. Ending movies and credits remain outside this implementation. |
| 2. Progression | The Java probe checks isolated crossings of all 19 installed type-5 gate records. Nine now enter egg dispatch and ten stay with Moongates. Flag `0134` is live. The three Trinsic winches require `003D`. Death runs `060E` event 4, treats `83` like Exult, then runs event 2 to restart or recover at (836, 1733). | Crossing checks establish routing. Individual puzzle solutions and the direct travel effects in `0824` still need gameplay checks. |
| 3. Equipment and trade | Ring 298 schedules and cancels regeneration on ready, replacement, removal and transfer. `2C` allocates in party order, with no partial delivery on insufficient capacity. The real `08F8` routine charges once. Eating owned ground food invokes `08FA`. In Paws, surrender in `0625` sends the party to jail at (420, 295). The same meal in Skara Brae produces no arrest. | The port limits guard calls to [guarded areas](#guarded-areas). Exult's approach, witness and reinforcement behavior is more detailed. Invisibility and protection remain slot-derived. |
| 4. Views and magic | The orrery uses `94` and `4F` to show a temporary remote view. `92` follows a target until reset. [Spell checks](../src/test/java/ultima7/WorldMagicTest.java) cast all 14 previously blocked spells and exercise three weapon callbacks. Time Stop holds actor simulation and game time for 25 seconds while player input and scheduled usecode remain active. | All 72 entries are enabled. Field placement, prompts, mana and representative effects are checked. Damage balance, camera egg activation and all timing variations still need playtesting. |
| 5. Tracing | The [cumulative trace](usecode-trace.csv) combines the original 469-test baseline with 22 [opt-in scenarios](../src/test/java/ultima7/UsecodeScheduleAudit.java). All 156 sites were reached. Commands ran at 154 sites with zero traced errors. | Two calls supplied invalid targets. One helper needed a synthetic caller. Isolated script execution does not establish normal gameplay reachability. |

### Guarded areas

[Exult's Black Gate code](https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/gamewin.cc#L2562-L2581) uses shape 946 across Britannia. Its town-specific guard selection applies to Serpent Isle. [Arrests](https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/gamewin.cc#L2692-L2747) stop in dungeons and after Armageddon.

The Java port also checks the Avatar's position against [GuardDistrict](../src/main/java/ultima7/GuardDistrict.java). It covers Trinsic, Britain and Castle British, Paws, the Yew court and abbey, Moonglow and Serpent's Hold. Trinsic follows the original `093E` check. Other borders are estimates based on guard posts, patrol triggers and settlement locations. Private security in Buccaneer's Den and hostile encounters in the wilderness do not establish civic guard coverage.

Glass destruction (`0626`) and ownership checks (`08FA`) request an arrest through `7A`. Java selects the nearest available guard within 20 tiles or creates one guard of shape 946. The original `0625` script determines the outcome. Close and Escape are unavailable during the decision and bribe prompts, including the nested functions `090A` and `084B`. The attack request `7C` turns nearby guards hostile without creating reinforcements.

### Follow-up on the 105 unvisited sites

The baseline reached 51 sites and observed commands at 48. The probes reached all 105 remaining sites. Of those, 102 ran commands through game functions with controlled inputs, two rejected their target and one ran with a synthetic caller. The probes also let both field expiry timers finish and exercised an awake companion during recovery, covering the three previously queued sites.

| Priority | Evidence |
|---|---|
| Penumbra | At `062D+0073` the Avatar walked to ground wool, picked it up, targeted a spinning wheel and produced thread (654). The optional loom scenario consumes thread, so save a spindle for the door. |
| Quest spells and tools | Unlock Magic changed door frame 11 to 8 after its delay. Dispel Field removed a field. Under a magic storm, `0667+00D4` and `066A+00AD` left both targets intact and produced the failure effect. Telekinesis activated controls 787 and 788. The wand branch at `0303+0074` destroyed loose blackrock without triggering an ending. |
| Recovery and optional activities | Recovery exercised awake and sleeping companions at `060E+039B` and `060E+0427`. Other probes covered dungeon triggers, tools, buckets, games, Carrocio, the Black Sword, golems and Isle of Fire travel. At `06A3` the frame-7 trigger and frame-0 monster egg share a tile. Command `48` hatched the expected creatures. |
| Invalid targets | `063E+0117` passes 86 during the punishment scene with the Avatar as caller. `067A+012A` uses an unset object local when Delayed Blast fails during a magic storm. Both yield no target under [Exult's object lookup](https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L503-L534). [Exult skips null targets](https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L1503-L1506). Java records zero schedules for these calls. |
| Isolated helper | No direct caller or original map trigger was found for `0930+0009`. A temporary in-memory caller supplied an object and a frame command. The original helper queued it and the frame changed on the next update. |

The scenarios use the installed scripts, shape data and fresh flag copies on controlled terrain. Some invoke an event directly. The CSV's `probes` column names the scenarios that reached each site. Blank entries came from the baseline alone. A command count shows dispatch, not completion of every callback. A subsequent combined run passed 491 tests and reached 155 sites, missing `0825+00C2` from the baseline. Keep the original trace when comparing runs with variable paths.

For the branch-sensitive comparison, `061C+0058` exercises repeat and finish. Java matches [Exult's counter reset and infinite count of 255](https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucsched.cc#L371-L432). Java still treats finish as a marker and lacks the full [purge behavior][purge]. The observed `0642+00A1` path uses explicit-event command `80`. Command `55` now consumes the optional zero following a low function number, as in [Exult's callback dispatch](https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucsched.cc#L570-L620). The special faded-screen retry remains open.

## Original findings at revision `6f49b42`

The counts, failures and recommendations from here through **Recommended order** describe the baseline before the five changes above.

| Layer | Finding for this installation |
|---|---|
| Loader | 1,012 unique 16-bit functions. All 132,459 instructions decoded. All 16,193 branch targets land on instruction boundaries. Local indices and string offsets fit. |
| VM | All 51 observed opcodes have Java cases. All 3,098 `CALL` and `CALLE` instructions resolve. There are 171 functions below `0400`, 501 in `0400–07FF` and 340 at `0800` or above. These ranges include shared helpers. |
| Global state | The program touches 792 different flags. The highest index is 836, which fits exactly in the new game's 837-byte `FLAGINIT`. |
| Engine services | 147 distinct action IDs across 13,480 intrinsic call sites. `Usecode.Session` handles 14 IDs, `UsecodeWorld` has cases for 123, and 10 lack a normal case. Those 10 occur at 17 sites in 13 functions. |
| Delayed scripts | 470 immediate and 138 delayed scheduling sites. The analyzer could reconstruct 452 literal arrays. All 42 command IDs in them have cases, and all 281 callbacks resolve to 146 distinct functions. The remaining 156 sites in 83 functions need deeper analysis or runtime traces. |
| World bindings | All 553 type-5 eggs reference existing functions (70 distinct). All 17 nonzero weapon callbacks resolve. Of 558 distinct top-level non-egg shapes in the region object lists before NPC placement, 147 have matching functions. Many shapes are scenery or have engine actions. |
| NPC bindings | 356 roster slots, 291 placed actors. 254 use NPC-specific IDs, 37 fall back to shape. 269 resolve. The 22 misses are the Avatar (`0400`) and 21 shape fallbacks. The player cannot initiate normal dialogue with the Avatar. Check the other actors individually before counting any missing dialogues. |
| Spells | All 72 functions `0640–0687` are present. The spellbook allows 58 before learning, level, target and resource checks. |

A **site** is an instruction in the file, counted once regardless of execution frequency. A Java case establishes dispatch only. Reverse tracing through `CALL` and `CALLE` reaches 120 functions including the 13 direct callers. Of these, 100 lead to a conditional merchant portrait reset that appears dormant with the current inventory code. This count includes unexecuted branches and excludes dynamic events, scheduled calls and direct Java entry points. It is unsuitable as a completion percentage.

## What the data supplies and what Java supplies

| Input | Data | Java responsibility |
|---|---|---|
| `USECODE` | Each little-endian record has an ID and body length, string-block length and bytes, argument and local counts, an external function table and stack bytecode. The file contains 1,134,834 string bytes, 369,834 instruction bytes and 16,700 bytes of headers and references. This includes dialogue, choices, book and sign text, quest tests, flag writes, prices, spell effects and command arrays. | [Usecode.java][vm] reads records, interprets expressions, calls, loops, events and global flags, and suspends and resumes for input. `CALL` indexes the external table, `CALLE` supplies a caller and function ID, and `CALLIS`/`CALLI` invoke engine services with or without a result. |
| `INITGAME.DAT` | 148 members including `FLAGINIT`, `NPC.DAT`, 144 `U7IREGxx` files, `IDENTITY` and `FRAMES.FLG`. These supply initial state, roster, inventories, movable objects and triggers. A usecode egg stores its function in `data2`, with trigger criteria, probability and other parameters alongside it. | [GameDataLoader][loader] extracts the archive. [NpcLoader][npc] derives NPC function IDs. [EggActivation][eggs] decides when an egg fires. For NPCs below 256, Java and [Exult][actorio] use `0400 + NPC number`. Java otherwise accepts that exact packed ID or uses the shape. |
| `U7MAP`, `U7CHUNKS`, `U7IFIXxx`, `TFA.DAT`, `SHAPES.VGA` | Terrain, fixed objects, shape properties and images give the script physical objects and positions to refer to. | Java resolves references, proximity searches, movement, collision, rendering and object lifetime. A function number matching a shape needs an interaction route to execute. |
| `WEAPONS.DAT`, `READY.DAT`, `SCHEDULE.DAT` | Weapon function IDs, equipment metadata and daily routines. | [Equipment][equip] reads the weapon function at record offset 13. Combat sends event 4 on hit. Java manages slots and NPC routines. The usecode scheduler separately runs command arrays built by scripts. |
| `TEXT.FLX`, `FACES.VGA`, audio and ending resources | Names and other strings, portrait images, and media such as `U7SPEECH.SPC` and `ENDGAME.DAT`. | [GameScreen][screen] loads item names, [ConversationPanel][panel] loads portraits. Scripts choose what to say and when to request a scene. The engine must present it, wait as needed and return control or terminate play. |
| Java `.u7save` files | Mutable state after starting a game. | [SaveGame][save] stores global flags in `flags.bin`, events and timed tasks in `usecode.json`, plus object and world state including timers. Loading reopens the installed `USECODE`. The save does not contain a copy of its program or a live conversation stack. |

For example, Petre's NPC number 11 selects `040B`. A click starts event 1. The script decides which topics exist and which lines and flags change. The VM executes the branches and waits for a reply. Java draws the face and topic list and resumes the same session. Adding a missing engine action can repair many scripts without rewriting dialogue.

The [scheduler][scheduler] also sends event 0 for nearby NPCs, 2 for ordinary internal callbacks, 3 for egg triggers and 4 for weapon hits. Scripts can pass other event numbers through path callbacks. The [Exult event definitions][events] explain the common values. [Exult's special entry points][entry] include speech, sleep, arrest and barge functions. A script can depend on a call from engine code even when no other script calls it.

## Missing engine actions

These ten IDs occur in the installed program and have no general Java handler. The names come from [Exult's Black Gate intrinsic table][bg]. Reaching the default in [UsecodeWorld.java][world] throws. [Session.fail][vm] clears the frames and records `Wait.ERROR`. Earlier state changes persist. The inventory lists instruction **starts**. Java errors show the **next** instruction, four bytes later for these calls.

| ID and Exult name | Sites | Direct functions | Impact and evidence |
|---|---:|---|---|
| `8F start_blocking_speech` | 1 | `0941` | **Reproduced.** The encounter egg at (2600, 2603, 0) invokes `0608` event 3, which requests track 13 through `0941`. It stops at `0941:0007` before the subsequent dialogue. This egg is one-shot and Java marks it hatched on enqueue. |
| `75 run_endgame` | 2 | `0303`, `06DC` | **Reproduced both ways.** The Black Gate egg at (2601, 2594, 1) requests the false outcome and fails at `06DC:000D`. Rudyom's wand with a controlled gate target and clear checks requests the true outcome and fails at `0303:00BC`. [Exult handles the outcome, credits and exit][ending]. |
| `83 UNKNOWN` | 1 | `060E` | **Reproduced by direct event 4.** The first death phase stops at `060E:002D` before the delayed continuation. Exult's [unknown handler][unknown] simply returns. Treat this one ID as a compatibility no-op, keeping diagnostics for other unknown IDs. |
| `73 restart_game` | 1 | `060E` | The later internal callback checks flag `0057`. The early-death branch requests a [restart before leaving Trinsic][restart]. The normal Java death flow currently bypasses this whole function. |
| `4F display_area` | 3 | `02D9`, `02F8`, `0302` | **Reproduced** with a quality-1 crystal ball at `02D9:0106`. Also used by a particular gem frame and the orrery viewer. Exult provides a [remote area view][area]. |
| `94 view_tile` | 1 | `0302` | **Reproduced** at `0302:001D`. Outside a magic storm the orrery viewer requests a view, then calls `06E1` and `4F`. The existing room-entry orrery update is a separate path. |
| `56 stop_time` | 2 | `0687`, `06BE` | **Reproduced** by entering Time Stop's internal callback at `0687:005A`. The spellbook blocks the initial cast. No initial type-5 egg points directly to `06BE`. [Exult measures duration in quarter-seconds][stop]. |
| `7A call_guards` | 2 | `0626`, `08FA` | Destruction and ownership checks can request guards. Java's food-target wrapper explicitly suppresses this request for food. Normal dispatch has no guard response. |
| `7C attack_avatar` | 3 | `0625` | [Exult assigns the arrest routine][arrest] to a guard. The three hostile branches need [guard and attack behavior][guards] plus a route into the routine. No direct `CALL`/`CALLE` to `0625` was found. |
| `91 reset_conv_face` | 1 | `08F8` | Conditional after a purchase where someone other than the Avatar received goods. `2C` currently returns only the Avatar or an empty list. Fix [party distribution][distribution] and [portrait reset][reset] together. The script removes payment before this reset. |

## Scripts the engine bypasses or only partly implements

### World events and progression

- **Avatar death.** [Exult's actor death handler][die] uses [BG avatar metadata][death] to invoke `060E` with event 4. Java [applies damage][world], [pauses simulation][sim] while the Avatar is dead and offers F3/F9 in [GameScreen][screen]. Simply adding `73` and `83` would leave the delayed recovery callback unable to run while paused. Test deaths before and after flag `0057`, with and without a dead companion.
- **Gate routing.** [EggActivation][eggs] skips shapes 776 and 777. [Moongates][gates] selects ten of the nineteen type-5 records on those shapes. It handles nine `06DB` gates and the quality-20 `06F9` exit. The nine below have no ordinary walking route through either handler. Some have non-travel effects. Route only the unclaimed records back to egg activation and test against double triggering.
- **Destination changes.** `0500` writes flag `0134` and `0823` reads it. `Moongates` clones the flag array at construction. Toggling the live byte in the probe left the quality-7 destination at Moonglow. Rebuilding it yielded Spirituality. The direct movement path also bypasses `06DB → 0824`, including a conditional damage branch, audio, fade and scheduled follow-up.
- **Equipment events.** [Exult sends events 5 and 6][gear] for [selected shapes][gearlist]. [Inventory.ready/unready][inventory] change slots without dispatching those events. A real Java equip of a synthetic regeneration ring (298) scheduled nothing. Explicit `012A` event 5 scheduled it. Removing it left that task active until event 6 cancelled it. The data also tests event 5 in `0128`, `0152` and `02BD`. Java derives invisibility and protection for worn rings 296 and 297 directly and handles torches separately. Check both paths before adding hooks to avoid duplicate effects.
- **Winches.** [ItemInteraction][items] routes shapes 949 and 950 to [PortcullisInteraction][winch]. Their original functions `03B5` and `03B6` call `083E`, which includes a path request and a Trinsic password flag (`003D`) check. A mechanically working gate can still skip story conditions.
- **Egg lifecycle.** In Java, `trigger` enqueues the event then marks the egg hatched. A session error can consume a one-shot encounter. [Exult's usecode egg][exegg] distinguishes forced synchronous activation and deferred activation and can schedule removal. Include failed callbacks and save/reload in trigger tests.

| Skipped function | Shape | Qualities | Locations (x, y), all at lift 0 | Observed script behavior |
|---|---:|---|---|---|
| `06BC` | 776 | 20 | (2236, 1684), (2262, 1684) | Searches nearby actors and changes non-party state. |
| `06CF` | 776 | 21 | (537, 1126) | Checks a flag and party items before conditional movement. |
| `06F9` | 777 | 1 through 6 | (2184, 1497), (2203, 1497), (2169, 1633), (2465, 1668), (2217, 1633), (2313, 1474) | Branches on gate quality and story flags. Can move objects and change world state. |

### Spellbook restrictions

[SpellCatalog.supported][spells] and [SpellCasting.blocked][casting] explicitly gate these 14 functions. Of them, only Time Stop directly calls a missing intrinsic. The other 13 still need target, callback, field lifetime, damage and resource tests. Three disabled spells (`066B`, `0672`, `067A`) are also referenced by weapon shapes 75, 81 and 82 respectively. Weapon callbacks have their own event path.

| Function | Spell | Function | Spell |
|---|---|---|---|
| `066A` | Dispel Field | `0676` | Sleep Field |
| `066B` | Explosion | `0677` | Tremor |
| `066E` | Fire Field | `067A` | Delayed Blast |
| `0672` | Fire Ring | `067B` | Energy Field |
| `0673` | Flame Strike | `067C` | Energy Mist |
| `0674` | Magic Storm | `0686` | Swordstrike |
| `0675` | Poison Field | `0687` | Time Stop |

### Existing handlers with different behavior

| Area | Finding and test to add |
|---|---|
| Speech | `74` always returns zero and `69` always returns −1. `0940` falls back to `0614`, whose branches require the requested track. Enabling the individual flag conditions for `06D7`, `06D8` and `06D9` produced an identical first response for tracks 5, 3 and 4. Java also skips 25 type-4 voice eggs and discards scheduled speech command `56`. Share track state across these routes and `8F`. Verify text fallback and blocking/resume even with audio disabled. See [Exult speech][speech] and [voice eggs][voice]. |
| Camera and faces | Intrinsic `92` has four sites. `0637` and `063F` pass the Avatar, which Java accepts as a no-op. `0378` and `062C` pass variables. A non-Avatar target throws. [Exult follows an actor or centers on an object and activates cached eggs][camera]. `04` ignores portrait removal at 439 sites. `96` always returns “a” at 11 sites. Test multi-speaker conversation state and vowel-initial item names. |
| Party inventory | `2C` has 119 sites. Java attempts the entire addition on the Avatar and reports only that recipient. Exult distributes across party members. Test a full Avatar pack with room on a companion, purchase quantities, payment and `08F8`. |
| Object lifetime and searches | `24/25/26/36` share one `lastCreated` slot. [Exult stacks creations and detaches objects][created] and [pops successful gifts][give]. Test nested creation, a failed transfer and save/reload. For `35` (280 sites), Java scans its lists, while [Exult resolves outer containers and sorts matches][nearby]. Test searches from a carried item and ties. |
| Sound, lighting and feedback | `86` shares the ordinary sound path, losing the [sound's object anchor][sound]. `82/84` return immediately because the port derives lighting and palette elsewhere. [Exult updates them explicitly][lighting]. `6A` always issues the same reachability message. These are approximations. `70` has two sites despite its “unused” Java comment. Exult also labels it unknown. |
| VM semantics | Java initializes locals to zero and treats a scalar as a one-element list. [Exult skips an undefined loop source][loop]. Java `POPF` stores a byte, while [Exult normalizes to boolean][popf]. Java `CALLE` passes a raw stack value while [Exult resolves a caller][calle] and [inherits the parent on null][calls]. These are source-level differences. Their gameplay impact needs focused tests. |
| Timed commands | [UsecodeScheduler][scheduler] consumes `2C finish` as a marker (35 literal occurrences). [Exult can finish pending scripts during a purge][purge]. Scheduled `49 set_egg` has no Java case and was absent from recovered literals. [Exult suppresses a BG recursive delay][delay] for `06F7` and [defers `06FB` while faded][faded]. Inspect these paths before changing timing. |

Keep the number spaces separate. For example, VM opcode `02` iterates an array, intrinsic `02` schedules a delayed script, and scheduled command `02` is a no-op. Similarly, intrinsic `56` stops time while command `56` plays speech.

### Intentional Java adaptations

The loader patches `0922` at code offset `0029` in memory, changing the training fee comparison from greater-than to greater-than-or-equal when the expected byte pattern matches. The VM also intercepts the book lookup in `0923/0924` to let the player choose among spellbooks. [UsecodeWorld][world] supplies preselected targets for food, keys and fountains. [UsecodeScheduler][scheduler] adapts spell casters, weapon targets and telekinesis. These can be deliberate port choices. Keep regression tests separate from strict Exult comparisons.

## Recommended order

1. **Restore the endgame path.** Preserve speech track state, support `8F` with a text fallback and resume the encounter. Implement both `75` outcomes. Verify the encounter, wand and gate from a saved world, including retry behavior after an interrupted one-shot event.
2. **Restore progression and recovery.** Route the nine skipped gates, read live flags, test winch conditions, and wire the Avatar death sequence including its delayed callback, `83` and `73`. Verify party position and state after reload.
3. **Wire equipment and transactions.** Test equipping, replacing and removing the regeneration ring. Pair `91` with `2C` and test merchant payment exactly once. Exercise ownership, guard calls and arrest through actual gameplay entry points.
4. **Complete views and magic.** Cover `94`, `4F` and `92` together. Enable each remaining spell only after exercising its normal cast and any weapon callback. Test time stop separately from pausing the whole game.
5. **Trace remaining scripts.** Log function, instruction offset, event, caller shape, intrinsic or command, and outcome at runtime. Start with the 156 unresolved scheduling sites and compare branch-sensitive cases with the pinned Exult source.

## Reproduce

Run from the project root with a JDK, Maven and Node. I used JDK 23, Maven bundled with NetBeans 24 and Node 24. The two audit utilities use local inputs and print metadata only. The Java probe needs the project's compiled classes. The Node scanner has no package dependencies.

```powershell
mvn test
node tools/usecode-audit.mjs D:/ultima/ULTIMA7/STATIC D:/work/exult
node tools/usecode-audit.mjs D:/ultima/ULTIMA7/STATIC D:/work/exult --functions > target/usecode-functions.csv
javac --release 13 -proc:none -cp target/classes -d target/audit-classes tools/UsecodeDataAudit.java
java -cp "target/classes;target/audit-classes;$HOME/.m2/repository/com/badlogicgames/gdx/gdx/1.14.0/gdx-1.14.0.jar" ultima7.UsecodeDataAudit D:/ultima/ULTIMA7/STATIC
mvn "-Dultima7.traceUsecode=true" test *> target/usecode.log
mvn "-Dtest=UsecodeScheduleAudit" "-Dultima7.traceUsecode=true" test *> target/probes.log
Get-Content target/usecode.log,target/probes.log | Set-Content target/cumulative.log
node tools/usecode-audit.mjs D:/ultima/ULTIMA7/STATIC D:/work/exult --trace target/cumulative.log > target/usecode-trace.csv
```

- [The scanner](../tools/usecode-audit.mjs) reads the raw file before the training patch and identifies dispatch via Java switch labels and ranges. Review its patterns if dispatch is refactored. The CSV has one row per function, including callees, flags, direct and transitive missing actions, and unscanned schedules. Blank gap columns mean no missing case was found along those static call edges.
- [The Java probe](../tools/UsecodeDataAudit.java) uses the project's loaders, VM and world, with frame slots in place of pixels and no terrain, rendering, live simulation or ticking. It invokes selected events directly, uses synthetic items for the viewer, crystal ball, wand, gate target and ring, and changes flags only on in-memory copies. It reports current failures without treating those failures as expected behavior for future implementations.
- The follow-up offline Maven run passed 469 tests with no failures, errors or skips. The original run passed 471. Five development or duplicate tests were removed and three new spell and recovery tests were added. Existing integration tests now also check a companion purchase, resurrection with a fallen companion, guard surrender and both endings.
- Some existing [conversation][conversationtest], [reading][readingtest] and [sign][signtest] fixtures use sibling `GAMEDAT/FLAGINIT`, which differed from the archive in six bytes here. The audit probes start with `STATIC/INITGAME.DAT`. The [gate test][gatetest] checks ten direct destinations and the Java probe checks the other nine routes.
- The optional JVM property `-Dultima7.traceUsecode=true` also works during gameplay. The trace goes to standard error and reports function + opcode offset in hex, event and caller shape in decimal, intrinsic or scheduled command and result. Scheduled indices are array offsets. The CSV counts calls and successful schedules, then lists distinct observed commands in hex. Empty command cells mean none were observed.
- The scanner targets the 16-bit BG format. [Exult also accepts extended records][extended]. No extended records were present here. Serpent Isle, mods, patch overlays, exhaustive conversation paths, media playback and full-game equivalence are outside this result.

[vm]: ../src/main/java/ultima7/Usecode.java
[sim]: ../src/main/java/ultima7/NpcSimulation.java#L708-L712
[events]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucmachine.h#L74-L86
[entry]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/usefuns.h#L23-L32
[world]: ../src/main/java/ultima7/UsecodeWorld.java
[scheduler]: ../src/main/java/ultima7/UsecodeScheduler.java
[screen]: ../src/main/java/ultima7/GameScreen.java
[loader]: ../src/main/java/ultima7/GameDataLoader.java
[npc]: ../src/main/java/ultima7/NpcLoader.java
[eggs]: ../src/main/java/ultima7/EggActivation.java
[equip]: ../src/main/java/ultima7/Equipment.java
[panel]: ../src/main/java/ultima7/ConversationPanel.java
[save]: ../src/main/java/ultima7/SaveGame.java
[gates]: ../src/main/java/ultima7/Moongates.java
[inventory]: ../src/main/java/ultima7/Inventory.java
[winch]: ../src/main/java/ultima7/PortcullisInteraction.java
[items]: ../src/main/java/ultima7/ItemInteraction.java
[spells]: ../src/main/java/ultima7/SpellCatalog.java
[casting]: ../src/main/java/ultima7/SpellCasting.java
[conversationtest]: ../src/test/java/ultima7/OriginalConversationTest.java
[readingtest]: ../src/test/java/ultima7/ReadingTest.java
[signtest]: ../src/test/java/ultima7/SignTest.java
[gatetest]: ../src/test/java/ultima7/OriginalGameDataTest.java
[exult]: https://github.com/exult/exult/tree/2326d68dceb10839f2c63f01493736df2953e840
[identity]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/gamemgr/modmgr.cc#L509-L520
[bg]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/bgintrinsics.h
[actorio]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/actorio.cc#L105-L115
[ending]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L2867-L2879
[unknown]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L102-L106
[restart]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L2477-L2483
[area]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L1792
[stop]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L2046-L2052
[arrest]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/schedule.cc#L1709
[guards]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L2947-L2966
[distribution]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L1219-L1250
[reset]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L3474-L3480
[die]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/actors.cc#L4849-L4865
[death]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/data/bg/avatar_data.txt#L66-L74
[gear]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/actors.cc#L3535-L3546
[gearlist]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/data/bg/shape_info.txt#L274-L302
[exegg]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/objs/egg.cc#L353-L410
[speech]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L3157-L3170
[voice]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/objs/egg.cc#L281-L292
[camera]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L3273-L3320
[created]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L742-L786
[give]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L1158-L1177
[nearby]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L981-L1023
[sound]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L3351-L3362
[lighting]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L3964-L3990
[loop]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L2410-L2427
[popf]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L2631-L2641
[calle]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L2745-L2756
[calls]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucinternal.cc#L224-L248
[purge]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucsched.cc#L259-L282
[delay]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/intrinsics.cc#L126-L139
[faded]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucsched.cc#L586-L613
[extended]: https://github.com/exult/exult/blob/2326d68dceb10839f2c63f01493736df2953e840/usecode/ucfunction.cc#L37-L57
