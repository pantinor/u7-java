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

The loader reads game data from an external Ultima VII installation at
`D:/ultima/ULTIMA7/STATIC` and `D:/ultima/ULTIMA7/GAMEDAT`. Adjust `STATICDIR` and
`GAMEDATDIR` in `Constants.java` if your installation is elsewhere. Game data is
not included in the project or JAR. The `GAMEDAT` files provide the initial
placed-object snapshot used by this viewer.
