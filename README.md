u7-java
=========

Tinkering with re-creating Ultima 7 maps and shapes from source files of U7 game.

Based on tech information from the Exult project.

The loader reads game data from an external Ultima VII installation at `D:/ultima/ULTIMA7/STATIC` and `D:/ultima/ULTIMA7/GAMEDAT`.

### Combat audio

Combat selects effects from the Black Gate WEAPONS.DAT and MONSTERS.DAT records and renders them directly from `STATIC/ADLIBSFX.DAT`. The game caches the sounds in memory when the game screen loads. Missing sound data leaves combat silent. Music and Effects have separate volume sliders. Release the Effects slider to preview a swing.

The effect format follows the [Black Gate AdLib driver](https://github.com/Kitrinx/Ultima7_Decomp/blob/cac22136a3920e2f2ad74fead4f315ea53651fe4/ultima7-modern/game/blackgate/sound/drv/adlib.cpp). The OPL emulator is Robson Cozendey's [OPL3.java from JavaMod](https://github.com/quippy-git/javamod/blob/2fa27eff4a1159c591233f692cda53e1f5fda611/source/de/quippy/opl3/OPL3.java), included as source under [LGPL 2.1 or later](src/main/resources/META-INF/licenses/LGPL-2.1.txt).
