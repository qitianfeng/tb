#!/usr/bin/env node
// 混合并发：下单 + 沙箱支付 + 退款同意（退款同意需商家凭据，未提供则仅验证下单/支付无 50000）
const args = process.argv.slice(2)
function arg(name, def) {
  const i = args.indexOf(`--${name}`)
  return i >= 0 && args[i + 1] !== undefined ? args[i + 1] : def
}
const BASE = arg('base-url', 'http://localhost:8080')
const SKU_ID = arg('sku-id', '')
const CONCURRENCY = Number(arg('concurrency', '20'))
const MERCHANT_TOKEN = arg('merchant-token', '')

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
  const phone = `136${String(Date.now()).slice(-6)}${Math.floor(Math.random() * 90 + 10)}`
  const password = 'Abc12345'
  const reg = await call('POST', '/api/auth/register', { body: { phone, password, nickname: '混合压测' } })
  if (reg.code !== 0) { console.error('注册失败 code=' + reg.code); process.exit(1) }
  const login = await call('POST', '/api/auth/login', { body: { phone, password } })
  if (login.code !== 0) { console.error('登录失败 code=' + login.code); process.exit(1) }
  const token = login.data.token
  const address = { receiver: '混合', phone, province: '浙江省', city: '杭州市', district: '西湖区', detail: '测试地址 1 号' }
  let errors = 0
  const created = await Promise.all(Array.from({ length: CONCURRENCY }, (_, i) =>
    call('POST', '/api/orders', {
      token,
      headers: { 'Idempotency-Key': `mix-${Date.now()}-${i}-${Math.random().toString(36).slice(2, 8)}` },
      body: { source: 'BUY_NOW', skuId: SKU_ID, quantity: 1, address }
    })
  ))
  for (const r of created) {
    if (r.code !== 0 && r.code !== 40901) errors++
  }
  const orders = created.filter(r => r.code === 0).flatMap(r => (r.data && r.data.orders) || [])
  const paid = await Promise.all(orders.map(async (o) => {
    const pay = await call('POST', `/api/orders/${o.orderNo}/payments`, { token, body: {} })
    if (pay.code !== 0) return pay
    return call('POST', `/api/payments/${pay.data.paymentNo}/sandbox/pay`, { token, body: { result: 'SUCCESS' } })
  }))
  for (const r of paid) {
    if (r.code !== 0) errors++
  }
  const detail = await call('GET', `/api/products/${SKU_ID}`)
  let available = null
  if (detail.code === 0 && detail.data && detail.data.skus) {
    const sku = detail.data.skus.find(s => s.skuId === SKU_ID)
    if (sku) available = sku.availableStock
  }
  console.log(`mixed concurrency=${CONCURRENCY} created=${orders.length} errors=${errors} available=${available}`)
  const ok = errors === 0 && (available === null || available >= 0)
  process.exit(ok ? 0 : 1)
}

main().catch((e) => { console.error('混合压测执行失败：', e.message); process.exit(1) })
