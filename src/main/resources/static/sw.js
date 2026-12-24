const cacheName='krik-shell-v2'
self.addEventListener('install',event=>{
  event.waitUntil(caches.open(cacheName).then(cache=>cache.addAll(['/','/app.js','/stadium.js','/style.css','/icon.svg','/manifest.webmanifest'])))
})
self.addEventListener('fetch',event=>{
  const url=new URL(event.request.url)
  if(url.origin!==location.origin || !['/','/style.css','/app.js','/stadium.js','/icon.svg','/manifest.webmanifest'].includes(url.pathname)) return
  event.respondWith(fetch(event.request).catch(()=>caches.match(url.pathname)))
})
