# Black Gate usecode audit

**The port decodes the entire installed usecode program. Both endings currently fail.** Direct Java probes reproduced failures in the encounter's blocking speech and both calls to the endgame action. Other scripts miss the events that would start them, including the regeneration ring and nine gate triggers.

Usecode is the game's compiled scripting language. A **function** contains a script. An **event** tells it why it was called. The port's usecode virtual machine (VM) executes each instruction, or **opcode**. When the script needs the engine to move the party or play speech, it calls a numbered service called an **intrinsic**. An **egg** is a world trigger that can start a script when its conditions are met.

This audit covers Java revision `6f49b42` and `D:/ultima/ULTIMA7/STATIC`. The `IDENTITY` member of `INITGAME.DAT` is `FORGE`, which [Exult identifies as The Black Gate with Forge of Virtue][identity]. The reference is the clean local checkout of [exult/exult at 2326d68][exult]. I compared source behavior and ran Java probes. I did not play through the story or execute Exult side by side.

See the [complete inventory](usecode-inventory.md) for the hash, all opcodes, intrinsic counts, missing call sites and recovered scheduled commands. Function IDs, action IDs and code offsets below are hexadecimal. Shape numbers, event numbers and map coordinates are decimal.

## What is implemented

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
java -cp "target/classes;target/audit-classes" ultima7.UsecodeDataAudit D:/ultima/ULTIMA7/STATIC
```

- [The scanner](../tools/usecode-audit.mjs) reads the raw file before the training patch and identifies dispatch via Java switch labels and ranges. Review its patterns if dispatch is refactored. The CSV has one row per function, including callees, flags, direct and transitive missing actions, and unscanned schedules. Blank gap columns mean no missing case was found along those static call edges.
- [The Java probe](../tools/UsecodeDataAudit.java) uses the project's loaders, VM and world, with frame slots in place of pixels and no terrain, rendering, live simulation or ticking. It invokes selected events directly, uses synthetic items for the viewer, crystal ball, wand, gate target and ring, and changes flags only on in-memory copies. It reports current failures without treating those failures as expected behavior for future implementations.
- The full offline Maven run passed **471 tests, zero failures, errors or skips**. Some existing [conversation][conversationtest], [reading][readingtest] and [sign][signtest] fixtures use sibling `GAMEDAT/FLAGINIT`, which differed from the archive in six bytes here. The audit probes start with `STATIC/INITGAME.DAT`. The [existing gate test][gatetest] checks ten destinations, leaving the other nine outside its assertions.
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
