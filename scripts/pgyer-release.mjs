import { basename, join } from 'node:path'
import { readdirSync, readFileSync } from 'node:fs'

const apiKey = process.env.PGYER_API_KEY
if (!apiKey) throw new Error('PGYER_API_KEY is required')
const deleteOld = process.env.PGYER_DELETE_OLD === 'true'
const dist = process.env.PGYER_DIST || join(process.cwd(), 'LiveTV', 'dist')
const apiBase = 'https://www.pgyer.com/apiv2/app'

async function jsonRequest(path, fields) {
  const form = new FormData()
  for (const [key, value] of Object.entries(fields)) form.append(key, String(value))
  const response = await fetch(apiBase + path, { method: 'POST', body: form })
  const body = await response.text()
  if (!response.ok) throw new Error(`蒲公英 HTTP ${response.status}: ${body.slice(0, 240)}`)
  const result = JSON.parse(body)
  if (result.code !== 0) throw new Error(`蒲公英 API ${result.code}: ${result.message || '请求失败'}`)
  return result.data
}

async function upload(file, label) {
  const form = new FormData()
  form.append('_api_key', apiKey)
  form.append('file', new Blob([readFileSync(file)]), basename(file))
  form.append('buildUpdateDescription', `NBTV ${label} Release`)
  const response = await fetch(`${apiBase}/upload`, { method: 'POST', body: form })
  const body = await response.text()
  if (!response.ok) throw new Error(`蒲公英上传 HTTP ${response.status}: ${body.slice(0, 240)}`)
  const result = JSON.parse(body)
  if (result.code !== 0 || !result.data?.buildKey || !result.data?.appKey) {
    throw new Error(`蒲公英上传失败 ${result.code}: ${result.message || '缺少版本标识'}`)
  }
  return result.data
}

async function keepOnlyLatest(appKey, latestBuildKey, label) {
  try {
    await jsonRequest('/setNewestVersion', { _api_key: apiKey, buildKey: latestBuildKey })
  } catch (error) {
    if (!String(error.message).includes('already the latest')) throw error
  }
  const builds = []
  for (let page = 1; ; page++) {
    const data = await jsonRequest('/builds', { _api_key: apiKey, appKey, page })
    builds.push(...(data?.list || []))
    if (!data?.pageCount || page >= data.pageCount) break
  }
  if (!deleteOld) {
    console.log(`${label}: uploaded latest build, old versions retained (${builds.length} total)`)
    return
  }
  for (const build of builds) {
    if (build.buildKey === latestBuildKey) continue
    await jsonRequest('/buildDelete', { _api_key: apiKey, buildKey: build.buildKey })
  }
  console.log(`${label}: kept 1 latest build and deleted ${Math.max(0, builds.length - 1)} old builds`)
}

async function appKeyForBuild(buildKey) {
  for (let page = 1; ; page++) {
    const data = await jsonRequest('/listMy', { _api_key: apiKey, page })
    const match = (Array.isArray(data) ? data : data?.list || []).find(item => item.buildKey === buildKey)
    if (match?.appKey) return match.appKey
    if (!data?.pageCount || page >= data.pageCount) break
  }
  throw new Error(`蒲公英找不到版本 ${buildKey} 对应的 App`)
}

async function myBuilds() {
  const builds = []
  for (let page = 1; ; page++) {
    const data = await jsonRequest('/listMy', { _api_key: apiKey, page })
    builds.push(...(Array.isArray(data) ? data : data?.list || []))
    if (!data?.pageCount || page >= data.pageCount) return builds
  }
}

function packageName(label) {
  return label === 'phone' ? 'cn.young.livetv' : 'cn.young.livetv.tv'
}

function latest(prefix) {
  const files = readdirSync(dist).filter(name => name.startsWith(prefix) && name.endsWith('.apk'))
  if (!files.length) throw new Error(`找不到 ${prefix} APK`)
  return join(dist, files.sort().at(-1))
}

for (const [label, prefix] of [['phone', 'LiveTV-phone-'], ['tv', 'LiveTV-tv-']]) {
  const filename = basename(latest(prefix))
  const version = filename.match(/-(\d+(?:\.\d+)+)\.apk$/)?.[1]
  const existing = (await myBuilds())
    .filter(item => item.buildIdentifier === packageName(label) && (!version || item.buildVersion === version))
    .sort((a, b) => String(b.buildCreated).localeCompare(String(a.buildCreated)))[0]
  const result = existing || await upload(join(dist, filename), label)
  if (existing) console.log(`${label}: existing uploaded build reused`)
  else console.log(`${label}: upload complete`)
  await keepOnlyLatest(existing?.appKey || await appKeyForBuild(result.buildKey), result.buildKey, label)
}
