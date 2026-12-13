# The Ore Exchange

Trade ores and other resources for credits, then use those credits to unlock everyday Minecraft abilities. Start with free trials for actions like mining and jumping. Open the shop with `/premium` to see what you can buy next.

The default setup starts players with nine hotbar slots and ten hearts. A single purchase unlocks all four armor slots. The economy uses in-game resources.

## Installation

- Minecraft Java Edition 26.3 and Java 25
- Fabric Loader 0.20.1 or later
- Fabric API 0.166.2+26.3 or later
- Install the mod JAR in your Fabric server or singleplayer profile

## Commands

| Command | Purpose |
|---|---|
| `/premium` | Open the exchange |
| `/premium status` | Check unlocks and trials |
| `/premium balance` | Check credits |
| `/premium rates` | See exchange rates |
| `/premium config` | Open operator controls for feature locks, trials, hotbar access, and armor bundling |
| `/premium config reload` | Reload settings after an operator edits the config file |
| `/premium difficulty [multiplier]` | View or change prices as an operator |

Vertical Mobility starts with 20 trial jumps. Each trial jump shows the remaining uses, and the last shows the expiration notice.

Settings and player data retain their existing filenames, `config/premiumcraft.json` and `config/premiumcraft-accounts.json`. The internal mod ID remains `premiumcraft`.

## License

MIT.
