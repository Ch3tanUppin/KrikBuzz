import { cp, readFile, writeFile } from 'node:fs/promises'

const origin = new URL(process.env.BACKEND_ORIGIN)
if (origin.protocol !== 'https:' || origin.href !== origin.origin + '/') {
  throw Error('BACKEND_ORIGIN must be an HTTPS origin without credentials or a path')
}
await cp('src/main/resources/static', 'dist', { recursive: true })
const html = await readFile('dist/index.html', 'utf8')
await writeFile('dist/index.html', html.replace('<html lang="en">',
  '<html lang="en" data-backend="' + origin.origin + '">'))
