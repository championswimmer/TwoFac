import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import mermaid from 'mermaid'

const __filename = fileURLToPath(import.meta.url)
const __dirname = path.dirname(__filename)
const blogsDir = path.resolve(__dirname, '..', '..', 'docs', 'blogs')

mermaid.initialize({ startOnLoad: false })

const failures = []
let diagramCount = 0

for (const file of fs.readdirSync(blogsDir).filter((name) => name.endsWith('.md')).sort()) {
  const source = fs.readFileSync(path.join(blogsDir, file), 'utf-8')
  const diagrams = [...source.matchAll(/^```mermaid[^\n]*\n([\s\S]*?)^```/gm)]

  for (const [index, match] of diagrams.entries()) {
    diagramCount++

    try {
      await mermaid.parse(match[1].trim())
    }
    catch (error) {
      const message = error instanceof Error ? error.message : String(error)
      failures.push(`${file}, diagram ${index + 1}: ${message}`)
    }
  }
}

if (failures.length > 0) {
  throw new Error(`Invalid Mermaid diagrams:\n${failures.join('\n\n')}`)
}

console.log(`Validated ${diagramCount} Mermaid diagram(s)`)
