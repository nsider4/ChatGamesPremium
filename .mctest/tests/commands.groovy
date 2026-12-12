// Port of cgtest's default run: the main command and reload work (exceptions are caught by the automatic checks).
test("main command shows the help") {
    def r = kit.command("chatgames")
    assert r.handled
    assert r.text.contains("/chatgames reload")
}

test("reload works") {
    assert kit.command("chatgames reload").handled
}
