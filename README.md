# The Ore Exchange

What if mining, jumping, and opening doors were premium features? The Ore Exchange turns everyday Minecraft abilities into upgrades you buy with resources you gather in-game. Spend your trial uses wisely, trade your first haul for credits, and decide which abilities to unlock first.

## How to play

1. **Use your free trials.** Feel free to jump and mine, but remember it's limited!
2. **Trade resources for credits.** Open `/premium` and click **Deposit Resources** to preview the value of all eligible resources in your inventory. Click again to confirm the deposit. The exchange accepts raw ores, ingots, gems, and other resources.
3. **Buy unlocks.** Regain the rights to Mining, Opening Doors, Chests, and more!
4. **Work through the shop tiers.** Start in Survival, then unlock Comfort and Luxury as you progress. Use `/premium status` to see what you own, what’s still locked, and how many trial uses you have left.

All purchases use in-game credits. Players start with all nine hotbar slots and ten hearts. One Armor Licence unlocks all four armor slots. Server operators can lock extra hotbar slots, lock full health behind the Extended Vitality Plan, or sell armor slots individually.

## Installation

Install the mod and Fabric API in your Fabric server’s `mods` folder or in your Fabric profile for singleplayer.

- Minecraft Java Edition 26.3
- Java 25
- Fabric Loader 0.20.1 or later
- Fabric API 0.166.2 or later for Minecraft 26.3

## Player commands

| Command | What it does |
| --- | --- |
| `/premium` | Open The Ore Exchange. |
| `/premium store` | Open the same shop. |
| `/premium status` | Show your balance, unlocks, and remaining trial uses. |
| `/premium balance` | Show your credit balance. |
| `/premium rates` | List accepted resources and their credit values. |

## Operator commands

These commands require operator level 2 or higher. Angle brackets indicate required arguments. Square brackets indicate optional arguments.

| Command | What it does |
| --- | --- |
| `/premium config` | Show current settings and clickable controls. |
| `/premium config feature <feature> locked` | Require players to unlock a feature after its trial runs out. |
| `/premium config feature <feature> free` | Make a feature available by default. |
| `/premium config trial <feature> <uses>` | Set a feature’s trial allowance. Use `0` to disable the trial. |
| `/premium config armor bundled` | Sell access to all four armor slots as one purchase. |
| `/premium config armor separate` | Sell access to each armor slot individually. |
| `/premium config hotbar locked` | Make extra hotbar slots purchasable. |
| `/premium config hotbar free` | Give players all nine hotbar slots by default. |
| `/premium config reload` | Reload settings from `config/premiumcraft.json`. |
| `/premium difficulty` | Show the current shop price multiplier. |
| `/premium difficulty <multiplier>` | Set the shop price multiplier between `0.05` and `10.0`. |
| `/premium credits <player> <amount>` | Set an online player’s balance to a nonnegative amount. |
| `/premium refund [player]` | Grant all unlocks and reset trial usage without changing the credit balance. Omit the player to apply it to yourself. |
| `/premium relock [player]` | Revoke purchased unlocks. Omit the player to apply it to yourself. |

### Configuration examples

| Goal | Command |
| --- | --- |
| Let everyone open doors from the start | `/premium config feature doors free` |
| Give players 30 trial jumps | `/premium config trial jumping 30` |
| Make full health a purchase | `/premium config feature vitality locked` |
| Cut shop prices in half | `/premium difficulty 0.5` |

For settings such as individual prices, starting credits, and operator bypass, edit `config/premiumcraft.json` and run `/premium config reload`. Set `preset` to `custom` when assigning your own price multiplier in the file.

Operators bypass the locks by default. Set `exemptOperators` to `false` in the config and reload if you want operators to play under the same rules.

## License

CC0-1.0
