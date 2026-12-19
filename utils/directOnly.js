export const directOnly = process.env.IPTV_DIRECT_ONLY === '1'

export function health(req, res) {
  if (req.url.split('?')[0] !== '/healthz') return false
  const ok = req.method === 'GET' || req.method === 'HEAD'
  res.writeHead(ok ? 200 : 405, {
    'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store',
    'Allow': 'GET, HEAD',
  })
  res.end(ok ? 'iptv-ok\n' : '')
  return true
}

export function requiresRelay(path) {
  return /\/(?:proxy\/|relay\/(?:cr-|radio-|cp-))/i.test(path)
}

export function rejectMedia(res) {
  res.writeHead(403, { 'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store' })
  res.end('Direct playback only')
}

// Remove whole local proxy entries, including their VLC options. External
// addresses may legitimately contain /proxy/ and stay client-side.
export function directList(list, txt) {
  function blocked(address) {
    return address.startsWith('${replace}/') && requiresRelay(address.split('?')[0])
  }
  if (txt) return list.split('\n').filter(line =>
    !blocked(line.slice(line.indexOf(',') + 1).trim())).join('\n')
  return list.split(/(?=^#EXTINF:)/m).filter(block => {
    if (!block.startsWith('#EXTINF:')) return true
    const url = block.split(/\r?\n/).find(line => line && !line.startsWith('#'))
    return !blocked((url || '').trim())
  }).join('').replace(/ catchup-source="\$\{replace\}\/proxy\/[^"]*"/gi, '')
}
