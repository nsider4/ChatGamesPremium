// Every race, won by a bot doing the real thing in the arena: the console starts it with a target and amount from the
// default races.yml, the test gives the items, and the "finished" broadcast names the bot.
// Port of cgtest's race rounds (scripts/bot.js dig/place/eat/craft/attack/smelt/use); fishing is new.
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.inventory.ItemStack

def racer(String name) {
    // in the middle of the block, so the blocks around are clear of the player
    def bot = kit.bot(name).joinAt(kit.arena().at(0.5, 0, 0.5))
    def p = bot.player()
    kit.onEntity(p) {
        p.gameMode = GameMode.SURVIVAL
        p.inventory.clear()
        p.foodLevel = 20
    }
    // a race only counts players whose ChatGames data has loaded; until then /chatgames points says it is loading
    bot.command("chatgames points")
    bot.awaitReceived("chat", "You have [0-9]+ points", 200)
    bot
}

ItemStack stack(String name, int amount) {
    new ItemStack(Material.valueOf(kit.material(name)), amount)
}

void give(bot, ItemStack... items) {
    def p = bot.player()
    kit.onEntity(p) { p.inventory.addItem(items) }
    kit.waitTicks(5)
}

// Starts the race, plays it and waits for the broadcast; a race that didn't finish is stopped, or it would block the
// next one for its full time
void race(String command, bot, String name, long maxTicks, Closure play) {
    def started = kit.command("chatgames " + command)
    try {
        bot.awaitReceived("chat", "seconds to", 100)
        play()
        bot.awaitReceived("chat", name + " finished", maxTicks)
    } catch (Throwable t) {
        throw new AssertionError("race '" + command + "' (console: " + started.text.trim() + "): " + t.message, t)
    } finally {
        kit.command("chatgames stop")
    }
}

// The ring of blocks two out from the arena's middle: 16 spots within reach of a player standing in the middle
List ring() {
    def spots = []
    for (dx in -2..2) for (dz in -2..2) if (Math.abs(dx) == 2 || Math.abs(dz) == 2) spots << [dx, dz]
    spots
}

test(exclusive: true, "hunt: a player kills 3 chickens") {
    def bot = racer("Hunter")
    give(bot, stack("diamond_sword", 1))
    bot.equip("diamond_sword")
    def chickens = [[1, 1], [-1, 1], [1, -1]].collect { d -> kit.spawn(kit.arena().at(d[0] + 0.5, 0, d[1] + 0.5), "chicken") }
    race("hunt CHICKEN 3", bot, "Hunter", 200) {
        chickens.each { c ->
            for (int i = 0; i < 10 && kit.onEntity(c) { !c.dead && c.valid }; i++) {
                // a hit chicken runs off: stand next to it again before each swing
                bot.teleport(kit.onEntity(c) { c.location.clone().add(1.2, 0, 0) })
                bot.attack(c)
                kit.waitTicks(12)
            }
            kit.log("chicken: dead " + kit.onEntity(c) { c.dead } + ", at " + kit.onEntity(c) { c.location })
        }
    }
}

test(exclusive: true, "mine: a player digs 16 stone") {
    def bot = racer("Miner")
    // stone, not dirt: dirt in the light next to grass turns into grass within seconds, and then doesn't count
    ring().each { d -> kit.setBlock(kit.arena().at(d[0], -1, d[1]), "stone") }
    give(bot, stack("diamond_pickaxe", 1))
    bot.equip("diamond_pickaxe")
    race("mine STONE 16", bot, "Miner", 300) {
        ring().take(16).each { d -> bot.dig(kit.arena().at(d[0], -1, d[1])) }
    }
}

test(exclusive: true, "place: a player places 16 dirt") {
    def bot = racer("Builder")
    // the arena puts back what kit.setBlock changed, not what the player builds: mark the spots so they are cleared
    ring().each { d -> kit.setBlock(kit.arena().at(d[0], 0, d[1]), "air") }
    give(bot, stack("dirt", 16))
    bot.equip("dirt")
    race("place DIRT 16", bot, "Builder", 200) {
        ring().take(16).each { d ->
            bot.place(kit.arena().at(d[0], -1, d[1])) // on top of the ground
            kit.waitTicks(4)
        }
    }
}

test(exclusive: true, "eat: a hungry player eats cooked beef") {
    def bot = racer("Eater")
    kit.onEntity(bot.player()) { bot.player().foodLevel = 10 }
    give(bot, stack("cooked_beef", 2))
    race("eat COOKED_BEEF 1", bot, "Eater", 200) {
        bot.equip("cooked_beef")
        bot.consume()
    }
}

test(exclusive: true, "craft: a player crafts 4 crafting tables") {
    def bot = racer("Crafter")
    // at a crafting table: crafting in the inventory's 2x2 grid lost items on 1.21.11
    def table = kit.arena().at(2, 0, 0)
    kit.setBlock(table, "crafting_table")
    give(bot, stack("oak_planks", 16))
    race("craft CRAFTING_TABLE 4", bot, "Crafter", 200) {
        kit.log("craft: " + bot.custom("races", "craft", [item: "crafting_table", count: 4, table: [x: table.blockX, y: table.blockY, z: table.blockZ]]))
    }
}

test(exclusive: true, "furnace: a player smelts 3 iron ingots") {
    def bot = racer("Cook")
    def at = kit.arena().at(2, 0, 0)
    kit.setBlock(at, "furnace")
    give(bot, stack("iron_ore", 3), stack("coal", 1))
    race("furnace IRON_INGOT 3", bot, "Cook", 400) {
        def r = bot.custom("races", "smelt", [at: [x: at.blockX, y: at.blockY, z: at.blockZ], input: "iron_ore", count: 3])
        kit.log("smelt: " + r)
    }
}

test(exclusive: true, "tame: a player tames a wolf with bones") {
    def bot = racer("Tamer")
    give(bot, stack("bone", 40))
    bot.equip("bone")
    def wolf = kit.spawn(kit.arena().at(1.5, 0, 0.5), "wolf")
    race("tame WOLF 1", bot, "Tamer", 200) {
        // each bone tames with a chance of 1 in 3
        for (int i = 0; i < 40 && !kit.onEntity(wolf) { wolf.tamed }; i++) {
            // a wolf wanders off: stand next to it again before each bone
            bot.teleport(kit.onEntity(wolf) { wolf.location.clone().add(1.2, 0, 0) })
            bot.interact(wolf)
            kit.waitTicks(8)
        }
    }
}

test(exclusive: true, "shear: a player shears 3 sheep") {
    def bot = racer("Shearer")
    give(bot, stack("shears", 1))
    bot.equip("shears")
    def sheep = [[1, 1], [-1, 1], [1, -1]].collect { d -> kit.spawn(kit.arena().at(d[0] + 0.5, 0, d[1] + 0.5), "sheep") }
    race("shear SHEEP 3", bot, "Shearer", 200) {
        // again for any still woolly, next to each: a just spawned sheep can wander off or not be tracked by the bot yet
        for (int round = 0; round < 8; round++) {
            def woolly = sheep.findAll { s -> !kit.onEntity(s) { s.isSheared() } }
            if (woolly.isEmpty()) break
            woolly.each { s ->
                bot.teleport(kit.onEntity(s) { s.location.clone().add(1.2, 0, 0) })
                bot.interact(s)
                kit.waitTicks(10)
            }
        }
    }
}

test(exclusive: true, "fish: a player catches a cod") {
    def bot = racer("Angler")
    // a pool two deep in front of the player, wide enough for wherever the float lands
    for (dx in 1..6) for (dz in -2..2) for (dy in [-1, -2]) kit.setBlock(kit.arena().at(dx, dy, dz), "water")
    def rod = stack("fishing_rod", 1)
    // Lure V: a bite within about 5 s (VI and up stop bites altogether); about half of all catches are cod
    rod.addUnsafeEnchantment(Enchantment.LURE, 5)
    give(bot, rod)
    def water = kit.arena().at(4, -1, 0)
    // where the hook landed, as the server sees it, when no fish bit
    def hooks = { kit.onRegion(water) { water.world.getEntitiesByClass(org.bukkit.entity.FishHook).collect { h -> h.getLocation().toVector().toString() + " in " + h.getLocation().getBlock().getType() } } }
    race("fish COD 1", bot, "Angler", 200) {
        def r = bot.custom("races", "fish", [at: [x: water.x + 0.5, y: water.y + 1, z: water.z + 0.5], want: "cod,raw_fish,fish", until: "Angler finished", seconds: 80])
        kit.log("fish: " + r + "; hooks " + hooks())
    }
}
