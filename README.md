# WardenCityEvent

Paper plugin for Minecraft 1.21.11. Java 21 required.

## Build
Run `gradle clean build`. The plugin JAR is created in `build/libs/`.
GitHub Actions also builds the JAR on every push to `main`.

## Install
1. Download the `WardenCityEvent` artifact from the successful GitHub Actions run.
2. Put the JAR in the server's `plugins` folder.
3. Restart the server.

## First setup
1. Stand at the first corner and look at a block: `/warden pos1`.
2. Stand at the opposite corner: `/warden pos2`.
3. Run `/warden create`.
4. Look at each chest inside the region and run `/warden chest add`.
5. Hold an item and run `/warden add 100 1 2` to add it to the loot table.
6. Open `/warden gui` to view and remove loot entries.

## Commands
- `/warden help`
- `/warden pos1`, `/warden pos2`, `/warden create`
- `/warden chest add|remove|list`
- `/warden gui`
- `/warden add <chance> [min] [max]`
- `/warden remove <id>`
- `/warden cooldown <seconds>`
- `/warden rolls <min> <max>`
- `/warden info`
- `/warden reload`

## Permissions
- `wardencity.admin` — admin commands (default: op)
- `wardencity.use` — use registered event chests (default: true)

## Notes
Cooldown is personal per player and per registered chest. Default cooldown is 900 seconds.
Settings are stored in `plugins/WardenCityEvent/config.yml`; cooldowns are stored in `data.yml`.
