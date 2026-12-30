#!/usr/bin/env node
// 主流程 E2E：注册→入驻→审核→发布→搜索→详情→加购→下单→支付→发货→收货→退款→同意
const BASE = process.env.TB_E2E_BASE_URL || 'http://localhost:8080'
const ADMIN_PHONE = process.env.TB_ADMIN_PHONE || ''
const ADMIN_PASSWORD = process.env.TB_ADMIN_PASSWORD || ''
const CALLBACK_SECRET = process.env.TB_PAYMENT_CALLBACK_SECRET || ''

let passed = 0
let failed = 0
const failures = []

function assert(cond, message) {
  if (!cond) throw new Error(message)
}

async function call(method, path, { token, body, headers = {}, raw = false } = {}) {
  const h = { ...headers }
  if (token) h.Authorization = `Bearer ${token}`
  if (body !== undefined) h['Content-Type'] = 'application/json'
  const res = await fetch(BASE + path, {
    method,
    headers: h,
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const text = await res.text()
  let json = null
  try { json = text ? JSON.parse(text) : null } catch (e) { /* ignore */ }
  if (raw) return { status: res.status, json, text }
  if (!json || typeof json.code !== 'number') {
    throw new Error(`${method} ${path} 响应格式异常 status=${res.status}`)
  }
  return { status: res.status, code: json.code, message: json.message, data: json.data }
}

async function expectOk(promise, label) {
  const r = await promise
  assert(r.code === 0, `${label} 期望 code=0，实际 code=${r.code} message=${r.message}`)
  return r.data
}

async function expectCode(promise, code, label) {
  const r = await promise
  assert(r.code === code, `${label} 期望 code=${code}，实际 code=${r.code} message=${r.message}`)
  return r
}

async function step(name, fn) {
  try {
    await fn()
    passed++
    console.log(`[PASS] step=${name}`)
  } catch (e) {
    failed++
    failures.push({ name, message: e.message })
    console.log(`[FAIL] step=${name} reason=${e.message}`)
  }
}

function uniqueSuffix() {
  return `${Date.now().toString().slice(-6)}${Math.floor(Math.random() * 900 + 100)}`
}

async function main() {
  if (!ADMIN_PHONE || !ADMIN_PASSWORD) {
    console.error('缺少环境变量：TB_ADMIN_PHONE / TB_ADMIN_PASSWORD')
    process.exit(1)
  }
  const suffix = uniqueSuffix()
  const buyerPhone = `139${suffix.padStart(8, '0').slice(-8)}`
  const password = 'Abc12345'
  const nickname = 'e2e买家'
  let buyerToken = null
  let adminToken = null
  let rootCategoryId = null
  let childCategoryId = null
  let leafCategoryId = null
  let materialAttrId = null
  let sizeAttrId = null
  let spuId = null
  let skuSId = null
  let skuMId = null
  let orderNo = null
  let paymentNo = null
  let refundNo = null

  await step('register-buyer', async () => {
    const data = await expectOk(call('POST', '/api/auth/register', {
      body: { phone: buyerPhone, password, nickname }
    }), '注册')
    assert(data.userId, 'userId 为空')
  })

  await step('login-buyer-and-admin', async () => {
    const buyer = await expectOk(call('POST', '/api/auth/login', {
      body: { phone: buyerPhone, password }
    }), '买家登录')
    buyerToken = buyer.token
    assert(buyerToken, '买家 token 为空')
    const admin = await expectOk(call('POST', '/api/auth/login', {
      body: { phone: ADMIN_PHONE, password: ADMIN_PASSWORD }
    }), '管理员登录')
    adminToken = admin.token
    assert(adminToken, '管理员 token 为空')
  })

  await step('create-categories', async () => {
    const root = await expectOk(call('POST', '/api/admin/categories', {
      token: adminToken,
      body: { code: `c${suffix}a`, name: `女装${suffix}` }
    }), '创建一级类目')
    rootCategoryId = root.id
    const child = await expectOk(call('POST', '/api/admin/categories', {
      token: adminToken,
      body: { parentId: rootCategoryId, code: `c${suffix}b`, name: '连衣裙' }
    }), '创建二级类目')
    childCategoryId = child.id
    const leaf = await expectOk(call('POST', '/api/admin/categories', {
      token: adminToken,
      body: { parentId: childCategoryId, code: `c${suffix}c`, name: '长裙' }
    }), '创建三级类目')
    leafCategoryId = leaf.id
    assert(leaf.level === 3, '三级类目 level 应为 3')
  })

  await step('create-attributes', async () => {
    const material = await expectOk(call('POST', `/api/admin/categories/${leafCategoryId}/attributes`, {
      token: adminToken,
      body: { name: '材质', type: 'SELECT', required: true, spec: false, sort: 1,
        options: [{ value: '棉', sort: 1 }, { value: '涤纶', sort: 2 }] }
    }), '创建材质属性')
    materialAttrId = material.id
    const size = await expectOk(call('POST', `/api/admin/categories/${leafCategoryId}/attributes`, {
      token: adminToken,
      body: { name: '尺码', type: 'SELECT', required: false, spec: true, sort: 2,
        options: [{ value: 'S', sort: 1 }, { value: 'M', sort: 2 }, { value: 'L', sort: 3 }] }
    }), '创建尺码属性')
    sizeAttrId = size.id
  })

  await step('shop-apply', async () => {
    const data = await expectOk(call('POST', '/api/merchant/shops', {
      token: buyerToken,
      body: { shopName: `E2E店${suffix}`, mainCategoryId: leafCategoryId,
        contactName: '张三', contactPhone: buyerPhone }
    }), '入驻申请')
    assert(data.status === 'PENDING_REVIEW', '店铺状态应为 PENDING_REVIEW')
  })

  await step('shop-audit', async () => {
    const mine = await expectOk(call('GET', '/api/merchant/shops/mine', { token: buyerToken }), '查询我的店铺')
    const shopId = mine.shopId
    const audited = await expectOk(call('POST', `/api/admin/shops/${shopId}/audit`, {
      token: adminToken,
      body: { approved: true }
    }), '审核通过')
    assert(audited.status === 'ACTIVE', '店铺应 ACTIVE')
    const me = await expectOk(call('GET', '/api/auth/me', { token: buyerToken }), '/me')
    assert(me.roles.includes('MERCHANT'), '/me 应包含 MERCHANT')
  })

  await step('shop-shipping', async () => {
    const data = await expectOk(call('PUT', '/api/merchant/shops/mine/shipping', {
      token: buyerToken,
      body: { shippingFee: 800 }
    }), '设置运费')
    assert(data.shippingFee === 800, '运费应为 800')
  })

  await step('product-create-on-sale', async () => {
    const created = await expectOk(call('POST', '/api/merchant/products', {
      token: buyerToken,
      body: {
        categoryId: leafCategoryId,
        title: `E2E连衣裙${suffix}`,
        images: ['https://example.com/a.jpg'],
        attributes: [{ attributeId: materialAttrId, value: '棉' }],
        skus: [
          { price: 1999, stock: 10, specs: [{ attributeId: sizeAttrId, value: 'S' }] },
          { price: 2099, stock: 5, specs: [{ attributeId: sizeAttrId, value: 'M' }] }
        ]
      }
    }), '创建草稿')
    spuId = created.spuId
    assert(created.status === 'DRAFT', '草稿状态应为 DRAFT')
    const onSale = await expectOk(call('POST', `/api/merchant/products/${spuId}/on-sale`, { token: buyerToken }), '上架')
    assert(onSale.status === 'ON_SALE', '应 ON_SALE')
    const detail = await expectOk(call('GET', `/api/merchant/products/${spuId}`, { token: buyerToken }), '商家详情')
    assert(detail.skus.length === 2, '应有 2 个 SKU')
    skuSId = detail.skus.find(s => s.specs.some(x => x.value === 'S')).skuId
    skuMId = detail.skus.find(s => s.specs.some(x => x.value === 'M')).skuId
  })

  await step('search-and-detail', async () => {
    const found = await expectOk(call('GET', `/api/products/search?keyword=${encodeURIComponent('E2E连衣裙' + suffix)}&page=1&size=20`), '搜索')
    assert(found.list.some(p => p.spuId === spuId), '搜索应命中新商品')
    const detail = await expectOk(call('GET', `/api/products/${spuId}`), '详情')
    assert(detail.skus.length === 2, '详情应有 2 个 SKU')
    const sSku = await expectOk(call('GET', `/api/products/${spuId}/skus?specs=${encodeURIComponent('尺码:S')}`), '按规格选SKU')
    assert(sSku.skuId === skuSId, '应返回 S SKU')
  })

  await step('cart-and-order', async () => {
    const added = await expectOk(call('POST', '/api/cart', {
      token: buyerToken, body: { skuId: skuSId, quantity: 1 }
    }), '加购')
    const idemKey = `e2e-${suffix}-${Math.random().toString(36).slice(2, 10)}`
    const created = await expectOk(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': idemKey },
      body: {
        source: 'CART',
        cartItemIds: [added.cartItemId],
        address: { receiver: '张三', phone: buyerPhone, province: '浙江省', city: '杭州市', district: '西湖区', detail: '文三路 1 号' }
      }
    }), '下单')
    assert(created.orders.length === 1, '应生成 1 个订单')
    const o = created.orders[0]
    orderNo = o.orderNo
    assert(o.itemAmount === 1999 && o.shippingFee === 800 && o.payAmount === 2799, '订单金额应为 1999+800=2799')
    assert(o.status === 'PENDING_PAYMENT', '订单应 PENDING_PAYMENT')
    const replay = await expectOk(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': idemKey },
      body: {
        source: 'CART',
        cartItemIds: [added.cartItemId],
        address: { receiver: '张三', phone: buyerPhone, province: '浙江省', city: '杭州市', district: '西湖区', detail: '文三路 1 号' }
      }
    }), '幂等重放')
    assert(replay.orders[0].orderNo === orderNo, '幂等重放应返回同一订单')
    const detail = await expectOk(call('GET', `/api/products/${spuId}`), '库存检查')
    const sSku = detail.skus.find(s => s.skuId === skuSId)
    assert(sSku.availableStock === 9, '可售应为 9')
  })

  await step('payment-sandbox', async () => {
    const pay = await expectOk(call('POST', `/api/orders/${orderNo}/payments`, { token: buyerToken, body: {} }), '创建支付单')
    paymentNo = pay.paymentNo
    assert(pay.amount === 2799 && pay.status === 'INIT', '支付单金额/状态不正确')
    const result = await expectOk(call('POST', `/api/payments/${paymentNo}/sandbox/pay`, {
      token: buyerToken, body: { result: 'SUCCESS' }
    }), '沙箱支付')
    assert(result.paymentStatus === 'SUCCESS' && result.orderStatus === 'PAID', '支付后应为 SUCCESS/PAID')
    const detail = await expectOk(call('GET', `/api/products/${spuId}`), '库存检查')
    const sSku = detail.skus.find(s => s.skuId === skuSId)
    assert(sSku.availableStock === 9, '支付后可售应为 9（sold=1）')
  })

  await step('merchant-ship', async () => {
    const trackingNo = `SF${suffix}${Math.floor(Math.random() * 1000)}`
    const shipped = await expectOk(call('POST', `/api/merchant/orders/${orderNo}/ship`, {
      token: buyerToken, body: { logisticsCompany: 'SF', trackingNo }
    }), '发货')
    assert(shipped.status === 'SHIPPED', '订单应 SHIPPED')
    const logistics = await expectOk(call('GET', `/api/orders/${orderNo}/logistics`, { token: buyerToken }), '物流查询')
    assert(logistics.trackingNo === trackingNo && logistics.nodes.length >= 1, '物流信息不正确')
  })

  await step('buyer-confirm', async () => {
    const confirmed = await expectOk(call('POST', `/api/orders/${orderNo}/confirm`, { token: buyerToken }), '确认收货')
    assert(confirmed.status === 'COMPLETED', '订单应 COMPLETED')
  })

  await step('refund-apply', async () => {
    const applied = await expectOk(call('POST', `/api/orders/${orderNo}/refunds`, {
      token: buyerToken, body: { reason: '不想要了' }
    }), '申请退款')
    refundNo = applied.refundNo
    assert(applied.status === 'PENDING_MERCHANT' && applied.orderStatus === 'REFUNDING', '退款单/订单状态不正确')
    assert(applied.amount === 2799, '退款金额应为 2799')
  })

  await step('refund-agree', async () => {
    const agreed = await expectOk(call('POST', `/api/merchant/refunds/${refundNo}/agree`, {
      token: buyerToken, body: {}
    }), '同意退款')
    assert(agreed.status === 'REFUNDED' && agreed.orderStatus === 'REFUNDED', '应 REFUNDED')
    const detail = await expectOk(call('GET', `/api/products/${spuId}`), '库存检查')
    const sSku = detail.skus.find(s => s.skuId === skuSId)
    assert(sSku.availableStock === 10, '退款后可售应恢复为 10')
  })

  // 异常用例集
  await step('exception-40001-register-invalid', async () => {
    await expectCode(call('POST', '/api/auth/register', { body: { phone: '123', password: 'x', nickname: '' } }), 40001, '非法注册')
  })

  await step('exception-40100-no-token', async () => {
    await expectCode(call('GET', '/api/orders'), 40100, '未登录访问订单')
    await expectCode(call('GET', '/api/cart'), 40100, '未登录访问购物车')
    await expectCode(call('GET', '/api/messages'), 40100, '未登录访问消息')
  })

  await step('exception-40300-forbidden', async () => {
    const otherPhone = `138${suffix.padStart(8, '0').slice(-8)}`
    await expectOk(call('POST', '/api/auth/register', {
      body: { phone: otherPhone, password, nickname: '普通买家' }
    }), '注册普通买家')
    const other = await expectOk(call('POST', '/api/auth/login', {
      body: { phone: otherPhone, password }
    }), '普通买家登录')
    await expectCode(call('GET', '/api/admin/dashboard/summary', { token: other.token }), 40300, '买家访问后台')
    await expectCode(call('GET', '/api/merchant/products', { token: other.token }), 40300, '买家访问商家商品端点')
    await expectCode(call('GET', '/api/orders/999999999', { token: other.token }), 40400, '不存在订单')
  })

  await step('exception-40400-not-found', async () => {
    await expectCode(call('GET', '/api/products/999999999'), 40400, '不存在商品')
    await expectCode(call('GET', '/api/payments/999999999', { token: buyerToken }), 40400, '不存在支付单')
  })

  await step('exception-40901-stock-shortage', async () => {
    await expectCode(call('POST', '/api/cart', { token: buyerToken, body: { skuId: skuMId, quantity: 99 } }), 40901, '超库存加购')
  })

  await step('exception-40902-invalid-state', async () => {
    await expectCode(call('POST', `/api/merchant/products/${spuId}/on-sale`, { token: buyerToken }), 40902, 'ON_SALE 再次上架')
    await expectCode(call('POST', `/api/orders/${orderNo}/confirm`, { token: buyerToken }), 40902, 'REFUNDED 确认收货')
    await expectCode(call('POST', `/api/merchant/refunds/${refundNo}/agree`, { token: buyerToken, body: {} }), 40902, '重复同意退款')
  })

  await step('exception-40001-idempotency-digest-conflict', async () => {
    const idemKey = `e2e-conflict-${suffix}`
    await expectOk(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': idemKey },
      body: {
        source: 'BUY_NOW', skuId: skuSId, quantity: 1,
        address: { receiver: '张三', phone: buyerPhone, province: '浙江省', city: '杭州市', district: '西湖区', detail: '文三路 1 号' }
      }
    }), '首次下单')
    await expectCode(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': idemKey },
      body: {
        source: 'BUY_NOW', skuId: skuSId, quantity: 2,
        address: { receiver: '张三', phone: buyerPhone, province: '浙江省', city: '杭州市', district: '西湖区', detail: '文三路 1 号' }
      }
    }), 40001, '同键不同摘要')
  })

  await step('exception-40300-callback-bad-signature', async () => {
    const r = await call('POST', '/api/payments/notify', {
      headers: { 'X-Pay-Signature': 'bad', 'X-Pay-Timestamp': String(Math.floor(Date.now() / 1000)) },
      body: { notifyId: `bad-${suffix}`, paymentNo: paymentNo || '1', amount: 2799, result: 'SUCCESS' }
    })
    assert(r.code === 40300, `验签失败应 40300，实际 ${r.code}`)
  })

  await step('response-no-internal-details', async () => {
    const r = await call('GET', '/api/products/999999999', { raw: true })
    const text = r.text || ''
    assert(!/Exception|java\.|com\.tb\.|SQL|stack/i.test(text), '错误响应不应包含堆栈/类名/SQL')
  })

  console.log(`summary passed=${passed} failed=${failed} total=${passed + failed}`)
  if (failures.length) {
    for (const f of failures) console.log(`FAILED step=${f.name} reason=${f.message}`)
    process.exit(1)
  }
}

main().catch((e) => {
  console.error('E2E 执行失败：', e.message)
  process.exit(1)
})
