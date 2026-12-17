// Node 22+. Run from any directory. Credentials and model copies stay outside all build contexts.
import { randomBytes } from 'node:crypto'
import { existsSync, mkdirSync, writeFileSync, copyFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'
import { spawnSync } from 'node:child_process'
const root = fileURLToPath(new URL('../', import.meta.url))
process.chdir(root)
const action = process.argv[2] ?? 'check'
if(!['check','up','test','down'].includes(action)) throw Error('Use check, up, test or down')
const file = '.flowmind/private/compose.env'
mkdirSync('.flowmind/private',{recursive:true,mode:0o700})
if(!existsSync(file)){
  if(action==='down') throw Error('Missing compose.env')
  const keys=['PG_ADMIN_PASSWORD','PG_APP_PASSWORD','REDIS_PASSWORD','RABBIT_PASSWORD','JWT_KEY','METRICS_KEY']
  writeFileSync(file,keys.map(k=>k+'='+randomBytes(32).toString('hex')).join('\n')+'\n',{flag:'wx',mode:0o600})
}
const models = '.flowmind/compose-models'
mkdirSync(models,{recursive:true})
const source = process.env.FLOWMIND_EMBED_DIR || '../DevTools/FlowMindModels/bge-small-zh-v1.5'
if(action==='up'){
  for(const name of ['tokenizer.json','model_quantized.onnx']){
    const target=join(models,name)
    if(!existsSync(target) && existsSync(join(source,name))) copyFileSync(join(source,name),target)
    if(!existsSync(target)) console.warn('Optional document embedding file unavailable: '+name)
  }
}
function run(bin,args){
  const cmd=spawnSync(bin,args,{stdio:'inherit',timeout:bin==='docker' && args[0]==='info'?30000:undefined})
  if(cmd.error?.code==='ETIMEDOUT'){
    console.error('Docker engine not responding. Check Docker Desktop and WSL, then retry. No container was changed.')
    process.exit(1)
  }
  if(cmd.error) throw cmd.error
  if(cmd.status!==0) process.exit(cmd.status??1)
}
const compose=(...args)=>run('docker',['compose','--env-file',file,...args])
compose('config','--quiet')
console.log('Compose configuration valid')
if(action!=='check'){
  run('docker',['info','--format','Engine {{.ServerVersion}}'])
  if(action==='down') compose('down')
  if(action==='up') compose('up','-d','--build','--wait','--wait-timeout','300')
  if(action==='up'||action==='test'){
    compose('ps')
    run(process.execPath,['scripts/smoke.mjs','http://127.0.0.1:15173'])
  }
}
