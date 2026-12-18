// Standalone production bundle of the actual HE Vue component, for the loopback QA server.
import { createRequire } from 'node:module'
import { resolve, join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { mkdirSync, writeFileSync } from 'node:fs'
const root = resolve('../HE_manager/frontend')
const require = createRequire(join(root,'package.json'))
const { build } = await import(pathToFileURL(require.resolve('vite')))
const plugin = (await import(pathToFileURL(require.resolve('@vitejs/plugin-vue')))).default
const outDir = resolve('build/motion-audit/web')
mkdirSync(outDir,{recursive:true})
const entry = join(outDir,'entry.js')
writeFileSync(entry, `
import {createApp} from 'vue'
import Stage from '/src/crosscore/CrossCoreStage.vue'
const skin = new URLSearchParams(location.search).get('skin')
createApp(Stage, {skin}).mount('#app')
const ready = setInterval(()=>{
  const c=document.querySelector('.host canvas')
  if(c && document.querySelector('.controls')){
    clearInterval(ready)
    requestAnimationFrame(()=>console.log('motion-ready '+c.width+'x'+c.height))
  }
},50)
`)
writeFileSync(join(outDir,'index.html'),`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<style>body{margin:0;background:#101216}#app .stage{height:100dvh;border-radius:0}canvas{display:block}</style>
<div id="app"></div><script type="module" src="/bench.js"></script>`)
await build({
  root, plugins:[plugin()],configFile:false,publicDir:false,
  define:{__HE_NEUTRAL__:JSON.stringify({light:{},dark:{}})},
  resolve:{dedupe:['vue']},
  build:{outDir, emptyOutDir:false, rollupOptions:{input:entry,output:{entryFileNames:'bench.js',assetFileNames:'[name][extname]'}}}
})
const { readdirSync, appendFileSync } = await import('node:fs')
for (const f of readdirSync(outDir)) if(f.endsWith('.css')) appendFileSync(join(outDir,'index.html'),'<link rel="stylesheet" href="/'+f+'">')
