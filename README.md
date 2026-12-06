u7-java
=========

Tinkering with re-creating Ultima 7 maps and shapes from source files of U7 game.  Based on tech information from the Exult project.

Hold the right mouse button inside the map to walk toward the pointer. The original
eight-direction walking cursors are loaded from `POINTERS.SHP`. Arrow keys also move
the red marker. Walking checks terrain, solid object footprints, lift, and headroom;
it allows a one-lift step up or down and does not cut diagonally through walls.

Press **E** near a standard hinged door to open or close it. Locked and magically
locked doors stay locked and show a message. Doors cannot close through the walker
or solid objects. Special doors such as portcullises require their game mechanisms.

Double-click a nearby gate winch with the left mouse button to raise or lower its
linked portcullis.

Hold **P** to peek at a popup overview centered on the walker, zoomed out 4x
(four times the normal map width and height). Release **P** to close it. Walking
and map interactions are suspended while peeking. The overview uses the same
roof cutaways and cave masking as the normal view.

Press **G** to choose a destination using radio buttons: all **10 moongates** and
**21 cheat destinations** (including the cheat-room entrance). The cheat list
scrolls. Selecting a location fills in its coordinates and uses its correct
lift; moongate presets place you beside the gate. Select **Manual coordinates**
or edit X/Y to teleport to ground level, with whole numbers from **0 to 3071**.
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
`D:/ultima/ULTIMA7/STATIC` and `D:/ultima/ULTIMA7/GAMEDAT`. Adjust `STATICDIR` and
`GAMEDATDIR` in `Constants.java` if your installation is elsewhere. Game data is
not included in the project or JAR. The `GAMEDAT` files provide the initial
placed-object snapshot used by this viewer.
