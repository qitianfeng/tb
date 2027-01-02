#!/usr/bin/env node
// 并发下单压测：库存 10、100 并发各买 1，成功数应等于库存数，其余 40901
const args = process.argv.slice(2)
function arg(name, def) {
  const i = args.indexOf(`--${name}`)
  return i >= 0 && args[i + 1] !== undefined ? args[i + 1] : def
}
const BASE = arg('base-url', 'http://localhost:8080')
const SKU_ID = arg('sku-id', '')
const STOCK = Number(arg('stock', '10'))
const CONCURRENCY = Number(arg('concurrency', '100'))
const RUNS = Number(arg('runs', '3'))

async function call(method, path, { token, body, headers = {} } = {}) {
  const h = { ...headers }
  if (token) h.Authorization = `Bearer ${token}`
  if (body !== undefined) h['Content-Type'] = 'application/json'
  const res = await fetch(BASE + path, { method, headers: h, body: body === undefined ? undefined : JSON.stringify(body) })
  const text = await res.text()
  let json = null
  try { json = text ? JSON.parse(text) : null } catch (e) { /* ignore */ }
  return { status: res.status, code: json && json.code, data: json && json.data, message: json && json.message }
}

async function main() {
  if (!SKU_ID) { console.error('缺少 --sku-id'); process.exit(1) }
  const phone = `137${String(Date.now()).slice(-6)}${Math.floor(Math.random() * 90 + 10)}`
  const password = 'Abc12345'
  let reg = await call('POST', '/api/auth/register', { body: { phone, password, nickname: '压测买家' } })
  if (reg.code !== 0) { console.error('注册失败 code=' + reg.code); process.exit(1) }
  let login = await call('POST', '/api/auth/login', { body: { phone, password } })
  if (login.code !== 0) { console.error('登录失败 code=' + login.code); process.exit(1) }
  const token = login.data.token
  const address = { receiver: '压测', phone, province: '浙江省', city: '杭州市', district: '西湖区', detail: '测试地址 1 号' }

  let allOk = true
  for (let run = 1; run <= RUNS; run++) {
    const results = await Promise.all(Array.from({ length: CONCURRENCY }, (_, i) =>
      call('POST', '/api/orders', {
        token,
        headers: { 'Idempotency-Key': `load-${Date.now()}-${run}-${i}-${Math.random().toString(36).slice(2, 8)}` },
        body: { source: 'BUY_NOW', skuId: SKU_ID, quantity: 1, address }
      })
    ))
    let success = 0, fail40901 = 0, other = 0
    for (const r of results) {
      if (r.code === 0) success++
      else if (r.code === 40901) fail40901++
      else other++
    }
    const detail = await call('GET', `/api/products/${SKU_ID}`)
    let available = null
    if (detail.code === 0 && detail.data && detail.data.skus) {
      const sku = detail.data.skus.find(s => s.skuId === SKU_ID)
      if (sku) available = sku.availableStock
    }
    console.log(`run=${run} stock=${STOCK} concurrency=${CONCURRENCY} success=${success} fail40901=${fail40901} other=${other} available=${available}`)
    const expectedSuccess = Math.min(STOCK, CONCURRENCY)
    if (success !== expectedSuccess || other !== 0 || (available !== null && available !== Math.max(0, STOCK - expectedSuccess))) {
      allOk = false
    }
  }
  process.exit(allOk ? 0 : 1)
}

main().catch((e) => { console.error('压测执行失败：', e.message); process.exit(1) })
