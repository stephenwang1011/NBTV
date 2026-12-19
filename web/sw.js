self.addEventListener('install',()=>self.skipWaiting())
self.addEventListener('activate',e=>e.waitUntil(self.clients.claim()))
self.addEventListener('fetch',e=>{
  const u=new URL(e.request.url)
  if(u.origin!==self.location.origin||e.request.method!=='GET'||!/^\/(live\.css|icons\.js|live\.js|live\.webmanifest)$/.test(u.pathname)||!/^\?v=[a-f0-9]{32}$/.test(u.search)) return
  e.respondWith((async()=>{
    const cache=await caches.open('live-static')
    const hit=await cache.match(e.request)
    if(hit) return hit
    const response=await fetch(e.request)
    if(response.ok&&response.headers.get('Cache-Control')?.includes('immutable')) {
      for(const old of await cache.keys()) if(new URL(old.url).pathname===u.pathname) await cache.delete(old)
      await cache.put(e.request,response.clone())
    }
    return response
  })())
})
