import { strict as assert } from 'node:assert'
import http from 'node:http'
import { health, directList, requiresRelay, rejectMedia } from '../utils/directOnly.js'
const base = '${replace}'
const m3u = '#EXTM3U\n#EXTINF:-1,a\n#EXTVLCOPT:foo\n' + base + '/proxy/a\n#EXTINF:-1,b\nhttps://cdn.example/proxy/b\n'
assert.equal(directList(m3u, false), '#EXTM3U\n#EXTINF:-1,b\nhttps://cdn.example/proxy/b\n')
assert.equal(directList('a,' + base + '/proxy/a\nb,' + base + '/relay/b', true), 'b,' + base + '/relay/b')
const server = http.createServer((req,res) => {
  if (health(req,res)) return
  if (requiresRelay(req.url)) return rejectMedia(res)
  res.writeHead(404).end()
})
await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
try {
  const root = 'http://127.0.0.1:' + server.address().port
  for (const [path, method, code] of [['/healthz','GET',200],['/healthz','HEAD',200],
    ['/healthz','POST',405],['/healthz/admin','GET',404],['/proxy/seg.ts','GET',403],
    ['/relay/radio-a.mp3','GET',403],['/proxy/web.m3u8','GET',403]]) {
    const r = await fetch(root + path, {method})
    assert.equal(r.status, code)
    if (code === 200) assert.equal(await r.text(), method === 'HEAD' ? '' : 'iptv-ok\n')
  }
  console.log('Direct list and HTTP checks passed')
} finally { server.close() }
