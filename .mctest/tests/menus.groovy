// Every menu in the server's menus.yml: a bot (an operator, for the admin ones) opens it, sees its title and every
// button that always shows, then clicks one button. Port of cgtest's menu rounds (scripts/bot.js [menu]/[slot] lines).
import org.bukkit.Bukkit
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration

// How each menu opens: /chatgames menu <id>, with values for the ones that take some (as their [open] actions do);
// a debug session opens from /chatgames debug <game>
def OPEN = ["challenges": "chatgames menu challenges daily", "debug-session": "chatgames debug reaction"]

// Read from the plugins folder: touching the plugin object makes Groovy load every class its methods name.
ConfigurationSection menus() {
    def file = new File(Bukkit.getUpdateFolderFile().parentFile, "ChatGames-Premium/menus.yml")
    YamlConfiguration.loadConfiguration(file).getConfigurationSection("menus")
}

String plain(String s) {
    s.replaceAll(/[&§]#[0-9A-Fa-f]{6}/, "").replaceAll(/[&§][0-9A-Fa-fK-Ok-oRrXx]/, "")
}

// The title as a pattern: colour codes off, each %placeholder% any text
String titlePattern(String title) {
    plain(title).split(/%[^%\s]+%/, -1).collect { java.util.regex.Pattern.quote(it) }.join(".*")
}

// Slots of the buttons that always show: a slot or slots, no view-requirements, no state to switch, and not a page
// button (those hide when there is no page to turn to)
List<Integer> fixedSlots(ConfigurationSection menu) {
    def out = []
    def items = menu.getConfigurationSection("items")
    items?.getKeys(false)?.each { key ->
        def item = items.getConfigurationSection(key)
        if (item == null || item.contains("view-requirements") || item.contains("state")) return
        if (item.getValues(true).values().any { it instanceof List && it.any { a -> a =~ /\[(next|previous)-page\]/ } }) return
        def slots = item.contains("slot") ? [item.get("slot")] : item.getList("slots") ?: []
        slots.each { s ->
            def text = String.valueOf(s)
            if (text ==~ /\d+/) out << (text as int)
            else if (text ==~ /\d+-\d+/) { def (a, b) = text.split("-")*.toInteger(); (a..b).each { out << it } }
        }
    }
    out.unique()
}

// a button whose click stays inside the menus: closes, goes back or opens another menu
Integer quietButton(ConfigurationSection menu, List<Integer> fixed) {
    def items = menu.getConfigurationSection("items")
    for (key in (items?.getKeys(false) ?: [])) {
        def item = items.getConfigurationSection(key)
        if (item == null || !item.contains("slot")) continue
        def actions = item.getStringList("actions")
        if (actions && actions.every { it =~ /^\[(close|back|open|switch|refresh|sound)\]/ } && fixed.contains(item.getInt("slot"))) {
            return item.getInt("slot")
        }
    }
    null
}

menus().getKeys(false).each { id ->
    test(exclusive: true, ("menu " + id + " shows its title and buttons").toString()) {
        def menu = menus().getConfigurationSection(id)
        kit.command("difficulty peaceful") // flat worlds spawn slimes, which can kill the bot mid-test
        def bot = kit.bot("Viewer").join()
        kit.op(bot.player())
        bot.command(OPEN[id] ?: "chatgames menu " + id)
        Map window = null
        // the items come just after the window (on 1.8-1.16 a moment later)
        kit.waitUntil(60) { window = bot.state().window; window != null && window.slots }
        assert window != null, "menu ${id} did not open; chat: " + bot.received("chat").collect { it.text }.takeRight(3)
        assert plain(String.valueOf(window.title)) ==~ titlePattern(menu.getString("title")), "title: " + window.title
        def shown = window.slots.findAll { !(it.item =~ /stained_glass_pane/) }.collect { it.slot as int }
        def fixed = fixedSlots(menu).findAll { it < menu.getInt("rows", 6) * 9 }
        assert shown.containsAll(fixed), "menu ${id}: no button in slots " + (fixed - shown) + "; shown: " + shown
        def button = quietButton(menu, fixed)
        if (button != null) {
            try {
                bot.click(button)
            } catch (IllegalStateException e) {
                // before 1.17 the client waits for the server to confirm the click, which a menu that cancels clicks
                // doesn't do; the click itself was sent
                if (!(e.message =~ /didn't respond to transaction/)) throw e
            }
            kit.waitTicks(10)
        }
        bot.closeWindow()
    }
}
