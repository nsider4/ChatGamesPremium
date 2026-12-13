// Race actions from scripts/bot.js that the kit's own bot actions don't cover, for tests/races.groovy:
// craft (the inventory's 2x2 grid), smelt (a furnace window) and fish (new: bot.js never fished).
// Names differ between versions, so each takes a comma-separated list and uses the first one this version knows.
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

function pick (table, names) {
  for (const name of names.split(',')) if (table[name]) return table[name]
  return null
}

async function equip (bot, names) {
  const item = pick(bot.registry.itemsByName, names)
  const stack = item && bot.inventory.items().find(i => i.type === item.id)
  if (!stack) throw new Error(`no ${names} in the inventory: ${bot.inventory.items().map(i => i.name).join(', ')}`)
  await bot.equip(stack, 'hand')
}

// {item, count, table: {x, y, z}}: crafts that many at the crafting table there
exports.craft = async (bot, args) => {
  const { Vec3 } = require('vec3')
  const table = bot.blockAt(new Vec3(args.table.x, args.table.y, args.table.z))
  if (!table || table.name !== 'crafting_table') throw new Error(`no crafting table at ${JSON.stringify(args.table)}: ${table && table.name}`)
  const item = pick(bot.registry.itemsByName, args.item)
  if (!item) throw new Error(`unknown item ${args.item}`)
  const have = () => bot.inventory.items().filter(i => i.type === item.id).reduce((n, i) => n + i.count, 0)
  // one at a time, each from a fresh recipe, until the inventory shows it
  const goal = have() + args.count
  for (let tries = 0; have() < goal && tries < args.count * 3; tries++) {
    // right after a craft the server may not have put the leftover planks back in the bot's inventory yet
    let recipe
    for (let i = 0; i < 40 && !(recipe = bot.recipesFor(item.id, null, 1, table)[0]); i++) await sleep(50)
    if (!recipe) throw new Error(`no recipe for ${args.item} with ${bot.inventory.items().map(i => i.name + ' x' + i.count).join(', ')}`)
    const was = have()
    await bot.craft(recipe, 1, table)
    for (let i = 0; i < 20 && have() === was; i++) await sleep(50)
  }
  return { crafted: args.count, inventory: bot.inventory.items().map(i => i.name + ' x' + i.count) }
}

// {at: {x, y, z}, input, count}: opens the furnace there, smelts `count` of `input` with coal and takes each result out
// as it is done, like a player waiting at the furnace
exports.smelt = async (bot, args) => {
  const { Vec3 } = require('vec3')
  const block = bot.blockAt(new Vec3(args.at.x, args.at.y, args.at.z))
  if (!block || !/furnace/.test(block.name)) throw new Error(`no furnace at ${JSON.stringify(args.at)}: ${block && block.name}`)
  const furnace = await bot.openFurnace(block)
  const input = pick(bot.registry.itemsByName, args.input)
  await furnace.putFuel(pick(bot.registry.itemsByName, 'coal').id, null, 1)
  await furnace.putInput(input.id, null, args.count)
  let total = 0
  const end = Date.now() + args.count * 15000
  while (total < args.count && Date.now() < end) {
    await sleep(2000)
    if (!furnace.outputItem()) continue
    const taken = await furnace.takeOutput()
    if (taken) total += taken.count
  }
  furnace.close()
  return { taken: total }
}

// {at: {x, y, z}, want, until, seconds}: looks at the water there and fishes until a chat line matches `until` (or,
// without it, it catches `want`), or time runs out.
// Not bot.fish(): it waits for a particle that newer versions don't send that way. A bite plays the bobber's splash
// sound, so that sound after the float has settled means reel in.
exports.fish = async (bot, args) => {
  const { Vec3 } = require('vec3')
  const water = new Vec3(args.at.x, args.at.y, args.at.z)
  const wanted = pick(bot.registry.itemsByName, args.want)
  await equip(bot, 'fishing_rod')
  await bot.lookAt(water, true)
  const caught = []
  const end = Date.now() + (args.seconds || 80) * 1000
  const count = () => bot.inventory.items().filter(i => i.type === wanted.id).reduce((n, i) => n + i.count, 0)
  const before = count()
  // until the race says so (args.until): on old versions one item name covers every fish, so a catch can't tell
  let done = false
  const onChat = text => { if (args.until && new RegExp(args.until).test(text)) done = true }
  bot.on('messagestr', onChat)
  let bite = null
  // Which sound is the bite: by name before 1.9 ("random.splash"); after, by number, and this library's sound numbers
  // can be off from the server's (by 30 on 1.20.6). The three bobber sounds are numbered in a row (retrieve, splash,
  // throw), and the cast's own throw comes first, at the player: the bite is the number just below it.
  let throwId = null
  const heard = []
  let castAt = Date.now()
  const onSound = packet => {
    if (packet.x === undefined) return
    const at = new Vec3(packet.x / 8, packet.y / 8, packet.z / 8)
    const id = packet.sound && packet.sound.soundId !== undefined ? packet.sound.soundId : packet.soundId
    const named = packet.soundName || (packet.sound && packet.sound.soundName)
    if (throwId === null && id !== undefined && Date.now() - castAt < 600 && at.distanceTo(bot.entity.position) < 2) throwId = id
    if (heard.length < 40) heard.push(`${((Date.now() - castAt) / 1000).toFixed(1)}s ${named || id}`)
    const isBite = named ? /^random\.splash$|bobber\.splash$/.test(String(named)) : throwId !== null && id === throwId - 1
    if (bite && isBite) bite()
  }
  const packets = ['sound_effect', 'named_sound_effect']
  const handlers = packets.map(name => [name, onSound])
  handlers.forEach(([name, fn]) => bot._client.on(name, fn))
  try {
    while (Date.now() < end && !done && (args.until || count() === before)) {
      const had = new Map(bot.inventory.items().map(i => [i.name, i.count]))
      bot.activateItem() // cast
      castAt = Date.now()
      await sleep(2500) // the float lands and settles; its own splash doesn't count
      const bit = await new Promise(resolve => {
        // never past the time left: the whole call must answer within the bridge's 90 s
        const timer = setTimeout(() => { bite = null; resolve(false) }, Math.max(1000, Math.min(25000, end - Date.now())))
        bite = () => { bite = null; clearTimeout(timer); resolve(true) }
      })
      bot.activateItem() // reel in
      await sleep(1200)
      if (!bit) { caught.push('(no bite in 25 s)'); continue }
      for (const i of bot.inventory.items()) if ((had.get(i.name) || 0) < i.count) caught.push(i.name)
    }
  } finally {
    handlers.forEach(([name, fn]) => bot._client.removeListener(name, fn))
    bot.removeListener('messagestr', onChat)
  }
  return { caught, got: count() > before, throwId, heard }
}
