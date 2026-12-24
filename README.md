# Elements Of Gems

## 1. Build the plugin (once)
Easiest, no installs: make a free GitHub repository, upload the CONTENTS of this folder
(including the hidden .github folder), open the Actions tab, run "build", download the ElementsOfGems artifact.
Or with Java 21 and Maven installed: `mvn package` -> target/ElementsOfGems.jar

## 2. Install
- Run a Paper 1.21.11 server (Java 21) and put ElementsOfGems.jar in /plugins, then restart.
- Each friend puts ElementsOfGems.zip in their resourcepacks folder and enables it.
  (Or host the zip at a direct download link and set `resource-pack=` in server.properties.)

## 3. The G key
Plugins cannot detect new keys. Each player goes to Options > Controls > Key Binds and sets
"Swap Item With Offhand" to G. Hold your gem and press G.

## Rules
- Start: 1 dust. Kill a player: +1. Killed by a player: -1. Below 1: banned.
- Ultimate: needs 5 dust and 100 damage dealt (1 heart = 2 damage).
- Settings: plugins/ElementsOfGems/config.yml

## Admin (op)
/gem set <player> <earth|water|air|fire|lightning|ice>
/gem dust <player> <amount>
/gem charge <player>
Unban: /pardon <name> (they return with the starting dust)
