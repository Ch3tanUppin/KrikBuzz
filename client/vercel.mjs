import { cp, readFile, writeFile } from 'node:fs/promises'

const origin = process.env.BACKEND_ORIGIN ? new URL(process.env.BACKEND_ORIGIN) : null
if (origin && (origin.protocol !== 'https:' || origin.href !== origin.origin + '/')) {
  throw Error('BACKEND_ORIGIN must be an HTTPS origin without credentials or a path')
}
await cp('src/main/resources/static', 'dist', { recursive: true })
const html = await readFile('dist/index.html', 'utf8')
await writeFile('dist/index.html', html.replace('<html lang="en">',
  origin ? '<html lang="en" data-backend="' + origin.origin + '">' : '<html lang="en" data-preview="true">'))
