// Node 22+. Run from any directory. Credentials and model copies stay outside all build contexts.
import { randomBytes } from 'node:crypto'
import assert from 'node:assert/strict'
import { existsSync, mkdirSync, writeFileSync, copyFileSync, readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'
import { spawnSync } from 'node:child_process'
const root = fileURLToPath(new URL('../', import.meta.url))
process.chdir(root)
const action = process.argv[2] ?? 'check'
if(!['check','up','start','test','down'].includes(action)) throw Error('Use check, up, start, test or down')
const file = '.flowmind/private/compose.env'
mkdirSync('.flowmind/private',{recursive:true,mode:0o700})
if(!existsSync(file)){
  if(!['check','up'].includes(action)) throw Error('Missing compose.env. Restore the original credentials.')
  const keys=['PG_ADMIN_PASSWORD','PG_APP_PASSWORD','REDIS_PASSWORD','RABBIT_PASSWORD','JWT_KEY','METRICS_KEY']
  writeFileSync(file,keys.map(k=>k+'='+randomBytes(32).toString('hex')).join('\n')+'\n',{flag:'wx',mode:0o600})
}
const models = '.flowmind/compose-models'
const sftKey='.flowmind/private/sft.key'
if(existsSync(sftKey)) process.env.FLOWMIND_SFT_KEY ??= readFileSync(sftKey,'utf8').trim()
mkdirSync(models,{recursive:true})
const reranker=join(models,'reranker')
const weights=['tokenizer.json','model_quantized.onnx']
const rankSource=process.env.FLOWMIND_RERANK_DIR || '../DevTools/FlowMindModels/bge-reranker-base'
if(action==='up' && weights.every(name=>existsSync(join(rankSource,name)))){
  mkdirSync(reranker,{recursive:true})
  for(const name of weights) copyFileSync(join(rankSource,name),join(reranker,name))
}
if(weights.every(name=>existsSync(join(reranker,name)))) process.env.FLOWMIND_RAG_RECOVER ??= 'true'
const source = process.env.FLOWMIND_EMBED_DIR || '../DevTools/FlowMindModels/bge-small-zh-v1.5'
if(action==='up'){
  for(const name of ['tokenizer.json','model_quantized.onnx']){
    const target=join(models,name)
    if(!existsSync(target) && existsSync(join(source,name))) copyFileSync(join(source,name),target)
    if(!existsSync(target)) console.warn('Optional document embedding file unavailable: '+name)
  }
}
function run(bin,args,capture=false){
  const cmd=spawnSync(bin,args,{
    stdio:capture?['ignore','pipe','inherit']:'inherit',
    encoding:'utf8',
    timeout:capture?45000:bin==='docker' && args[0]==='info'?30000:undefined
  })
  if(cmd.error?.code==='ETIMEDOUT'){
    console.error('Docker command timed out. Check Docker Desktop and service status, then retry.')
    process.exit(1)
  }
  if(cmd.error) throw cmd.error
  if(cmd.status!==0) process.exit(cmd.status??1)
  return cmd.stdout?.trim()
}
const modelConfig='.flowmind/private/content-model.txt'
const modelPath=process.env.FLOWMIND_CONTENT_GGUF || (existsSync(modelConfig)?readFileSync(modelConfig,'utf8').trim():'')
const prefix=['compose','--env-file',file,'-f','compose.yaml']
if(modelPath){
  process.env.FLOWMIND_CONTENT_GGUF=modelPath.replaceAll('\\','/')
  if(/(?:^|\/)qwen2\.5-1\.5b-instruct-q4_k_m\.gguf$/i.test(process.env.FLOWMIND_CONTENT_GGUF))
    process.env.FLOWMIND_LOCAL_NAME='qwen2.5-1.5b-instruct-q4_k_m'
  prefix.push('-f','compose.content.yaml')
}
const compose=(...args)=>run('docker',[...prefix,...args])
const readCompose=(...args)=>run('docker',[...prefix,...args],true)

async function verifyDeployment(){
  const running=readCompose('ps','--services','--status','running')
  const expected=['ai','postgres','rabbit','redis','server','web']
  if(modelPath) expected.push('copy-model')
  assert.deepEqual(running.split(/\s+/).sort(),expected.sort())
  // Check the port belongs to this project before creating test accounts.
  const address=readCompose('port','web','8080')
  assert.equal(address,'127.0.0.1:15173')
  const origin='http://'+address
  for(const [path,status] of [
    ['/',200],['/api/health',200],['/api/notifications/tickets',401],['/actuator/prometheus',404]
  ]){
    const res=await fetch(origin+path,{redirect:'manual',signal:AbortSignal.timeout(10000)})
    await res.body?.cancel()
    assert.equal(res.status,status,path+' expected HTTP '+status+', got '+res.status)
  }
  console.log('OK: running services, loopback web port and API access checks')
  run(process.execPath,['scripts/smoke.mjs',origin])
  const queues=readCompose('exec','-T','rabbit','rabbitmqctl','-q','list_queues','name','consumers')
  assert.match(queues,/^flowmind\.ticket\.resolved\.v1\s+[1-9]\d*\s*$/m,'Missing ticket notification consumer')
  console.log('OK: RabbitMQ ticket notification consumer is connected')
}
compose('config','--quiet')
console.log('Compose configuration valid')
if(action!=='check'){
  run('docker',['info','--format','Engine {{.ServerVersion}}'])
  if(action==='down') compose('down')
  if(action==='up'||action==='start'){
    const build=action==='up'?['--build']:['--no-build','--pull','never']
    compose('up','-d',...build,'--wait','--wait-timeout','300')
  }
  if(action==='up'||action==='test'){
    compose('ps')
    await verifyDeployment()
  }
}
