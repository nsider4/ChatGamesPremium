// Port of cgtest's default run: the main command and reload work (exceptions are caught by the automatic checks).
test("main command shows the help") {
    def r = kit.command("chatgames")
    assert r.handled
    assert r.text.contains("/chatgames reload")
}

test("reload works") {
    assert kit.command("chatgames reload").handled
}

// Port of boot-test.py's example: a player online during the reload leaves and comes back, and their data loads again
test(exclusive: true, "a player online during reload can rejoin") {
    def bot = kit.bot("Reloader").join()
    kit.op(bot.player())
    bot.command("chatgames reload")
    kit.waitTicks(40)
    bot.quit()
    bot.join()
    bot.command("chatgames points")
    bot.awaitReceived("chat", "You have [0-9]+ points", 200)
}
