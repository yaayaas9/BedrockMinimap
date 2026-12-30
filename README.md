# Bedrock Minimap

A minimap and a full world map with waypoints for Bedrock players on a Fabric server with Geyser.

Qualities: Low (31x31), Normal (61x61), Medium (82x82, meant for PS5) and High (122x122).

![The world map, with animals and fish on it](screenshots/world-map.png)

| Square | Round |
|---|---|
| ![The square minimap](screenshots/minimap-square.png) | ![The round minimap](screenshots/minimap-round.png) |

## Install

1. Put the jar from [Releases](../../releases) into the server's `mods` folder, next to Fabric API and Geyser-Fabric.
2. Restart the server.

There is no `.mcpack` to install since 0.19.0: the resource pack for Bedrock players is inside the jar. If you update from an older version, you can delete `Bedrock_Minimap.mcpack` from `config/Geyser-Fabric/packs`.

The older releases, up to 0.18.2, are still there. They need the `.mcpack` that comes with them.

Made for Minecraft 26.4.1.

## Commands

- `/minimap` turns the minimap on or off
- `/minimap cus` opens its settings: side, zoom, quality, shape, waypoints and faces
- `/map` opens the world map, and `/map cus` its quality

## Build

Needs Java 25. Put a Geyser-Fabric jar into `libs`, then run `./gradlew build`. The mod ends up in `build/libs`.

`pack` is the resource pack, and the build puts it into the mod. The scripts in `tools` generated it. They read Minecraft's own files and have fixed paths in them, so they need changing before they run anywhere else.

## License

[GPL 3.0](LICENSE). See [NOTICE](NOTICE) for what it doesn't cover.
