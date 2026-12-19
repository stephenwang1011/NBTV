import { execFileSync } from 'node:child_process'

const token = process.env.GITHUB_TOKEN
const repo = process.env.GITHUB_REPO || 'stephenwang1011/NBTV'
if (!token) throw new Error('GITHUB_TOKEN is required')
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

const api = async (path, options = {}) => {
  for (let attempt = 0; ; attempt++) {
    const response = await fetch(`https://api.github.com/repos/${repo}${path}`, {
      ...options,
      headers: {
        Accept: 'application/vnd.github+json',
        Authorization: `Bearer ${token}`,
        'X-GitHub-Api-Version': '2022-11-28',
        ...(options.headers || {}),
      },
    })
    const body = await response.text()
    if (response.ok) return body ? JSON.parse(body) : null
    if (![403, 429, 502, 503].includes(response.status) || attempt >= 5) {
      throw new Error(`GitHub API ${response.status} ${path}: ${body.slice(0, 240)}`)
    }
    const retry = Number(response.headers.get('retry-after'))
    await sleep((retry > 0 ? retry : Math.min(60, 10 * (attempt + 1))) * 1000)
  }
}

let hasMain = true
try {
  await api('/git/ref/heads/main')
} catch (error) {
  if (!String(error.message).includes('Git Repository is empty')) throw error
  hasMain = false
}
if (!hasMain) {
  const readme = execFileSync('git', ['cat-file', 'blob', 'HEAD:NBTV.md'])
  await api('/contents/NBTV.md', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      message: 'Initialize NBTV repository',
      content: readme.toString('base64'),
    }),
  })
}

const entries = execFileSync('git', ['ls-files', '-s', '-z'], { encoding: 'buffer' })
  .toString('utf8').split('\0').filter(Boolean).map(row => {
    const match = row.match(/^([0-9]+) [0-9a-f]+ 0\t([\s\S]+)$/)
    if (!match) throw new Error(`Unexpected git entry: ${row}`)
    return { mode: match[1], path: match[2] }
  })

const tree = new Array(entries.length)
let next = 0
async function uploadWorker() {
  for (;;) {
    const index = next++
    if (index >= entries.length) return
    const entry = entries[index]
    const content = execFileSync('git', ['cat-file', 'blob', `HEAD:${entry.path}`], { maxBuffer: 64 * 1024 * 1024 })
    const blob = await api('/git/blobs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ content: content.toString('base64'), encoding: 'base64' }),
    })
    tree[index] = { path: entry.path, mode: entry.mode, type: 'blob', sha: blob.sha }
    if ((index + 1) % 50 === 0) process.stdout.write(`${index + 1}/${entries.length} `)
    await sleep(180)
  }
}
await Promise.all(Array.from({ length: 4 }, uploadWorker))
process.stdout.write(`\nUploaded ${tree.length} source files\n`)

const root = await api('/git/trees', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ tree }),
})
const commit = await api('/git/commits', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ message: 'NBTV source snapshot', tree: root.sha }),
})
try {
  await api('/git/refs', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ ref: 'refs/heads/main', sha: commit.sha }),
  })
} catch (error) {
  if (!String(error.message).includes('Reference already exists')) throw error
  await api('/git/refs/heads/main', {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ sha: commit.sha, force: true }),
  })
}
console.log(`Created main at ${commit.sha}`)
