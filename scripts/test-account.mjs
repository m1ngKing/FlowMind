// Node 22+. Run only against a disposable local test workspace. Uses the public HTTP API.
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const origin = process.argv[2] || 'http://127.0.0.1:15173'
if (!/^http:\/\/127\.0\.0\.1:\d+$/.test(origin)) throw Error('Expected a local test port')
export async function account(owner) {
  const cookies = new Map()
  let token = ''
  async function api(path, method = 'GET', body, status = 200) {
    const upload = body instanceof FormData
    const res = await fetch(origin+'/api'+path, {
      method,redirect:'error',signal:AbortSignal.timeout(130000),
      headers:{ Cookie:[...cookies.values()].join('; '), ...(upload?{}:{'Content-Type':'application/json'}),'X-XSRF-TOKEN':token },
      body:upload ? body : JSON.stringify(body)
    })
    for (const cookie of res.headers.getSetCookie()) cookies.set(cookie.split('=')[0],cookie.split(';')[0])
    assert.equal(res.status,status,method+' '+path+' returned '+res.status)
    const text = await res.text()
    return text ? JSON.parse(text) : null
  }
  token = (await api('/auth/session')).csrf
  const email = randomUUID()+'@example.invalid'
  const invite = owner ? (await owner('/team/invites','POST',{email,role:'EDITOR'})).code : null
  await api('/auth/register','POST',{email,password:randomUUID(),name:owner?'申请人':'值班客服',organization:'部署验收',invite})
  return api
}
