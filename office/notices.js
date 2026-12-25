import {readFileSync, readdirSync, writeFileSync, existsSync} from 'node:fs'
import {join} from 'node:path'

// Preserve upstream notices, including licenses for engines bundled into workers.
export function notices() {
  const packages = JSON.parse(readFileSync('package-lock.json','utf8')).packages
  const seen = new Map()
  for (const [dir, info] of Object.entries(packages)) {
    if (!dir || !existsSync(dir) || info.os) continue
    for (const folder of [dir, join(dir,'dist')]) {
      if (!existsSync(folder)) continue
      for (const name of readdirSync(folder,{withFileTypes:true})) {
        if (!name.isFile() || !/(license|notice|copying)/i.test(name.name)) continue
        const body = readFileSync(join(folder,name.name),'utf8').trim()
        if (!seen.has(body)) seen.set(body,[])
        seen.get(body).push(dir.slice(13)+' '+info.version+' / '+name.name)
      }
    }
  }
  const text = [...seen].map(([body, names])=>names.join('\n')+'\n\n'+body).join('\n\n---\n\n')
  writeFileSync('../app/build/generated/officeAssets/office/THIRD_PARTY_NOTICES.txt',text)
}
