# Chat Games

A chat game asks something in chat; the first player(s) to type the right answer win. The
winning message is hidden from chat (`cancel-message-when-winning`), so nobody can copy it.

## The games

| Game | Players have to... | Its own settings (games.yml) |
|---|---|---|
| `unscramble` | unscramble a word | |
| `unreverse` | write a backwards word the right way round | |
| `reaction` | type the word shown, fastest | |
| `random` | type a random string | length range, character type (letters, numbers, symbols, hex, custom) |
| `fillout` | fill in the hidden letters of a word | percent of letters hidden |
| `hoverable` | hover over the text and type the word it shows | |
| `clickable` | click the text first | |
| `math` | solve a sum, or find the missing number (`12 + ? x 3 = 33`) | difficulty 1-5, operators, how many, modes |
| `variable` | work out a symbol's value from two equations | symbols and their values, result range |
| `sequence` | type the next number (`3, 6, 12, 24, ?`) | difficulty 1-3, numbers shown |
| `memorize` | remember a list shown for a few seconds, then type it | list length, pools, order matters, memorise time |
| `guess_the_number` | guess a number in a range | lower and upper limit |
| `trivia` | answer a question | |
| `word_association` | find the link between three clues | difficulty: easy, medium, hard or mixed |
| `gift_drop` | open one of several gifts; each hides a prize tier ([below](#gift-drop)) | how many gifts, tiers and their chances, active dates |
| `count` | count together, one number per message | global only, see [Global Games](Global-Games) |

The words, questions and lists are in `words.yml`: add your own under each game. Trivia
questions can have several accepted answers. `words.yml` also has a blacklist of words no game
will ever pick.

## Settings every game has

Each game has a section in `games.yml`. A missing setting uses the default.

```yaml
unscramble:
  enable: true
  weight: 1                 # how likely the rotation picks it (0 = never)
  winners: 1                # how many players can win each round
  points: 1                 # points per win
  case-sensitive: true      # right but wrong capitals -> 'wrong_case' message
  timeToGuess_seconds: 20
  min-answer-ms: 400        # faster correct answers are ignored and logged (0 = off)
  hints:
    enable: true
    after-percent: 50       # first hint once half the time has passed
    max: 1                  # up to 3
  countdown:
    enable: true            # time left on the action bar
    last-seconds: 10        # 0 = the whole round
  titleMessage: '&b%selection%'
  subtitleMessage: '&aUnscramble'   # leave both empty for no title
```

- **Several winners:** with `winners: 3`, the first three correct players win, in order. Give
  each place its own rewards in rewards.yml (`1:`, `2:`, `3:`).
- **Anti-macro:** `min-answer-ms` catches chat bots. A person can't read and type an answer in
  under 400 ms; those answers are ignored and the console names the player.
- **Hints** use `hint_message` in messages.yml. Most games reveal the answer letter by letter;
  Word Association reveals more clues.

## Messages

Each game's start, win and time-up messages are in its section of `messages.yml`. Some
placeholders:

| Placeholder | Value |
|---|---|
| `%selection%` | the question: the scrambled word, the sum, the trivia question |
| `%timeToGuess%` | seconds to answer |
| `%winner_<n>%`, `%time_<n>%`, `%points_<n>%` | the n-th winner, their time and points |
| `%display_name%` | the winner's display name, instead of `%player%` |
| `%prefix%` | config.yml's prefix |

Put `<center>` at the start of a line in a list message to centre it.

## Gift Drop

A Christmas game (added in 2.0.9). Several gifts drop in one message. Each player can click
one, each gift opens once, and each hides a tier drawn by chance: by default Common, Rare,
Legendary or Coal. Every opening is announced, and the end shows what was left unopened.

It starts switched off (`enable: false`), so you can set its rewards first. `/chatgames gift_drop`
works while it's off, to try it.

```yaml
gift_drop:
  active-dates: '12-15 to 01-06'   # the rotation only picks it between these days
  gifts: '3-5'                     # a number or a range, 2 to 8
  tiers:
    common:    {chance: 60, points: 1}
    rare:      {chance: 25, points: 2}
    legendary: {chance: 5,  points: 5}
    coal:      {chance: 10, points: 0}
```

- **Seasonal:** outside `active-dates` (month-day, in the time zone of challenges.yml, and it may
  run over the new year) the rotation skips it. `/chatgames gift_drop` works any day. Remove
  the line to play it all year. `active-dates` works on any chat game.
- **Tiers are yours:** add, rename or remove them. A tier's rewards go in rewards.yml under
  `gift_drop.rewards.<tier>` (the same format as places); its name and its own `opened`
  message go in messages.yml under `gift_drop.tiers.<tier>`. Set Coal's chance to 0 to remove it.
- **Make it year-round:** the Christmas wording is all in messages.yml (`giftText`,
  `hoverText`, the announcements). Change it to a mystery box or a crate, and remove
  `active-dates`.
- It can't be played as a global game. In a game event, places go in the order gifts were opened.

## Starting a game with your own values

`/chatgames <game> [values]` starts a game now. The values are optional:

| Game | Values | Example |
|---|---|---|
| unscramble, unreverse, reaction, fillout, hoverable | `<word>` | `/chatgames unscramble Diamond` |
| math | `<expression>` | `/chatgames math 12 + 7 x 3` |
| guess_the_number | `<number> <spread>` | `/chatgames guess_the_number 42 50` |
| random, memorize | `<length>` | `/chatgames memorize 5` |
| trivia | `<question id>` from words.yml | `/chatgames trivia 3` |
| word_association | `<association id>` from words.yml | `/chatgames word_association creeper` |
| gift_drop | `<how many gifts>` (2-8) | `/chatgames gift_drop 6` |

Only one game (or race) runs at a time; a command while one runs says so.

## Testing a game privately

`/chatgames debug` opens a menu where you can play any chat game only for yourself: nobody else
sees it and no rewards or points are given. It tells you the answer, how long the round took to
make, and whether what you type would win (or would get the wrong-capitals message). Go straight
to one game with `/chatgames debug <game> [values]`. Races are played in the world, so test them
with `/chatgames <race>` instead.

## Sounds

`GameSounds` in config.yml sets the sounds for a game starting, a win, time running out and a
wrong-case answer. Any sound name from 1.8 to 26.x works, and so do resource-pack sounds
(`myserver:custom.ding`). Leave one empty to turn it off. Players can mute them with
`/chatgames togglesound`.
