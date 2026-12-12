u7-java
=========

Tinkering with re-creating Ultima 7 maps and shapes from source files of U7 game.  Based on tech information from the Exult project.

The skin generates its fonts from the three bundled TTF files: **Cinzel** for
window titles, **Alegreya Sans Regular** for body and map text, and **Alegreya Sans
Medium** for buttons, coordinate fields and section headings. Map text has its
own font instance and black label style. The asset manager loads the skin and
atlas from the classpath and disposes their fonts and textures at shutdown.

The frame and right panel are drawn in code. The map remains **768x768** at
**(32, 80)**; the right panel extends to the current window's right and top
margins when the window is resized.

Characters and creatures are placed from the original `NPC.DAT` member of
`STATIC/INITGAME.DAT`, using their starting tile, lift, shape and facing/pose.
Unused and dead roster slots are excluded. Characters share the normal sprite
ordering, roof cutaways, cave masking, collision and peek rendering. Reflected
poses use the original diagonal reflection. The Avatar is controlled by the
player and replaces the former red marker.

NPC daily timetables come from the original `STATIC/SCHEDULE.DAT`. One persistent
LibGDX action drives a shared simulation clock (initially 06:00, five real seconds
per game minute), a queue of due NPC actions, and resumable A* searches. Searches
share a per-frame node budget; only nearby NPCs receive detailed movement updates.
Distant schedule travel reconciles positions outside the active area. Existing
opening-scene **wait** schedules are preserved.

Joined companions follow at the Avatar's stepping rate and speed up slightly
when falling behind. Spacing follows party join order rather than NPC number;
the first companions aim to remain about two tiles away. Clear routes use direct
collision-checked steps, while blocked routes use the shared pathfinding budget.
Followers update their target when the Avatar turns and resume immediately after
finishing a route instead of pausing like NPCs performing ordinary activities.

NPCs travel to their scheduled locations, pace, loiter, wander, follow, use chairs
and beds, and follow patrol markers. Walking uses the original directional frames
and NPC step/stand/step/stand cycle, with diagonal reflection and a standing pose
on arrival. Steps recheck collision, lift, footprint and diagonal corners; ordinary
unlocked doors can be opened, while locked doors remain obstacles. Visible failed
routes retry without teleporting through walls. Usecode schedule and party changes
control the same runtime; conversation time queries use its clock. Dialogs, the
cloth map, peek, dragging and app suspension pause both NPC actions and game time.

Occupations currently approach work furniture and perform activity poses; full
crafting/food production, theft, combat, scripted special activities and patrol
marker usecode effects are not implemented. Equipped-item overlays, encounter-egg
creatures, and saving the simulation state also remain unimplemented.

Hover over a visible character to display their name. **Left-click** them to
converse in the **right side panel**, leaving the map viewport in
place. Dialogue and portraits come from `STATIC/USECODE` and `STATIC/FACES.VGA`.
Use the topic buttons or **1–9**, **Enter/Space** to continue, and **Esc/Close**
to leave. New responses automatically scroll the transcript to the latest line;
older text and long topic lists can also be scrolled manually. Walking and
map interactions pause while talking. The panel uses the existing skin fonts.

The conversation interpreter follows [Exult's Usecode semantics](https://github.com/exult/exult/tree/master/usecode),
including branching, nested calls, topic stacks, numeric prompts and NPC/global
flags. Inventory checks, item transfers and rewards use the actual carried
items shared with the inventory popup. Conversation state lasts
for the running session; original game files are never written. Game actions
outside the implemented intrinsics stop with an explicit message, so this is
not yet a complete quest, combat or cutscene engine. Dialogue regression tests
use the installed original data and short reference phrases from the
[Ultima VII transcript](https://wiki.ultimacodex.com/wiki/Ultima_VII_transcript).

Hover over a map object to see its original `TEXT.FLX` name, including quantity
and frame-specific names for food, reagents and other items. Drag a movable
item with the left mouse button onto the Avatar's visible sprite and release
to pick it up. Releasing elsewhere or pressing **Esc** cancels the drag. Fixed
scenery and zero-weight objects cannot be picked up; carrying capacity follows
the original weight data and twice the Avatar's strength in stones.

Press **I** to open the inventory popup; **I**, **Esc** or **Close** closes it.
It includes the original Black Gate character gump from `GUMPS.VGA`, readied gear,
backpack contents and newly collected objects. Plain selectable rows are grouped
as readied or carried; the selected row changes tint. Item details and the Drop
button appear beneath the gump. Select an item to inspect its quantity, weight,
protection or weapon damage. A live **Armor** total beneath the gump sums protection
from readied equipment using Exult's armor slots. Equipment data comes from `READY.DAT`, `ARMOR.DAT` and
`WEAPONS.DAT`, following Exult's slot numbering and shared-slot rules.

Double-click equipment to ready or unready it, or drag it onto a gump slot.
Drag an item onto a bag/container row to store it there, or onto **Carried** or the
Avatar's gump body to move it to the main carrying inventory. Dropping an ordinary
item onto the readied backpack stores it inside. Double-click a nearby world bag
or chest to show its contents alongside the inventory; drag items between either
side, including nested bags. Container targets highlight while dragging. Transfers
preserve the same objects and quantities, check carrying weight and container
volume, reject containment cycles, and leave the source unchanged on failure.
Locked chests and sealed boxes cannot be opened or accessed.

Double-click ordinary books (shape 642) and scrolls (797), in the world or inventory,
to read their original `USECODE` text. Item quality selects the document, and book
mode captures the original text and formatting rather than displaying dialogue.
The reader uses the original `GUMPS.VGA` book (32) or scroll (55), existing UI
fonts, two-page book spreads or a single scroll page, and previous/next controls.
Click or press **Right**, **Enter** or **Space** to advance; **Left** returns to the
previous spread and **Esc** closes. Reading pauses the simulation, fits the window,
and returns to the inventory if it was open. The special map book opens the cloth
map. Spellbooks and spell-casting scrolls have not been implemented.

Double-click signs (379), tombstones (715), and plaques (820) to display their
original `USECODE` inscriptions. The `display_runes` intrinsic selects wooden,
stone or brass artwork from `GUMPS.VGA` and supplies the ordered lines. Rune
ligatures are expanded to readable Latin text in the existing font, centered and
scaled to fit. Click, **Esc**, **Enter** or **Space** dismisses the sign
and resumes its script. Reading pauses NPCs and the clock and fits resized windows.
Decorative sign shapes without usecode have no reading action. The special plaque
with quality 48 runs a timed story sequence; that scripted interaction remains
unsupported rather than being replaced with ordinary sign text.

The cloth map is a usable-item exception: double-click it to view the original
`SPRITES.VGA` map in a centered overlay. Click or press **Esc**, **Enter** or
**Space** to return to inventory. As in Exult, a location marker appears only
when the party carries a sextant and the Avatar is outdoors; its placement uses
the original Black Gate map projection. The map pauses walking and fits the
window while preserving its aspect ratio and pixel art.

Readying into an occupied slot returns the previous item to carried inventory;
two-handed weapons and other items occupying multiple slots displace all
conflicting equipment. Starting garments and the backpack are readied initially.
Use **Drop** to place the selected item in a nearby clear space, or drag it out
onto the map. Placement checks the object's footprint, support and headroom;
failed or cancelled drops keep the item carried. Containers retain their contents.
The popup pauses walking and map interactions. Inventory state lasts for the
running session; save-game persistence and combat/equipment spell effects are
not implemented yet.

Hold the right mouse button inside the map to walk toward the pointer. The original
eight-direction walking cursors are loaded from `POINTERS.SHP`. Arrow keys also move
the Avatar. Walking checks terrain, solid object footprints, lift, and headroom;
it allows a one-lift step up or down and does not cut diagonally through walls.
Avatar facing and walking follow Exult's four directional sprite sets: each
successful step alternates the two walking poses, and stopping returns to the
standing pose. The Avatar shares normal world depth sorting and also appears
in peek view. Goto travel and moongates move the same actor between chunks.

Press **E** near a standard hinged door to open or close it. Locked and magically
locked doors stay locked and show a message. Doors cannot close through the walker
or solid objects. Special doors such as portcullises require their game mechanisms.

Double-click a nearby gate winch with the left mouse button to raise or lower its
linked portcullis.

Hold **P** to peek at a popup overview centered on the walker, zoomed out 4x
(four times the normal map width and height). Release **P** to close it. Walking
and map interactions are suspended while peeking. The overview uses the same
roof cutaways and cave masking as the normal view.

Press **G** to open the full-window goto view. The left side offers all **10 moongates** and
**21 cheat destinations** (including the cheat-room entrance). The cheat list
scrolls. Selecting a location fills in its coordinates and uses its correct
lift; moongate presets place you beside the gate. Select **Manual coordinates**
or edit X/Y to teleport to ground level, with whole numbers from **0 to 3071**.
The original cloth map fills the right side. Click it to select coordinates;
double-click the same point to teleport there at ground level. A white cross
marks the current position and a red cross marks the selected destination.
Press **Enter** or click **Teleport** to go; invalid input stays in the dialog
with an error. **Escape** or **Cancel** closes it without moving. Walking and
map interactions are suspended while the dialog is open.

Walk into a Britannian blue moongate to travel along the original Black Gate
route. The nine standard gates (including Spirituality) and the one-way Castle
of Fire exit are identified by their original IREG usecode triggers. Arrival
coordinates and lifts match the original `USECODE` tables. The saved `FLAGINIT`
Spirituality flag controls whether Skara Brae leads to Spirituality or Moonglow.
Travel clears walking input and prevents immediate repeat teleportation;
occupied arrival tiles use a nearby walkable tile. Puzzle gates with other
usecode functions remain separate mechanisms.

Moongate routing does not depend on moon phases in Ultima VII. This implements
travel for the map viewer; original random moongate injury, party animations,
and quest progression require the remaining game/usecode systems.

Roofs and upper floors cut away when the walker passes underneath solid overhead
geometry, using the first occupied level at least four lifts above the walker's
feet. They return when the walker leaves. Mountain faces remain visible; Black
Gate mountain caps additionally define dungeon coverage, with the surrounding
map masked in black while inside a cave. Cutaways do not change collision or
remove objects from the world.

The loader reads game data from an external Ultima VII installation at
`D:/ultima/ULTIMA7/STATIC` and `D:/ultima/ULTIMA7/GAMEDAT`. To use another installation, set the JVM properties
`-Dultima7.staticDir=...` and `-Dultima7.gameDatDir=...`. Game data is
not included in the project or JAR. The `GAMEDAT` files provide the initial
placed-object snapshot used by this viewer.
