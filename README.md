# TrioGang – Paper plugin source

Target: Paper for Minecraft Java Edition 1.21.11, Java 21.

## Build

1. Install JDK 21 and Gradle 8.10+.
2. Open this folder in a terminal.
3. Run `gradle build` (or `./gradlew build` if you add a Gradle wrapper).
4. The plugin JAR will be created at `build/libs/TrioGang-1.0.0.jar`.
5. Put the JAR in the Paper server's `plugins/` folder and restart the server.

The build needs internet access to download the Paper API from PaperMC's Maven repository.

## Commands (OP or console)

- `/TrioGang SMP start`
- `/TrioGang SMP stop`
- `/TrioGang SMP restart`
- `/TrioGang SMP Normal`
- `/TrioGang give <player> <normal|bronze|emerald|diamond|god>`

All custom maces are unbreakable and tagged with a PersistentDataContainer key. Player kill progression and repeat-kill timestamps are stored in `plugins/TrioGang/players.yml`.

## Notes

- GOD MACE requires four valid mace kills (Normal -> Bronze -> Emerald -> Diamond -> GOD).
- GOD Jump is configured in `config.yml`.
- Repeat kills of the same player are blocked for the configured anti-farm window.
- The plugin uses Paper's server name-ban list for the GOD MACE effect.
- Only main-hand TrioGang maces count as the killing weapon.
