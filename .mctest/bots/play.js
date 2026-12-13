// The autoplay solver from scripts/bot.js, for tests/games.groovy (the same as ChatGames Lite's, plus Premium's games).
// play.start(bot, {words, trivia, links}) answers every game it can work out until play.stop(bot):
//  - from chat: reaction, random, unreverse, math, variable, sequence, memorize; clickable clicks its text;
//    hoverable reads the hover text; guess_the_number tries each number of the range in turn
//  - from the plugin's words.yml, passed in by the test: unscramble and fillout (words), trivia (question -> answers),
//    word_association ([{clues, answers}])
// args.delayMs: how long it thinks before answering (default 900 ms). Each answer is logged; stop() returns them.
const ANSWER_DELAY_MS = 900 // like a person, well after the 400 ms anti-macro limit
const states = new WeakMap()

function plain (value) {
  if (value === undefined || value === null) return ''
  if (typeof value === 'string') {
    const t = value.trim()
    if (t.startsWith('{') || t.startsWith('[')) { try { return plain(JSON.parse(t)) } catch (e) { /* not JSON */ } }
    return value.replace(/§./g, '')
  }
  if (Array.isArray(value)) return value.map(plain).join('')
  if (typeof value === 'object') {
    if ('value' in value && 'type' in value) return plain(value.value)
    let text = plain(value.text !== undefined ? value.text : (value[''] !== undefined ? value[''] : ''))
    if (value.extra) text += plain(value.extra)
    return text
  }
  return String(value)
}

// The first click or hover event anywhere in a message, as found by find(node)
function search (node, find) {
  if (!node || typeof node !== 'object') return null
  const here = find(node)
  if (here) return here
  for (const key of ['extra', 'with']) {
    if (Array.isArray(node[key])) for (const child of node[key]) { const f = search(child, find); if (f) return f }
  }
  return null
}
const clickOf = node => { const c = node.clickEvent || node.click_event; return c && (c.value || c.command) }
const hoverOf = node => {
  const h = node.hoverEvent || node.hover_event
  if (!h) return null
  const text = plain(h.contents !== undefined ? h.contents : (h.value !== undefined ? h.value : h))
  return text.trim() || null
}

function evaluate (expression) {
  if (!/^[\d\s+\-x/]+$/.test(expression)) return null // only digits and + - x / reach here
  return Function(`return (${expression.replace(/x/g, '*')});`)()
}

function nextInSequence (terms) {
  const n = terms.length
  const diffs = terms.slice(1).map((t, i) => t - terms[i])
  if (diffs.every(d => d === diffs[0])) return terms[n - 1] + diffs[0]
  if (terms.every((t, i) => i < 2 || t === terms[i - 1] + terms[i - 2])) return terms[n - 1] + terms[n - 2]
  const root = Math.round(Math.sqrt(terms[n - 1]))
  if (terms.every((t, i) => Math.round(Math.sqrt(t)) ** 2 === t && (i === 0 || Math.sqrt(t) === Math.sqrt(terms[i - 1]) + 1))) {
    return (root + 1) ** 2
  }
  if (terms[0] !== 0 && terms.every((t, i) => i === 0 || t * terms[0] === terms[i - 1] * terms[1])) {
    return terms[n - 1] * (terms[1] / terms[0])
  }
  if (diffs.every((d, i) => i < 2 || d === diffs[i - 2])) return terms[n - 1] + diffs[diffs.length - 2]
  return null
}

const sorted = text => text.split('').sort().join('')

// "✯ + ✯ + ✯ = 30", "♛ + ♛ + ♛ = 45", "✯ + ♛ + ✗ = 60": solves one unknown at a time
function solveSymbols (lines, wanted) {
  const known = {}
  const eqs = lines.map(line => {
    const [left, right] = line.split('=')
    return { terms: left.split('+').map(t => t.trim()).filter(Boolean), total: Number(right.trim()) }
  })
  for (let pass = 0; pass < 3; pass++) {
    for (const { terms, total } of eqs) {
      const unknown = [...new Set(terms.filter(t => !(t in known)))]
      if (unknown.length !== 1) continue
      const rest = terms.filter(t => t in known).reduce((sum, t) => sum + known[t], 0)
      known[unknown[0]] = (total - rest) / terms.filter(t => t === unknown[0]).length
    }
  }
  return wanted in known ? String(known[wanted]) : null
}

exports.start = async (bot, args) => {
  if (states.has(bot)) exports.stop(bot)
  const state = { answered: [], words: args.words || {}, trivia: args.trivia || {}, links: args.links || [], expect: null, lines: [], symbol: null }
  const answer = text => {
    state.answered.push(text)
    setTimeout(() => { if (states.get(bot) === state) bot.chat(text) }, args.delayMs || ANSWER_DELAY_MS)
  }
  state.listener = (message, position) => {
    if (position === 'game_info') return
    const click = search(message.json, clickOf)
    if (click && String(click).startsWith('/chatgames ')) return answer(String(click))
    let text = message.toString().trim()
    // A long centered line wraps, even inside the quoted word: "`naidisbO" then "gniyrC`" (1.16.5); join them as a
    // player reads them. Newer versions send one message with a line break in it.
    if (state.open !== undefined) { text = state.open + ' ' + text; state.open = undefined }
    if ((text.match(/`/g) || []).length % 2 === 1) { state.open = text; return }
    text = text.replace(/\s*\n\s*/g, ' ')
    // the round's result repeats its words ("was the fastest to write out `X`"): nothing to answer there
    if (/fastest|correctly|first to|found the link|answer was|list was|have passed|Nobody found/i.test(text)) {
      if (state.guessing) { clearInterval(state.guessing); state.guessing = null }
      return
    }
    const quoted = (text.match(/`([^`]*)`/) || [])[1]
    if (/to write the word on the hover text/i.test(text)) { state.expect = 'hover'; return }
    if (state.expect === 'hover') {
      const hover = search(message.json, hoverOf)
      if (hover) { state.expect = null; return answer(hover) }
      return
    }
    if (/to memorize/i.test(text)) { state.expect = 'list'; return }
    if (state.expect === 'list' && quoted !== undefined) { state.expect = null; state.list = quoted; return }
    if (/write the list back/i.test(text) && state.list) { const list = state.list; state.list = null; return answer(list) }
    if (/complete the sequence/i.test(text)) { state.expect = 'sequence'; return }
    if (state.expect === 'sequence' && quoted !== undefined) {
      state.expect = null
      const terms = quoted.split(',').map(t => t.trim()).filter(t => t !== '?' && t !== '').map(Number)
      const next = nextInSequence(terms)
      if (next !== null) answer(String(next))
      return
    }
    if (/guess the number/i.test(text)) { state.expect = 'range'; return }
    if (state.expect === 'range' && quoted !== undefined) {
      state.expect = null
      const [low, high] = (quoted.match(/\d+/g) || []).map(Number) // "1-20"
      let next = low
      // one number every 0.7 s (slower than the anti-macro limit; 20 of them stay under Paper's chat-spam kick), until the round ends
      state.guessing = setInterval(() => {
        if (states.get(bot) !== state || next > high) { clearInterval(state.guessing); state.guessing = null; return }
        state.answered.push(String(next))
        bot.chat(String(next++))
      }, 700)
      return
    }
    if (/to find the link/i.test(text)) { state.expect = 'clues'; state.tried = []; return }
    // "Wool • Planks • Sleep", or on a hard round "Gold • ? • ?" with hints showing one more clue at a time:
    // every link whose clues fit what is shown; answer the first not tried yet, and again after each hint
    const shownClues = text.replace(/^.*Hint:\s*/, '').split(/\s*•\s*/)
    if ((state.expect === 'clues' || (state.tried && /Hint:/.test(text))) && text.includes('•')) {
      state.expect = null
      const fits = state.links.filter(link => shownClues.every((c, i) => c === '?' || link.clues[i] === c))
      const next = fits.map(link => link.answers[0]).find(a => !state.tried.includes(a))
      if (next) { state.tried.push(next); answer(next) }
      return
    }
    if (/to answer:?$/i.test(text)) { state.expect = 'trivia'; return }
    if (state.expect === 'trivia' && quoted !== undefined) {
      state.expect = null
      const answers = state.trivia[quoted]
      if (answers && answers.length) answer(answers[0])
      return
    }
    if (/solve for/i.test(text) && quoted) { state.expect = 'symbols'; state.symbol = quoted; state.lines = []; return }
    if (state.expect === 'symbols' && text.includes('=')) {
      state.lines.push(text)
      if (state.lines.length === 3) {
        state.expect = null
        const value = solveSymbols(state.lines, state.symbol)
        if (value !== null) answer(value)
      }
      return
    }
    if (quoted === undefined) return
    if (/to unscramble/i.test(text)) {
      const word = (state.words.unscramble || []).find(w => sorted(w) === sorted(quoted))
      if (word) answer(word)
    } else if (/to unreverse/i.test(text)) {
      answer(quoted.split('').reverse().join(''))
    } else if (/to fill in/i.test(text)) {
      const pattern = new RegExp('^' + quoted.replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/_/g, '.') + '$')
      // the blanks can fit more than one word ("C_pp_r"): try each in turn, like guess_the_number, until the round ends
      const words = (state.words.fillout || []).filter(w => pattern.test(w))
      if (words.length) answer(words[0])
      if (words.length > 1) {
        let next = 1
        setTimeout(() => {
          if (states.get(bot) !== state) return
          state.guessing = setInterval(() => {
            if (states.get(bot) !== state || next >= words.length) { clearInterval(state.guessing); state.guessing = null; return }
            state.answered.push(words[next])
            bot.chat(words[next++])
          }, 700)
        }, (args.delayMs || ANSWER_DELAY_MS) + 700)
      }
    } else if (/write out/i.test(text)) {
      answer(quoted)
    } else if (/to solve/i.test(text)) {
      if (quoted.includes('?')) {
        const [left, right] = quoted.split(' = ')
        for (let guess = -10000; guess <= 10000; guess++) {
          if (evaluate(left.replace('?', String(guess))) === Number(right)) { answer(String(guess)); break }
        }
      } else {
        const value = evaluate(quoted)
        if (value !== null) answer(String(value))
      }
    }
  }
  states.set(bot, state)
  bot.on('message', state.listener)
  return {}
}

exports.stop = async bot => {
  const state = states.get(bot)
  if (!state) return { answered: [] }
  bot.removeListener('message', state.listener)
  if (state.guessing) clearInterval(state.guessing)
  states.delete(bot)
  return { answered: state.answered }
}
