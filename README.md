# Bedrock Minimap

A minimap and a full world map with waypoints for Bedrock players on a Fabric server with Geyser.

Qualities: Low (31x31), Normal (61x61), Medium (82x82, meant for PS5) and High (122x122).

## Install

1. Put the jar from [Releases](../../releases) into the server's `mods` folder, next to Fabric API and Geyser-Fabric.
2. Put the `.mcpack` into `config/Geyser-Fabric/packs`.
3. Restart the server.

Made for Minecraft 26.4.1.

## Commands

- `/minimap` turns the minimap on or off
- `/minimap cus` opens its settings: side, zoom, quality, shape, waypoints and faces
- `/map` opens the world map, and `/map cus` its quality

## Build

Needs Java 25. Put a Geyser-Fabric jar into `libs`, then run `./gradlew build`. The mod ends up in `build/libs`.

`pack` is the resource pack. To make the `.mcpack`, zip what is inside that folder. The scripts in `tools` generated it. They read Minecraft's own files and have fixed paths in them, so they need changing before they run anywhere else.

## License

[GPL 3.0](LICENSE). See [NOTICE](NOTICE) for what it doesn't cover.
