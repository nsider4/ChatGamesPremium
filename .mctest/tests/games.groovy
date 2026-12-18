// Every Premium chat game, played by a bot with the autoplay solver (bots/play.js, from scripts/bot.js); Unscramble also
// with two winners (cgtest's setup); plus stop, toggle, points/top and tab completion.
// On versions the bot library can't join yet (26.3), these skip.
import org.bukkit.Bukkit
import org.bukkit.configuration.file.YamlConfiguration

// Read from the plugins folder: touching the plugin object makes Groovy load every class its methods name
// (PlaceholderAPI's and MythicMobs' too, which aren't installed).
File dataFile(String name) {
    new File(Bukkit.getUpdateFolderFile().parentFile, "ChatGames-Premium/" + name)
}

// What the solver can't read from chat: word lists, trivia answers and word links from the server's own words.yml
Map<String, Object> solverData() {
    def words = YamlConfiguration.loadConfiguration(dataFile("words.yml"))
    def trivia = [:]
    def questions = words.getConfigurationSection("trivia.data")
    questions?.getKeys(false)?.each { id -> trivia[questions.getString(id + ".question")] = questions.getStringList(id + ".answers") }
    def links = []
    def associations = words.getConfigurationSection("word_association.data")
    associations?.getKeys(false)?.each { id ->
        links << [clues: associations.getStringList(id + ".clues"), answers: associations.getStringList(id + ".answers")]
    }
    [words: [unscramble: words.getStringList("unscramble.Words"), fillout: words.getStringList("fillout.Words")],
     trivia: trivia, links: links]
}

// Starts the game and waits for the broadcast naming the bot as the winner
void win(bot, String name, String type) {
    bot.custom("play", "start", solverData())
    kit.command("chatgames " + type)
    try {
        bot.awaitReceived("chat", name + " (has correctly|was the (fastest|first)|found the link)", 700)
    } finally {
        def answered = bot.custom("play", "stop").answered
        kit.log(type + ": the bot answered " + answered)
        kit.command("chatgames stop")
    }
}

["unscramble", "unreverse", "reaction", "fillout", "random", "math", "variable", "trivia", "clickable", "hoverable",
 "sequence", "memorize", "guess_the_number", "word_association"].each { type ->
    test(exclusive: true, ("a player wins " + type).toString()) {
        def bot = kit.bot("Solver").join()
        win(bot, "Solver", type)
    }
}

test(exclusive: true, "unscramble with two winners rewards both players") {
    def games = YamlConfiguration.loadConfiguration(dataFile("games.yml"))
    games.set("unscramble.winners", 2)
    // two players online can set off a global game after the round (10% chance): not this test's business
    def global = YamlConfiguration.loadConfiguration(dataFile("global_games.yml"))
    global.set("triggers.chance-after-game", 0)
    kit.config(["games.yml": games.saveToString(), "global_games.yml": global.saveToString()])
    def first = kit.bot("First").join()
    def second = kit.bot("Second").join()
    def data = solverData()
    first.custom("play", "start", data)
    // the second thinks longer, so the order is known
    second.custom("play", "start", data + [delayMs: 2500])
    kit.command("chatgames unscramble")
    try {
        // the broadcast names the first winner; each winner is told and gets the round's point
        first.awaitReceived("chat", "First has correctly unscrambled", 500)
    } finally {
        kit.log("two winners: " + first.custom("play", "stop").answered + " / " + second.custom("play", "stop").answered)
        kit.command("chatgames stop")
    }
    [first, second].each { bot ->
        bot.command("chatgames points")
        bot.awaitReceived("chat", "You have [1-9][0-9]* points", 100)
    }
    // an earlier round's 10% roll can have scheduled a global game (it starts 5 s later, with chance-after-game 0 or not):
    // with two players online it starts now, and would still be running in the next test. Let it start, then end it.
    kit.waitTicks(120)
    kit.command("chatgames stop")
}

test(exclusive: true, "a player opens a gift") {
    def bot = kit.bot("Elf").join()
    bot.custom("play", "start", solverData())
    kit.command("chatgames gift_drop 3")
    try {
        bot.awaitReceived("chat", "Santa dropped 3 gifts", 200)
        // common/rare/legendary say "opened a ... gift", coal says "opened their gift"
        bot.awaitReceived("chat", "Elf opened (a|their)", 300)
    } finally {
        bot.custom("play", "stop")
        kit.command("chatgames stop")
    }
}

test(exclusive: true, "a gift opens only once") {
    def global = YamlConfiguration.loadConfiguration(dataFile("global_games.yml"))
    global.set("triggers.chance-after-game", 0)
    kit.config(["global_games.yml": global.saveToString()])
    def first = kit.bot("Rudolph").join()
    def second = kit.bot("Comet").join()
    // both click the first gift; the second is slower and finds it open
    first.custom("play", "start", solverData())
    second.custom("play", "start", solverData() + [delayMs: 2500])
    kit.command("chatgames gift_drop 2")
    try {
        first.awaitReceived("chat", "Rudolph opened (a|their)", 300)
        second.awaitReceived("chat", "Rudolph already opened that one", 300)
    } finally {
        first.custom("play", "stop")
        second.custom("play", "stop")
    }
    kit.command("chatgames stop")
}

test(exclusive: true, "stop ends the running game with no winner") {
    def bot = kit.bot("Watcher").join()
    kit.command("chatgames reaction")
    bot.awaitReceived("chat", "write out", 200)
    assert kit.command("chatgames stop").text.contains("stopped with no winner")
    kit.waitTicks(40)
    def ends = bot.received("chat").findAll { it.text =~ /fastest|correctly|have passed/ }
    assert ends.isEmpty(), "the stopped game still ended with: " + ends
    assert kit.command("chatgames stop").text.contains("No chat game is running")
}

test(exclusive: true, "toggle hides the games from that player") {
    def bot = kit.bot("Quiet").join()
    bot.command("chatgames toggle")
    bot.awaitReceived("chat", "toggled OFF", 100)
    try {
        kit.command("chatgames reaction")
        kit.waitTicks(40)
        def seen = bot.received("chat").findAll { it.text =~ /write out/ }
        assert seen.isEmpty(), "a player who toggled games off still saw: " + seen
    } finally {
        kit.command("chatgames stop")
        bot.command("chatgames toggle")
    }
    bot.awaitReceived("chat", "toggled ON", 100)
}

test(exclusive: true, "points and top show the win") {
    def bot = kit.bot("Scorer").join()
    win(bot, "Scorer", "reaction")
    bot.command("chatgames points")
    bot.awaitReceived("chat", "You have [1-9][0-9]* points", 100)
    bot.command("chatgames top")
    bot.awaitReceived("chat", "Scorer \\| [1-9][0-9]* points", 100)
}

test(exclusive: true, "tab completion lists the games, races and commands") {
    def bot = kit.bot("Typist").join()
    kit.op(bot.player())
    def all = bot.tabComplete("/chatgames ")
    def wanted = ["unscramble", "unreverse", "reaction", "fillout", "random", "math", "variable", "trivia", "clickable", "hoverable",
                  "sequence", "memorize", "guess_the_number", "word_association", "gift_drop",
                  "hunt", "mine", "place", "fish", "craft", "eat", "furnace", "tame", "shear",
                  "stop", "toggle", "points", "top", "reload", "menu"]
    assert all.containsAll(wanted), "missing " + (wanted - all) + " in " + all
}
