# ChatGames-Premium 2.0.9

The Christmas update, with a new game: Gift Drop. Nothing to change in your config files: the new game's settings, messages and rewards are added to your files on the first start. Gift Drop starts switched off, so you can set its rewards first: then set `enable: true` under `gift_drop` in games.yml (or try it any time with `/chatgames gift_drop`).

- **Gift Drop:** several gifts (3 to 5 by default) drop in one chat message. Each player can click one, each gift opens once, and each hides a prize tier drawn by chance: Common, Rare, Legendary, or Coal (worth no points, and it gives a lump of coal). Every opening is announced to the server, and at the end everyone sees what was left under the tree, including the Legendary nobody got to in time. Tiers, chances, points and rewards are all yours to change (games.yml `gift_drop.tiers`, rewards.yml `gift_drop.rewards.<tier>`). Start one with `/chatgames gift_drop [gifts]`; the permission is `chatgames.start.gift_drop`.
- **Only over the holidays:** once enabled, the rotation plays Gift Drop from December 15 to January 6 (`active-dates` in games.yml), then leaves it out until next December by itself. Remove the line to keep it all year: all of its Christmas wording is in messages.yml, so it can become a mystery box or a crate with text changes only. `active-dates` works on any chat game, for your own seasonal games.

# ChatGames-Premium 2.0.8

A small update that makes the plugin lighter on busy servers. Nothing to change in your config files.

- **Fewer database writes:** the autosave, every `/chatgames top` and `/chatgames fastest`, and each leaderboard refresh for placeholders used to save every online player, even players who hadn't played since the last save. Only players whose points, toggles, stats or times changed are written now, so a server with many players online and a few playing does a fraction of the database work. Nothing is saved less often: every change is still written the same way.
- **Lighter chat:** when no chat game or global game is running, chat messages are no longer cleaned up and checked for answers. Most of the chat on a server is skipped straight away.
- **Vanished players stay hidden:** tab completion of player names (`points`, `profile`, `toggle`, `remove`, the points commands, `challenges reset` and `streaks`) no longer suggests players you can't see, so it doesn't give away vanished staff. The console still gets every name.

# ChatGames-Premium 2.0.7

A small update for servers moving up from ChatGames Lite, with four fixes. Nothing to change in your config files.

- **Upgrading from ChatGames Lite:** on its first start next to a `plugins/ChatGames` folder (and with no `plugins/ChatGames-Premium` folder yet), Premium sets itself up from Lite. Every setting, message, word list, trivia question and reward you changed in Lite is carried over, and your players keep their points, toggles and sound settings. A Lite 1.2.1 folder works too: its points move over by player, and names that never joined this server get their points the first time they join. If that 1.2.1 server used `use-permission-toplay: true`, note that `chatgames.play` is given to every player by default (1.2.1 left it to operators), so everyone can play until you take it from the default group (with LuckPerms: `lp group default permission set chatgames.play false`); the console reminds you. Everything Lite doesn't have keeps Premium's default, so the Premium-only games start switched on. The Lite folder is only read, never changed. The console lists anything that couldn't be carried. Remove the Lite jar afterwards; while it is still there, Premium reminds you on every start.
- **Points kept for players still loading:** a player who won in the first moment after joining, while their data was still loading, could lose that win's points. They are kept now.
- **Item rewards only for the winner:** a reward line with "give" as its second word, like `[broadcast] give it up for %player%!`, or a give for another player, was handed out as an item to the winner. Only `[consolecmd] give %player% <item>` lines (or with the winner's name) are item rewards now; every other line runs as written.
- **Large rewards with a full inventory:** when a reward didn't fit in a full inventory, the rest was dropped as one oversized item, which 1.21+ and Folia servers fail to save (it vanished, with an error in the console). It now drops in normal stacks.
- **Symbol answers ending in a mark:** a Random round with `character_type: SYMBOLIC` whose answer ended in `.`, `!` or `?` (like `a7#.`) couldn't be won, because the allowance for one extra full stop, `!` or `?` also took the answer's own last mark. Typing the answer exactly wins now.

# ChatGames-Premium 2.0.6

A small update that makes number answers easier to type and keeps answers out of sight. Nothing to change in your config files.

- **Number answers accept thousands separators:** big answers in Math and Sequence, and any whole-number answer in your own word lists, can now be written the way players usually write numbers. For an answer of 3946833, `3,946,833`, `3.946.833`, `3'946'833` and `3 946 833` all win, as `3946833` still does. Only real groups of three digits count, with the same separator all the way through, so `1.5` is still a different answer from `15`.
- **Answers stay hidden:** with `cancel-message-when-winning` on (the default), a winning answer is hidden from chat so no one can copy it. Two kinds of message still gave the answer away, and now they're hidden too. One is the answer with the wrong capitals in a case-sensitive game: the player still gets the "check your capitalization" message, but others no longer see `diamond` when the answer is `Diamond`. The other is a winner typing the answer again while others are still guessing in a game with several winners.

# ChatGames-Premium 2.0.4

A small update with a fix for chat plugins. Nothing to change in your config files.

- **Answers work with chat plugins:** with chat plugins that colour or decorate messages (EssentialsX Chat, chat-colour plugins, resource-pack glyph plugins like Nexo), right answers were sometimes not recognised, because the plugin had added colour codes to the message before ChatGames read it. ChatGames now reads chat before other plugins change it, and ignores colour codes and invisible characters in answers. A player who types colour codes (`&bdiamond`) also still wins, and an answer that really has a `&` in it (`R&B`) still matches as typed.

# ChatGames-Premium 2.0.3

A small update with fixes and improvements. Nothing to change in your config files.

- **Reload names the broken file:** when `/chatgames reload` fails, the reply now lists each file that didn't load and the line and column where the YAML breaks, so staff in game can fix it without opening the console.
- **A broken config.yml no longer resets your settings:** before, a typo in config.yml made a reload quietly fall back to every default setting while saying it worked. Now config.yml keeps its previous values and is listed with the other broken files, the same as the rest.
- **Update notice once per version:** an admin is told about a new version the first time they join after it comes out, not every time they join. The mark is saved with their data, so a restart doesn't bring it back. The console still logs it.

# ChatGames-Premium 2.0.2

A small update with fixes and improvements. Nothing to change in your config files.

- **Accents don't matter:** answers ignore accents on letters, so `cafe` wins for `café` and `arana` for `araña`. Players don't need the accent keys of the config language. Marks that make a different word in other scripts (Japanese, Cyrillic) still count.
- **Friendlier answers:** one trailing `!` or `?` is now allowed, as one trailing full stop already was.
- **Better update notices:** the update check runs every 12 hours instead of only at startup. The join notice names the new version and the one you run, links the Spigot page, and goes to everyone with `chatgames.admin` (operators by default).
- **Quieter console:** the "SLF4J: No SLF4J providers were found" lines on startup, and the Paper "Nag author" warning that came with them, are gone.

# ChatGames-Premium 2.0.1

A small update with fixes and improvements. Nothing to change in your config files.

- **Help shows only what you can use:** `/chatgames help` hides the commands the sender has no permission for, along with the ADMIN header when none of its commands are left. Lines you added yourself are always shown.
- **Global games and away players:** a question moves on once everyone who is playing has answered. A player who hasn't answered any question in that game no longer counts, so one player who is away doesn't make every question run its full time.
- **Quieter console:** targets that the default races.yml lists for other versions (like OCELOT in the Tame race on 1.14+) are skipped without a console note. Targets you added yourself still get one.
- **Translations:** the global game results line ("Top: ...") is now translated in German, Spanish, French, Italian, Dutch, Polish, Portuguese, Russian and Turkish. Fish, Furnace and Tame in the word lists are now translated in Chinese (Simplified and Traditional), Japanese, Korean, Ukrainian, Czech, Swedish, Hungarian, Vietnamese and Indonesian.

# ChatGames-Premium 2.0.0

A full recode. One jar runs on Spigot, Paper and their forks from 1.8.8 to 26.x, and on Folia.

## Upgrading from 1.9.9

Drop the new jar in and restart. On the first start:
- **Your configs are upgraded.** The old files are copied to `plugins/ChatGames-Premium/backups/1.9.9-<date>/` first. Every value you changed is carried over to where it lives now:
  - game settings move to `games.yml`
  - Discord settings move to `discord.yml`, log settings to `add-ons.yml`
  - `chatRaces.yml` becomes `races.yml`
  - Shopping List is now Memorize
  Everything you didn't change gets the 2.0.0 default, and the comments are kept.
- **Your player data is upgraded.** Points, toggles and sound settings are kept. Your best time still counts for the overall fastest leaderboard. The old table is kept as `chatgames_1_9_9`.
- An edited `rewards.yml` is kept as it is, and the new games get default rewards.

## New

- **Folia support**, in the same jar.
- **New games:**
  - **Sequence:** complete the number sequence.
  - **Word Association:** three clues, one hidden link.
  - **Memorize:** replaces Shopping List. It can show words, numbers, colours, items, mobs or symbols.
  - **Tame** and **Shear** races: tame wolves, cats, horses, parrots... (only mobs tameable on your version are picked), or shear sheep and mooshrooms.
- **New Discord integration**, set up in its own `discord.yml`:
  - **Posts much more:** chat games, races, global games, game events, streaks, challenges, and a leaderboard at set times. Turn each one on or off, and send each to its own channels.
  - **Live posts:** a game is posted when it starts and the same post turns into the result. A global game's post shows its progress bar while it runs. Each post shows a countdown in every reader's own time.
  - **Every message is yours to edit:** text, embed colour, author, title, description, fields, pictures, footer and timestamp, with placeholders (PlaceholderAPI too) and emoji written as `:trophy:`. Each game has its own colour and emoji, and the winner's head is shown.
  - **Webhook or DiscordSRV:** post through a channel webhook (nothing to install), through your DiscordSRV bot, or both. With DiscordSRV, winners can be shown with their linked Discord account and, if you want, pinged.
  - **Safe pings:** nothing pings except the roles you allow. `@everyone` or a mention typed by a player never does.
  - **`/chatgames discord test <message|all>`** posts any message with sample values, so you can see how it looks; **`/chatgames discord leaderboard`** posts the leaderboard now (permission `chatgames.discord`).
- **Hints** and an **action-bar countdown**, configured per game.
- **Global games:** the whole server works toward one goal on a shared progress bar, and everyone who helped is rewarded. Most chat games and every race can be played this way. The new **Count** game (counting together in chat) is global only.
- **Game events:** a named series of games with event points, a final leaderboard and rewards. Start one by command, from the menu or on a schedule.
- **Daily and weekly challenges**, plus **streaks** with a 7-day reward ladder.
- **Menus:** main, profile, challenges, streaks, leaderboards, admin, and a debug menu for testing games privately. Every item and action is configurable, and you can add your own menus.
- **Leaderboards:** the fastest time per game, and per-event leaderboards.
- **Scheduling:**
  - weighted rotation with no back-to-back repeats
  - a random delay that is re-rolled for every game
  - presets: named sets of enabled games
- **Anti-macro:** answers typed faster than a per-game minimum are ignored and logged.
- **Many new PlaceholderAPI placeholders** for wins, races, streaks, challenges, events and global games. Every 1.9.9 placeholder still works.
- **Translations:** item, block and mob names are now up to date with 26.x, and there are over 140 languages. Outdated files are re-downloaded automatically.
- **Translated config files:** set `lang` to Spanish, French, Portuguese, German, Italian, Dutch, Polish, Russian, Turkish, Chinese (Simplified or Traditional), Japanese, Korean, Ukrainian, Czech, Swedish, Hungarian, Vietnamese or Indonesian and every config file switches to that language: messages, menus, word lists, trivia and comments. Your settings are kept and the old files are backed up first. `config-language` in config.yml can pick a language or turn this off. Any other `lang` still gets translated item, block and mob names.
- **MythicMobs:** Hunt races can target a MythicMobs mob with `mythic:<MobType>`. `count-mythic-mobs` in races.yml decides whether MythicMobs mobs also count as their vanilla type.
- **Custom sounds:** any sound from a resource pack (`namespace:sound`) works in game sounds and menus.
- **Developer API** ([ChatGames-API](https://github.com/nsider4/ChatGames-API) on JitPack). Plugins can add:
  - chat games and races that play like the built-in ones: rotation, presets, events, challenges, menus, leaderboards and placeholders;
  - reward actions and challenge types.
  They can also start and stop games, read and change points, and use `GameType` (including `TAME`, `SHEAR` and `isMobRace()`) and listen to new events for answers, wins, challenges, streaks and points. The API's events replace 1.9.9's `customevents` package.

## Fixed

- Two players answering at the same moment can no longer both take the same place.
- The random delay between games was rolled only once.
- The update checker treated 1.9.9 as newer than 2.0.0.

## Requirements

- Java 8 or newer, or whatever your server version needs (Java 25 for 26.x).
- Optional: PlaceholderAPI. MySQL instead of the default SQLite.
