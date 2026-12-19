/** Print the English translation keys consumed by the browser. Run from browser/ with
 * node tools/language-keys.mjs after npm ci. Parse the source so escaped quotes and
 * multiline literals have exactly the values passed to the translation function.
 */
import { readdirSync, readFileSync } from 'node:fs'
import { parsers } from 'prettier/plugins/typescript'

const keys = new Set()
function visit(node, file) {
  if (!node || typeof node !== 'object') return
  const callee = node.callee
  if (node.type === 'CallExpression' && (callee.name === 't' || callee.property?.name === 't')) {
    const [en, de] = node.arguments
    if (typeof en.value === 'string' && typeof de?.value === 'string') keys.add(en.value)
    else if (en.type !== 'SpreadElement' && !(en.name === 'en' && de?.name === 'de')) {
      throw new Error(`${file}:${node.loc.start.line}: use a literal key with positional placeholders`)
    }
  }
  // These modules keep [English, German, ...arguments] tuples for t(...labels).
  if (node.type === 'ArrayExpression' && /(?:accountText|theme|mediaInfo)\.ts$/.test(file)) {
    const [en, de] = node.elements
    if (typeof en?.value === 'string' && typeof de?.value === 'string') keys.add(en.value)
  }
  for (const [key, child] of Object.entries(node)) {
    if (!['tokens', 'comments', 'loc', 'range'].includes(key)) visit(child, file)
  }
}

for (const path of readdirSync('src', { recursive: true })) {
  if (!/\.tsx?$/.test(path) || path.includes('.test.') || path.startsWith('generated')) continue
  const filepath = 'src/' + path
  visit(await parsers.typescript.parse(readFileSync(filepath, 'utf8'), { filepath }), filepath)
}
console.log(JSON.stringify([...keys].sort(), null, 2))
