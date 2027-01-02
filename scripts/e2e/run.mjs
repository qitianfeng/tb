#!/usr/bin/env node
// 主流程 E2E + 关键异常路径（用户入口均为 HTTP API）。
// 覆盖：注册→入驻→审核→发布→搜索→详情→加购→下单→支付→发货→收货→退款→同意，
// 以及拆单、签名回调幂等、超时关单释放、迟到支付、自动确认、仲裁、退款拒绝/重申、
// 并发不超卖、通知/审计、错误码与越权契约。
import crypto from 'node:crypto'

const BASE = process.env.TB_E2E_BASE_URL || 'http://localhost:8080'
const ADMIN_PHONE = process.env.TB_ADMIN_PHONE || ''
const ADMIN_PASSWORD = process.env.TB_ADMIN_PASSWORD || ''
const CALLBACK_SECRET = process.env.TB_PAYMENT_CALLBACK_SECRET || ''
// 时间类用例的等待上限（需与服务端缩短后的配置匹配，默认由 scripts/e2e/run-e2e.sh 注入）
const TIME_WAIT_MS = Number(process.env.TB_E2E_TIME_WAIT_MS || '45000')
const POLL_INTERVAL_MS = Number(process.env.TB_E2E_POLL_INTERVAL_MS || '500')

let passed = 0
let failed = 0
const failures = []

const CODE_STATUS = { 0: 200, 40001: 400, 40100: 401, 40300: 403, 40400: 404, 40901: 409, 40902: 409, 50000: 500 }

function assert(cond, message) {
  if (!cond) throw new Error(message)
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

async function call(method, path, { token, body, headers = {}, raw = false } = {}) {
  const h = { ...headers }
  if (token) h.Authorization = `Bearer ${token}`
  if (body !== undefined) h['Content-Type'] = 'application/json'
  let res
  try {
    res = await fetch(BASE + path, {
      method,
      headers: h,
      body: body === undefined ? undefined : JSON.stringify(body)
    })
  } catch (e) {
    throw new Error(`${method} ${path} 请求失败：${e.message}`)
  }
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
  if (CODE_STATUS[code] && r.status !== CODE_STATUS[code]) {
    throw new Error(`${label} 期望 HTTP ${CODE_STATUS[code]}，实际 HTTP ${r.status}`)
  }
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

async function waitFor(label, fn, timeoutMs = TIME_WAIT_MS) {
  const deadline = Date.now() + timeoutMs
  let lastError = null
  while (Date.now() < deadline) {
    try {
      const value = await fn()
      if (value) return value
    } catch (e) {
      lastError = e
    }
    await sleep(POLL_INTERVAL_MS)
  }
  throw new Error(`${label} 等待超时 ${timeoutMs}ms${lastError ? `：${lastError.message}` : ''}`)
}

function uniqueSuffix() {
  return `${Date.now().toString().slice(-6)}${Math.floor(Math.random() * 900 + 100)}`
}

function addressFor(phone) {
  return { receiver: '张三', phone, province: '浙江省', city: '杭州市', district: '西湖区', detail: '文三路 1 号' }
}

function signCallback(paymentNo, amount, notifyId, timestamp) {
  return crypto.createHmac('sha256', CALLBACK_SECRET)
    .update(`${paymentNo}|${amount}|${notifyId}|${timestamp}`)
    .digest('hex')
}

async function sendSignedCallback(paymentNo, amount, result, notifyId, timestampOverride) {
  const timestamp = timestampOverride || String(Math.floor(Date.now() / 1000))
  const signature = signCallback(paymentNo, amount, notifyId, timestamp)
  return call('POST', '/api/payments/notify', {
    headers: { 'X-Pay-Signature': signature, 'X-Pay-Timestamp': timestamp },
    body: { notifyId, paymentNo, amount, result }
  })
}

async function registerAndLogin(phone, password, nickname) {
  const reg = await expectOk(call('POST', '/api/auth/register', {
    body: { phone, password, nickname }
  }), '注册')
  assert(reg.userId, 'userId 为空')
  const login = await expectOk(call('POST', '/api/auth/login', {
    body: { phone, password }
  }), '登录')
  assert(login.token, 'token 为空')
  return { userId: reg.userId, token: login.token }
}

async function productDetail(spuId) {
  return expectOk(call('GET', `/api/products/${spuId}`), '商品详情')
}

function skuAvailable(detail, skuId) {
  const sku = detail.skus.find((s) => s.skuId === skuId)
  assert(sku, 'SKU 不存在于商品详情')
  return sku.availableStock
}

async function skuAvailableById(spuId, skuId) {
  return skuAvailable(await productDetail(spuId), skuId)
}

async function createProduct(token, { title, price, stock, specValue = 'S', withRequiredAttr = true, materialAttrId, sizeAttrId, leafCategoryId }) {
  const body = {
    categoryId: leafCategoryId,
    title,
    images: ['https://example.com/e2e.jpg'],
    attributes: withRequiredAttr ? [{ attributeId: materialAttrId, value: '棉' }] : [],
    skus: [{ price, stock, specs: [{ attributeId: sizeAttrId, value: specValue }] }]
  }
  return expectOk(call('POST', '/api/merchant/products', { token, body }), '创建商品')
}

async function buyNow(token, skuId, quantity, phone, idemKey, extra = {}) {
  return expectOk(call('POST', '/api/orders', {
    token,
    headers: { 'Idempotency-Key': idemKey },
    body: { source: 'BUY_NOW', skuId, quantity, address: addressFor(phone), ...extra }
  }), '立即购买下单')
}

async function payOrder(token, orderNo) {
  const pay = await expectOk(call('POST', `/api/orders/${orderNo}/payments`, { token, body: {} }), '创建支付单')
  const result = await expectOk(call('POST', `/api/payments/${pay.paymentNo}/sandbox/pay`, {
    token, body: { result: 'SUCCESS' }
  }), '沙箱支付')
  assert(result.paymentStatus === 'SUCCESS' && result.orderStatus === 'PAID', '支付后应为 SUCCESS/PAID')
  return { paymentNo: pay.paymentNo, amount: pay.amount }
}

async function main() {
  if (!ADMIN_PHONE || !ADMIN_PASSWORD || !CALLBACK_SECRET) {
    console.error('缺少环境变量：TB_ADMIN_PHONE / TB_ADMIN_PASSWORD / TB_PAYMENT_CALLBACK_SECRET')
    process.exit(1)
  }
  const suffix = uniqueSuffix()
  const buyerPhone = `139${suffix.padStart(8, '0').slice(-8)}`
  const password = 'Abc12345'
  const nickname = 'e2e买家'
  let buyerToken = null
  let buyerUserId = null
  let adminToken = null
  let otherToken = null
  let merchantBToken = null
  let rootCategoryId = null
  let childCategoryId = null
  let leafCategoryId = null
  let materialAttrId = null
  let sizeAttrId = null
  let spuId = null
  let skuSId = null
  let skuMId = null
  let shopAId = null
  let shopBId = null
  let shopBSpuId = null
  let shopBSkuId = null
  let callbackSpuId = null
  let callbackSkuId = null
  let concSpuId = null
  let concSkuId = null
  let offSpuId = null
  let badDraftSpuId = null
  let orderNo = null
  let paymentNo = null
  let refundNo = null
  let buyerMessageId = null
  let multiOrderNos = []
  let multiLogisticsOrderNo = null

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
    buyerUserId = buyer.user && buyer.user.id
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
    const tree = await expectOk(call('GET', '/api/categories/tree'), '类目树')
    assert(JSON.stringify(tree).includes(rootCategoryId), '类目树应包含新类目')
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
    const attrs = await expectOk(call('GET', `/api/admin/categories/${leafCategoryId}/attributes`, { token: adminToken }), '属性模板')
    assert(Array.isArray(attrs) && attrs.length === 2, '属性模板应有 2 项')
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
    shopAId = mine.shopId
    const audited = await expectOk(call('POST', `/api/admin/shops/${shopAId}/audit`, {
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

  await step('merchant-attribute-template', async () => {
    const attrs = await expectOk(call('GET', `/api/merchant/categories/${leafCategoryId}/attributes`, {
      token: buyerToken
    }), '商家读取属性模板')
    assert(Array.isArray(attrs) && attrs.length === 2, '商家属性模板应有 2 项')
    await expectCode(call('GET', `/api/merchant/categories/${leafCategoryId}/attributes`), 40100, '未登录读取属性模板')
    await expectCode(call('GET', `/api/merchant/categories/${leafCategoryId}/attributes`, {
      token: adminToken
    }), 40300, '非商家读取属性模板')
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
    skuSId = detail.skus.find((s) => s.specs.some((x) => x.value === 'S')).skuId
    skuMId = detail.skus.find((s) => s.specs.some((x) => x.value === 'M')).skuId
    assert(skuSId && skuMId && skuSId !== skuMId, 'S/M SKU 应存在且不同')
  })

  await step('setup-second-merchant', async () => {
    const phone = `137${suffix.padStart(8, '0').slice(-8)}`
    const reg = await registerAndLogin(phone, password, 'e2e商家B')
    merchantBToken = reg.token
    await expectOk(call('POST', '/api/merchant/shops', {
      token: merchantBToken,
      body: { shopName: `E2E二店${suffix}`, mainCategoryId: leafCategoryId,
        contactName: '李四', contactPhone: phone }
    }), '二店入驻')
    const mine = await expectOk(call('GET', '/api/merchant/shops/mine', { token: merchantBToken }), '二店详情')
    shopBId = mine.shopId
    await expectOk(call('POST', `/api/admin/shops/${shopBId}/audit`, {
      token: adminToken, body: { approved: true }
    }), '二店审核')
    await expectOk(call('PUT', '/api/merchant/shops/mine/shipping', {
      token: merchantBToken, body: { shippingFee: 500 }
    }), '二店运费')
    const p = await createProduct(merchantBToken, {
      title: `E2E二店商品${suffix}`, price: 999, stock: 3,
      materialAttrId, sizeAttrId, leafCategoryId
    })
    shopBSpuId = p.spuId
    await expectOk(call('POST', `/api/merchant/products/${shopBSpuId}/on-sale`, { token: merchantBToken }), '二店上架')
    const d = await expectOk(call('GET', `/api/merchant/products/${shopBSpuId}`, { token: merchantBToken }), '二店商品详情')
    shopBSkuId = d.skus[0].skuId
  })

  await step('setup-other-buyer', async () => {
    const phone = `138${suffix.padStart(8, '0').slice(-8)}`
    const reg = await registerAndLogin(phone, password, '普通买家')
    otherToken = reg.token
    assert(otherToken, '普通买家 token 为空')
  })

  await step('setup-extra-products', async () => {
    const cb = await createProduct(buyerToken, {
      title: `E2E回调商品${suffix}`, price: 1500, stock: 2,
      materialAttrId, sizeAttrId, leafCategoryId
    })
    callbackSpuId = cb.spuId
    await expectOk(call('POST', `/api/merchant/products/${callbackSpuId}/on-sale`, { token: buyerToken }), '回调商品上架')
    callbackSkuId = (await expectOk(call('GET', `/api/merchant/products/${callbackSpuId}`, { token: buyerToken }), '回调商品详情')).skus[0].skuId

    const conc = await createProduct(buyerToken, {
      title: `E2E并发商品${suffix}`, price: 1000, stock: 5,
      materialAttrId, sizeAttrId, leafCategoryId
    })
    concSpuId = conc.spuId
    await expectOk(call('POST', `/api/merchant/products/${concSpuId}/on-sale`, { token: buyerToken }), '并发商品上架')
    concSkuId = (await expectOk(call('GET', `/api/merchant/products/${concSpuId}`, { token: buyerToken }), '并发商品详情')).skus[0].skuId

    const off = await createProduct(buyerToken, {
      title: `E2E下架商品${suffix}`, price: 500, stock: 1,
      materialAttrId, sizeAttrId, leafCategoryId
    })
    offSpuId = off.spuId
    await expectOk(call('POST', `/api/merchant/products/${offSpuId}/on-sale`, { token: buyerToken }), '下架测试商品上架')

    const bad = await createProduct(buyerToken, {
      title: `E2E缺属性商品${suffix}`, price: 500, stock: 1,
      withRequiredAttr: false, materialAttrId, sizeAttrId, leafCategoryId
    })
    badDraftSpuId = bad.spuId
    assert(bad.status === 'DRAFT', '缺属性商品应为 DRAFT')
  })

  await step('search-and-detail', async () => {
    const found = await expectOk(call('GET', `/api/products/search?keyword=${encodeURIComponent('E2E连衣裙' + suffix)}&page=1&size=20`), '搜索')
    assert(found.list.some((p) => p.spuId === spuId), '搜索应命中新商品')
    const byCategory = await expectOk(call('GET', `/api/products/search?categoryId=${leafCategoryId}&page=1&size=20`), '按类目搜索')
    assert(byCategory.list.some((p) => p.spuId === spuId), '类目搜索应命中')
    const byPrice = await expectOk(call('GET', `/api/products/search?keyword=${encodeURIComponent('E2E连衣裙' + suffix)}&sort=price_asc&page=1&size=20`), '排序搜索')
    assert(byPrice.list.some((p) => p.spuId === spuId), '价格排序应命中')
    const detail = await productDetail(spuId)
    assert(detail.skus.length === 2, '详情应有 2 个 SKU')
    assert(detail.shop.shippingFee === 800, '详情应展示固定运费 800')
    const sSku = await expectOk(call('GET', `/api/products/${spuId}/skus?specs=${encodeURIComponent('尺码:S')}`), '按规格选SKU')
    assert(sSku.skuId === skuSId, '应返回 S SKU')
  })

  await step('cart-and-order', async () => {
    const added = await expectOk(call('POST', '/api/cart', {
      token: buyerToken, body: { skuId: skuSId, quantity: 1 }
    }), '加购')
    const cart = await expectOk(call('GET', '/api/cart', { token: buyerToken }), '购物车列表')
    assert(cart.items.length === 1 && cart.selectedAmount === 1999, '购物车金额应为 1999')
    const idemKey = `e2e-${suffix}-${Math.random().toString(36).slice(2, 10)}`
    const created = await expectOk(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': idemKey },
      body: { source: 'CART', cartItemIds: [added.cartItemId], address: addressFor(buyerPhone) }
    }), '下单')
    assert(created.orders.length === 1, '应生成 1 个订单')
    const o = created.orders[0]
    orderNo = o.orderNo
    assert(o.itemAmount === 1999 && o.shippingFee === 800 && o.payAmount === 2799, '订单金额应为 1999+800=2799')
    assert(o.status === 'PENDING_PAYMENT', '订单应 PENDING_PAYMENT')
    const replay = await expectOk(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': idemKey },
      body: { source: 'CART', cartItemIds: [added.cartItemId], address: addressFor(buyerPhone) }
    }), '幂等重放')
    assert(replay.orders[0].orderNo === orderNo, '幂等重放应返回同一订单')
    const detail = await productDetail(spuId)
    assert(skuAvailable(detail, skuSId) === 9, '可售应为 9')
    const orderDetail = await expectOk(call('GET', `/api/orders/${orderNo}`, { token: buyerToken }), '订单详情')
    assert(orderDetail.status === 'PENDING_PAYMENT' && orderDetail.items.length === 1, '订单详情不正确')
    assert(orderDetail.items[0].quantity === 1 && orderDetail.items[0].price === 1999, '订单项金额不正确')
    assert(orderDetail.address && orderDetail.address.receiver === '张三', '收货地址不正确')
    assert(orderDetail.statusLogs.some((l) => l.action === 'CREATE' && l.toStatus === 'PENDING_PAYMENT'), '应有 CREATE 状态日志')
    const cartAfter = await expectOk(call('GET', '/api/cart', { token: buyerToken }), '下单后购物车')
    assert(cartAfter.items.length === 0, '下单后购物车条目应清空')
  })

  await step('payment-sandbox', async () => {
    const pay = await expectOk(call('POST', `/api/orders/${orderNo}/payments`, { token: buyerToken, body: {} }), '创建支付单')
    paymentNo = pay.paymentNo
    assert(pay.amount === 2799 && pay.status === 'INIT', '支付单金额/状态不正确')
    const sandbox = await expectOk(call('GET', `/api/payments/${paymentNo}/sandbox`, { token: buyerToken }), '沙箱收银台')
    assert(sandbox.canPay === true && sandbox.amount === 2799, '沙箱收银台应可支付')
    const result = await expectOk(call('POST', `/api/payments/${paymentNo}/sandbox/pay`, {
      token: buyerToken, body: { result: 'SUCCESS' }
    }), '沙箱支付')
    assert(result.paymentStatus === 'SUCCESS' && result.orderStatus === 'PAID', '支付后应为 SUCCESS/PAID')
    const detail = await productDetail(spuId)
    assert(skuAvailable(detail, skuSId) === 9, '支付后可售应为 9（sold=1）')
    const p = await expectOk(call('GET', `/api/payments/${paymentNo}`, { token: buyerToken }), '支付单查询')
    assert(p.status === 'SUCCESS' && p.amount === 2799 && p.paidAt, '支付单应为 SUCCESS')
    const od = await expectOk(call('GET', `/api/orders/${orderNo}`, { token: buyerToken }), '订单详情')
    assert(od.status === 'PAID' && od.paidAt, '订单应为 PAID')
    assert(od.statusLogs.some((l) => l.action === 'PAY_SUCCESS'), '应有 PAY_SUCCESS 状态日志')
  })

  await step('merchant-ship', async () => {
    const trackingNo = `SF${suffix}${Math.floor(Math.random() * 1000)}`
    const shipped = await expectOk(call('POST', `/api/merchant/orders/${orderNo}/ship`, {
      token: buyerToken, body: { logisticsCompany: 'SF', trackingNo }
    }), '发货')
    assert(shipped.status === 'SHIPPED', '订单应 SHIPPED')
    const logistics = await expectOk(call('GET', `/api/orders/${orderNo}/logistics`, { token: buyerToken }), '物流查询')
    assert(logistics.trackingNo === trackingNo && logistics.nodes.length >= 1, '物流信息不正确')
    const mlog = await expectOk(call('GET', `/api/merchant/orders/${orderNo}/logistics`, { token: buyerToken }), '商家物流查询')
    assert(mlog.trackingNo === trackingNo, '商家物流信息不正确')
    const md = await expectOk(call('GET', `/api/merchant/orders/${orderNo}`, { token: buyerToken }), '商家订单详情')
    assert(md.status === 'SHIPPED' && md.logistics && md.logistics.trackingNo === trackingNo, '商家订单物流不正确')
  })

  await step('buyer-confirm', async () => {
    const confirmed = await expectOk(call('POST', `/api/orders/${orderNo}/confirm`, { token: buyerToken }), '确认收货')
    assert(confirmed.status === 'COMPLETED', '订单应 COMPLETED')
    const od = await expectOk(call('GET', `/api/orders/${orderNo}`, { token: buyerToken }), '订单详情')
    assert(od.status === 'COMPLETED' && od.completedAt, '订单应 COMPLETED')
    assert(od.statusLogs.some((l) => l.action === 'CONFIRM_RECEIPT'), '应有 CONFIRM_RECEIPT 状态日志')
  })

  await step('refund-apply', async () => {
    const applied = await expectOk(call('POST', `/api/orders/${orderNo}/refunds`, {
      token: buyerToken, body: { reason: '不想要了' }
    }), '申请退款')
    refundNo = applied.refundNo
    assert(applied.status === 'PENDING_MERCHANT' && applied.orderStatus === 'REFUNDING', '退款单/订单状态不正确')
    assert(applied.amount === 2799, '退款金额应为 2799')
    const rd = await expectOk(call('GET', `/api/refunds/${refundNo}`, { token: buyerToken }), '退款详情')
    assert(rd.status === 'PENDING_MERCHANT' && rd.restockRequired === true, '退款详情不正确')
  })

  await step('refund-agree', async () => {
    const agreed = await expectOk(call('POST', `/api/merchant/refunds/${refundNo}/agree`, {
      token: buyerToken, body: {}
    }), '同意退款')
    assert(agreed.status === 'REFUNDED' && agreed.orderStatus === 'REFUNDED', '应 REFUNDED')
    const detail = await productDetail(spuId)
    assert(skuAvailable(detail, skuSId) === 10, '退款后可售应恢复为 10')
    const rd = await expectOk(call('GET', `/api/refunds/${refundNo}`, { token: buyerToken }), '退款详情')
    assert(rd.status === 'REFUNDED' && rd.restockRequired === true, '退款详情应 REFUNDED')
  })

  await step('messages-and-audit', async () => {
    const expected = ['ORDER_CREATED', 'PAYMENT_SUCCEEDED', 'ORDER_SHIPPED', 'ORDER_COMPLETED', 'REFUND_AGREED']
    const messages = await waitFor('买家站内信事件', async () => {
      const data = await expectOk(call('GET', '/api/messages?page=1&size=100', { token: buyerToken }), '站内信列表')
      const types = new Set(data.list.map((m) => m.type))
      return expected.every((t) => types.has(t)) ? data : null
    })
    const unread = messages.list.find((m) => !m.read && m.type === 'REFUND_AGREED') || messages.list.find((m) => !m.read)
    assert(unread, '应有未读站内信')
    buyerMessageId = unread.id
    const before = await expectOk(call('GET', '/api/messages/unread-count', { token: buyerToken }), '未读数')
    assert(before.count > 0, '未读数应大于 0')
    await expectOk(call('POST', `/api/messages/${buyerMessageId}/read`, { token: buyerToken }), '标记已读')
    const after = await expectOk(call('GET', '/api/messages/unread-count', { token: buyerToken }), '未读数')
    assert(after.count === before.count - 1, '标记已读后未读数应减 1')
    await expectOk(call('POST', `/api/messages/${buyerMessageId}/read`, { token: buyerToken }), '重复标记已读')
    const dash = await expectOk(call('GET', '/api/admin/dashboard/summary', { token: adminToken }), '看板')
    assert(typeof dash.todayOrderCount === 'number' && typeof dash.todayGmv === 'number', '看板指标不正确')
    const audit = await expectOk(call('GET', '/api/admin/audit-logs?action=SHOP_AUDIT&page=1&size=20', { token: adminToken }), '审计日志')
    assert(audit.list.some((l) => l.action === 'SHOP_AUDIT'), '审计日志应包含 SHOP_AUDIT')
  })

  await step('multi-shop-split-order', async () => {
    const aBefore = await skuAvailableById(spuId, skuMId)
    const bBefore = await skuAvailableById(shopBSpuId, shopBSkuId)
    const addA = await expectOk(call('POST', '/api/cart', { token: buyerToken, body: { skuId: skuMId, quantity: 1 } }), '加购 A 店')
    const addB = await expectOk(call('POST', '/api/cart', { token: buyerToken, body: { skuId: shopBSkuId, quantity: 1 } }), '加购 B 店')
    const cart = await expectOk(call('GET', '/api/cart', { token: buyerToken }), '购物车')
    assert(cart.items.length === 2 && cart.selectedAmount === 2099 + 999, '跨店购物车金额应为 3098')
    const created = await expectOk(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': `e2e-split-${suffix}` },
      body: { source: 'CART', cartItemIds: [addA.cartItemId, addB.cartItemId], address: addressFor(buyerPhone) }
    }), '跨店下单')
    assert(created.orders.length === 2, '应按店铺拆成 2 单')
    const oa = created.orders.find((o) => o.shopId === shopAId)
    const ob = created.orders.find((o) => o.shopId === shopBId)
    assert(oa && ob, '拆单应分别属于 A/B 店')
    assert(oa.itemAmount === 2099 && oa.shippingFee === 800 && oa.payAmount === 2899, 'A 店订单金额不正确')
    assert(ob.itemAmount === 999 && ob.shippingFee === 500 && ob.payAmount === 1499, 'B 店订单金额不正确')
    assert(oa.status === 'PENDING_PAYMENT' && ob.status === 'PENDING_PAYMENT', '拆单应 PENDING_PAYMENT')
    multiOrderNos = [oa.orderNo, ob.orderNo]
    multiLogisticsOrderNo = ob.orderNo
    const aAfter = await skuAvailableById(spuId, skuMId)
    const bAfter = await skuAvailableById(shopBSpuId, shopBSkuId)
    assert(aAfter === aBefore - 1 && bAfter === bBefore - 1, '两店库存应各预占 1')
    const detail = await expectOk(call('GET', `/api/orders/${ob.orderNo}`, { token: buyerToken }), '拆单详情')
    assert(detail.items.length === 1 && detail.items[0].spuTitle.includes('E2E二店商品'), '拆单商品项不正确')
    assert(detail.statusLogs.some((l) => l.action === 'CREATE'), '拆单应有 CREATE 日志')
    // 支付两笔拆单，避免其超时释放库存干扰后续库存断言
    await payOrder(buyerToken, oa.orderNo)
    await payOrder(buyerToken, ob.orderNo)
    const aPaid = await skuAvailableById(spuId, skuMId)
    const bPaid = await skuAvailableById(shopBSpuId, shopBSkuId)
    assert(aPaid === aAfter && bPaid === bAfter, '支付后两店可售应保持不变（预占转销售）')
  })

  await step('callback-signed-and-idempotent', async () => {
    const before = await skuAvailableById(callbackSpuId, callbackSkuId)
    const order = await buyNow(buyerToken, callbackSkuId, 1, buyerPhone, `e2e-cb-${suffix}`)
    const cbOrderNo = order.orders[0].orderNo
    const pay = await expectOk(call('POST', `/api/orders/${cbOrderNo}/payments`, { token: buyerToken, body: {} }), '创建支付单')
    const amount = pay.amount
    assert(amount === 1500 + 800, '回调订单金额应为 2300')
    const notifyId = `e2e-notify-${suffix}`
    await expectOk(sendSignedCallback(pay.paymentNo, amount, 'SUCCESS', notifyId), '签名回调')
    const od = await expectOk(call('GET', `/api/orders/${cbOrderNo}`, { token: buyerToken }), '订单详情')
    assert(od.status === 'PAID', '签名回调后订单应 PAID')
    const p = await expectOk(call('GET', `/api/payments/${pay.paymentNo}`, { token: buyerToken }), '支付单')
    assert(p.status === 'SUCCESS', '签名回调后支付单应 SUCCESS')
    const after = await skuAvailableById(callbackSpuId, callbackSkuId)
    assert(after === before - 1, '支付后库存应扣减 1')
    // 同 notifyId 重复回调
    await expectOk(sendSignedCallback(pay.paymentNo, amount, 'SUCCESS', notifyId), '重复回调')
    // 不同 notifyId 重复回调
    await expectOk(sendSignedCallback(pay.paymentNo, amount, 'SUCCESS', `e2e-notify2-${suffix}`), '不同 notifyId 重复回调')
    const afterDup = await skuAvailableById(callbackSpuId, callbackSkuId)
    assert(afterDup === after, '重复回调不应再次扣减库存')
    const od2 = await expectOk(call('GET', `/api/orders/${cbOrderNo}`, { token: buyerToken }), '订单详情')
    assert(od2.statusLogs.filter((l) => l.action === 'PAY_SUCCESS').length === 1, 'PAY_SUCCESS 日志应仅 1 条')
  })

  await step('refund-reject-and-reapply', async () => {
    const before = await skuAvailableById(spuId, skuMId)
    const order = await buyNow(buyerToken, skuMId, 1, buyerPhone, `e2e-reject-${suffix}`)
    const oNo = order.orders[0].orderNo
    await payOrder(buyerToken, oNo)
    assert(await skuAvailableById(spuId, skuMId) === before - 1, '支付后可售应减 1')
    const applied = await expectOk(call('POST', `/api/orders/${oNo}/refunds`, {
      token: buyerToken, body: { reason: '测试拒绝' }
    }), '申请退款')
    const rejected = await expectOk(call('POST', `/api/merchant/refunds/${applied.refundNo}/reject`, {
      token: buyerToken, body: { reason: '不符合退款条件' }
    }), '拒绝退款')
    assert(rejected.status === 'REJECTED' && rejected.orderStatus === 'PAID', '拒绝后应 REJECTED/PAID')
    assert(await skuAvailableById(spuId, skuMId) === before - 1, '拒绝退款不应回补库存')
    const rd = await expectOk(call('GET', `/api/refunds/${applied.refundNo}`, { token: buyerToken }), '退款详情')
    assert(rd.status === 'REJECTED' && rd.rejectReason === '不符合退款条件', '退款拒绝原因不正确')
    const reapplied = await expectOk(call('POST', `/api/orders/${oNo}/refunds`, {
      token: buyerToken, body: { reason: '再次申请' }
    }), '再次申请退款')
    assert(reapplied.status === 'PENDING_MERCHANT', '再次申请应 PENDING_MERCHANT')
    const agreed = await expectOk(call('POST', `/api/merchant/refunds/${reapplied.refundNo}/agree`, {
      token: buyerToken, body: {}
    }), '同意再次退款')
    assert(agreed.status === 'REFUNDED' && agreed.orderStatus === 'REFUNDED', '再次同意应 REFUNDED')
    assert(await skuAvailableById(spuId, skuMId) === before, '同意后库存应回补')
  })

  await step('refund-arbitration', async () => {
    const before = await skuAvailableById(spuId, skuMId)
    const order = await buyNow(buyerToken, skuMId, 1, buyerPhone, `e2e-arb-${suffix}`)
    const oNo = order.orders[0].orderNo
    await payOrder(buyerToken, oNo)
    const applied = await expectOk(call('POST', `/api/orders/${oNo}/refunds`, {
      token: buyerToken, body: { reason: '等待仲裁' }
    }), '申请退款')
    const arbitrating = await waitFor('退款转仲裁', async () => {
      const rd = await expectOk(call('GET', `/api/refunds/${applied.refundNo}`, { token: buyerToken }), '退款详情')
      return rd.status === 'ARBITRATING' ? rd : null
    })
    assert(arbitrating.status === 'ARBITRATING', '应转 ARBITRATING')
    const od = await expectOk(call('GET', `/api/orders/${oNo}`, { token: buyerToken }), '订单详情')
    assert(od.status === 'REFUNDING', '仲裁中订单应 REFUNDING')
    const arbitrated = await expectOk(call('POST', `/api/admin/refunds/${applied.refundNo}/arbitrate`, {
      token: adminToken, body: { approved: true, reason: '' }
    }), '平台裁决同意')
    assert(arbitrated.status === 'REFUNDED' && arbitrated.orderStatus === 'REFUNDED', '仲裁同意应 REFUNDED')
    assert(await skuAvailableById(spuId, skuMId) === before, '仲裁同意后库存应回补')
    await waitFor('仲裁通知', async () => {
      const data = await expectOk(call('GET', '/api/messages?page=1&size=100', { token: buyerToken }), '站内信')
      const types = new Set(data.list.map((m) => m.type))
      return types.has('ARBITRATION_TRANSFERRED') && types.has('REFUND_AGREED') ? data : null
    })
  })

  await step('timeout-close-release', async () => {
    const before = await skuAvailableById(spuId, skuMId)
    const order = await buyNow(buyerToken, skuMId, 1, buyerPhone, `e2e-timeout-${suffix}`)
    const oNo = order.orders[0].orderNo
    const pay = await expectOk(call('POST', `/api/orders/${oNo}/payments`, { token: buyerToken, body: {} }), '创建支付单')
    assert(await skuAvailableById(spuId, skuMId) === before - 1, '下单后可售应减 1')
    const closed = await waitFor('超时关单', async () => {
      const od = await expectOk(call('GET', `/api/orders/${oNo}`, { token: buyerToken }), '订单详情')
      return od.status === 'CANCELLED' ? od : null
    })
    assert(closed.cancelReason === 'PAY_TIMEOUT', '关单原因应为 PAY_TIMEOUT')
    const p = await expectOk(call('GET', `/api/payments/${pay.paymentNo}`, { token: buyerToken }), '支付单')
    assert(p.status === 'CLOSED', '超时关单后支付单应 CLOSED')
    assert(await skuAvailableById(spuId, skuMId) === before, '超时关单后库存应释放')
    // 等待至少一个任务周期，确认重复关单不会重复释放
    await sleep(3000)
    const still = await expectOk(call('GET', `/api/orders/${oNo}`, { token: buyerToken }), '订单详情')
    assert(still.status === 'CANCELLED', '订单应保持 CANCELLED')
    assert(await skuAvailableById(spuId, skuMId) === before, '重复关单不应重复释放库存')
    // 关单后迟到支付：自动生成退款单，不再回补库存
    const lateNotify = `e2e-late-${suffix}`
    await expectOk(sendSignedCallback(pay.paymentNo, pay.amount, 'SUCCESS', lateNotify), '迟到支付回调')
    const pLate = await expectOk(call('GET', `/api/payments/${pay.paymentNo}`, { token: buyerToken }), '支付单')
    assert(pLate.status === 'SUCCESS', '迟到支付后支付单应 SUCCESS')
    const odLate = await expectOk(call('GET', `/api/orders/${oNo}`, { token: buyerToken }), '订单详情')
    assert(odLate.status === 'CANCELLED', '迟到支付后订单应保持 CANCELLED')
    const refunds = await expectOk(call('GET', `/api/orders/${oNo}/refunds`, { token: buyerToken }), '退款列表')
    const late = refunds.list.find((r) => r.type === 'LATE_PAYMENT_AFTER_CLOSE')
    assert(late && late.status === 'REFUNDED' && late.restockRequired === false, '应生成迟到支付退款单')
    assert(await skuAvailableById(spuId, skuMId) === before, '迟到支付不应重复回补库存')
    await expectOk(sendSignedCallback(pay.paymentNo, pay.amount, 'SUCCESS', lateNotify), '重复迟到支付回调')
    const refunds2 = await expectOk(call('GET', `/api/orders/${oNo}/refunds`, { token: buyerToken }), '退款列表')
    assert(refunds2.list.filter((r) => r.type === 'LATE_PAYMENT_AFTER_CLOSE').length === 1, '迟到支付退款单不应重复生成')
  })

  await step('auto-confirm', async () => {
    const before = await skuAvailableById(spuId, skuMId)
    const order = await buyNow(buyerToken, skuMId, 1, buyerPhone, `e2e-auto-${suffix}`)
    const oNo = order.orders[0].orderNo
    await payOrder(buyerToken, oNo)
    await expectOk(call('POST', `/api/merchant/orders/${oNo}/ship`, {
      token: buyerToken, body: { logisticsCompany: 'SF', trackingNo: `SF${suffix}${Math.floor(Math.random() * 1000)}` }
    }), '发货')
    const completed = await waitFor('自动确认收货', async () => {
      const od = await expectOk(call('GET', `/api/orders/${oNo}`, { token: buyerToken }), '订单详情')
      return od.status === 'COMPLETED' ? od : null
    })
    assert(completed.statusLogs.some((l) => l.action === 'AUTO_CONFIRM' && l.actorType === 'SYSTEM'), '应有 AUTO_CONFIRM 系统日志')
    assert(await skuAvailableById(spuId, skuMId) === before - 1, '自动确认后库存不应回补')
  })

  await step('concurrency-no-oversell', async () => {
    const before = await skuAvailableById(concSpuId, concSkuId)
    assert(before === 5, '并发商品初始可售应为 5')
    const address = addressFor(buyerPhone)
    const results = await Promise.all(Array.from({ length: 20 }, (_, i) =>
      call('POST', '/api/orders', {
        token: buyerToken,
        headers: { 'Idempotency-Key': `e2e-conc-${suffix}-${i}-${Math.random().toString(36).slice(2, 8)}` },
        body: { source: 'BUY_NOW', skuId: concSkuId, quantity: 1, address }
      })
    ))
    let success = 0
    let shortage = 0
    let other = 0
    const orderNos = new Set()
    for (const r of results) {
      if (r.code === 0) {
        success++
        orderNos.add(r.data.orders[0].orderNo)
      } else if (r.code === 40901) {
        shortage++
      } else {
        other++
      }
    }
    assert(success === 5 && shortage === 15 && other === 0, `并发结果应为 5/15/0，实际 ${success}/${shortage}/${other}`)
    assert(orderNos.size === 5, '成功订单号应唯一')
    assert(await skuAvailableById(concSpuId, concSkuId) === 0, '并发下单后可售应为 0')
  })

  // 异常用例集
  await step('exception-40001-bad-request', async () => {
    await expectCode(call('POST', '/api/auth/register', { body: { phone: '123', password: 'x', nickname: '' } }), 40001, '非法注册')
    const orderBody = { source: 'BUY_NOW', skuId: skuMId, quantity: 1, address: addressFor(buyerPhone) }
    await expectCode(call('POST', '/api/orders', { token: buyerToken, body: orderBody }), 40001, '缺幂等键')
    await expectCode(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': `e2e-forged-${suffix}` },
      body: { ...orderBody, totalAmount: 1 }
    }), 40001, '伪造 totalAmount')
    await expectCode(call('POST', `/api/orders/${orderNo}/refunds`, {
      token: buyerToken, body: { reason: '带金额', amount: 1 }
    }), 40001, '退款请求携带金额')
    await expectCode(call('POST', `/api/orders/${orderNo}/refunds`, {
      token: buyerToken, body: { reason: '   ' }
    }), 40001, '退款理由为空')
    await expectCode(call('POST', `/api/merchant/refunds/${refundNo}/reject`, {
      token: buyerToken, body: { reason: '' }
    }), 40001, '拒绝退款缺理由')
    await expectCode(call('POST', `/api/merchant/products/${badDraftSpuId}/on-sale`, { token: buyerToken }), 40001, '上架缺必填属性')
    await expectCode(call('POST', `/api/payments/${paymentNo}/sandbox/pay`, {
      token: buyerToken, body: { result: 'MAYBE' }
    }), 40001, '沙箱支付非法结果')
    await expectCode(call('GET', '/api/products/search?sort=bad'), 40001, '非法排序参数')
    await expectCode(call('GET', '/api/products/abc'), 40001, '非法商品ID')
    await expectCode(call('GET', '/api/products/search?page=1&size=101'), 40001, '非法分页')
    await expectCode(sendSignedCallback(paymentNo, 1, 'SUCCESS', `e2e-badamount-${suffix}`), 40001, '回调金额不一致')
  })

  await step('exception-40100-unauthorized', async () => {
    await expectCode(call('GET', '/api/orders'), 40100, '未登录访问订单')
    await expectCode(call('GET', '/api/cart'), 40100, '未登录访问购物车')
    await expectCode(call('GET', '/api/messages'), 40100, '未登录访问消息')
    await expectCode(call('GET', '/api/auth/me'), 40100, '未登录访问 /me')
    await expectCode(call('GET', '/api/orders', { token: 'bad.token.value' }), 40100, '非法 token')
  })

  await step('exception-40300-forbidden', async () => {
    await expectCode(call('GET', '/api/admin/dashboard/summary', { token: otherToken }), 40300, '买家访问后台')
    await expectCode(call('GET', '/api/merchant/products', { token: otherToken }), 40300, '买家访问商家商品端点')
    await expectCode(call('GET', '/api/admin;x/shops', { token: buyerToken }), 40300, '矩阵参数绕过后台')
    await expectCode(call('GET', '/api/admin%3Bx/shops', { token: buyerToken }), 40300, '编码矩阵参数绕过后台')
    await expectCode(call('GET', '/api/merchant;x/products', { token: buyerToken }), 40300, '矩阵参数绕过商家')
    await expectCode(call('GET', `/api/orders/${orderNo}`, { token: otherToken }), 40300, '跨用户订单')
    await expectCode(call('GET', `/api/payments/${paymentNo}`, { token: otherToken }), 40300, '跨用户支付单')
    await expectCode(call('GET', `/api/orders/${orderNo}/logistics`, { token: otherToken }), 40300, '跨用户物流')
    await expectCode(call('GET', `/api/refunds/${refundNo}`, { token: otherToken }), 40300, '跨用户退款')
    await expectCode(call('POST', `/api/messages/${buyerMessageId}/read`, { token: otherToken }), 40300, '跨用户消息已读')
    await expectCode(call('GET', `/api/merchant/products/${spuId}`, { token: merchantBToken }), 40300, '跨店商品')
    await expectCode(call('GET', `/api/merchant/orders/${orderNo}`, { token: merchantBToken }), 40300, '跨店订单')
    await expectCode(call('POST', `/api/merchant/orders/${orderNo}/ship`, {
      token: merchantBToken, body: { logisticsCompany: 'SF', trackingNo: `X${suffix}` }
    }), 40300, '跨店发货')
    await expectCode(call('GET', `/api/refunds/${refundNo}`, { token: merchantBToken }), 40300, '跨店退款')
    const badSign = await call('POST', '/api/payments/notify', {
      headers: { 'X-Pay-Signature': 'bad', 'X-Pay-Timestamp': String(Math.floor(Date.now() / 1000)) },
      body: { notifyId: `bad-${suffix}`, paymentNo: paymentNo || '1', amount: 2799, result: 'SUCCESS' }
    })
    assert(badSign.code === 40300, `验签失败应 40300，实际 ${badSign.code}`)
    const oldTs = String(Math.floor(Date.now() / 1000) - 400)
    await expectCode(sendSignedCallback(paymentNo, 2799, 'SUCCESS', `e2e-old-${suffix}`, oldTs), 40300, '过期时间戳回调')
  })

  await step('exception-40400-not-found', async () => {
    await expectCode(call('GET', '/api/products/999999999'), 40400, '不存在商品')
    await expectCode(call('GET', '/api/orders/999999999', { token: buyerToken }), 40400, '不存在订单')
    await expectCode(call('GET', '/api/payments/999999999', { token: buyerToken }), 40400, '不存在支付单')
    await expectCode(sendSignedCallback('999999999', 100, 'SUCCESS', `e2e-nopay-${suffix}`), 40400, '不存在支付单回调')
    await expectCode(call('GET', `/api/orders/${multiLogisticsOrderNo}/logistics`, { token: buyerToken }), 40400, '未发货物流')
    await expectOk(call('POST', `/api/merchant/products/${offSpuId}/off-sale`, { token: buyerToken }), '下架商品')
    await expectCode(call('GET', `/api/products/${offSpuId}`), 40400, '下架商品详情')
    const search = await expectOk(call('GET', `/api/products/search?keyword=${encodeURIComponent('E2E下架商品' + suffix)}&page=1&size=20`), '搜索下架商品')
    assert(!search.list.some((p) => p.spuId === offSpuId), '下架商品不应出现在搜索')
  })

  await step('exception-40901-stock-shortage', async () => {
    await expectCode(call('POST', '/api/cart', { token: buyerToken, body: { skuId: skuMId, quantity: 99 } }), 40901, '超库存加购')
    const before = await skuAvailableById(spuId, skuMId)
    await expectCode(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': `e2e-short-${suffix}` },
      body: { source: 'BUY_NOW', skuId: skuMId, quantity: 99, address: addressFor(buyerPhone) }
    }), 40901, '库存不足下单')
    assert(await skuAvailableById(spuId, skuMId) === before, '库存不足下单不应改变可售')
    // 批量回滚：购物车含 S+M，先占满 M 再结算，整单应 40901 且 S 库存不被扣减
    const sBefore = await skuAvailableById(spuId, skuSId)
    const mBefore = await skuAvailableById(spuId, skuMId)
    assert(mBefore >= 1, 'M 可售应至少为 1')
    const cartS = await expectOk(call('POST', '/api/cart', { token: buyerToken, body: { skuId: skuSId, quantity: 1 } }), '加购 S')
    const cartM = await expectOk(call('POST', '/api/cart', { token: buyerToken, body: { skuId: skuMId, quantity: 1 } }), '加购 M')
    const drain = await buyNow(buyerToken, skuMId, mBefore, buyerPhone, `e2e-drain-${suffix}`)
    assert(drain.orders.length === 1, '占满库存订单应成功')
    assert(await skuAvailableById(spuId, skuMId) === 0, 'M 可售应被占满')
    await expectCode(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': `e2e-rollback-${suffix}` },
      body: { source: 'CART', cartItemIds: [cartS.cartItemId, cartM.cartItemId], address: addressFor(buyerPhone) }
    }), 40901, '整批库存不足')
    assert(await skuAvailableById(spuId, skuSId) === sBefore, '整批回滚后 S 可售应不变')
  })

  await step('exception-40902-invalid-state', async () => {
    await expectCode(call('POST', `/api/merchant/products/${spuId}/on-sale`, { token: buyerToken }), 40902, 'ON_SALE 再次上架')
    await expectCode(call('POST', `/api/merchant/products/${badDraftSpuId}/off-sale`, { token: buyerToken }), 40902, 'DRAFT 下架')
    await expectCode(call('POST', `/api/merchant/products/${offSpuId}/off-sale`, { token: buyerToken }), 40902, 'OFF_SALE 再次下架')
    await expectCode(call('POST', `/api/orders/${orderNo}/confirm`, { token: buyerToken }), 40902, 'REFUNDED 确认收货')
    await expectCode(call('POST', `/api/merchant/refunds/${refundNo}/agree`, { token: buyerToken, body: {} }), 40902, '重复同意退款')
    await expectCode(call('POST', `/api/orders/${orderNo}/refunds`, { token: buyerToken, body: { reason: '重复申请' } }), 40902, '重复申请退款')
    await expectCode(call('POST', `/api/admin/shops/${shopAId}/audit`, { token: adminToken, body: { approved: true } }), 40902, '已 ACTIVE 店铺再审')
    await expectCode(call('POST', `/api/merchant/orders/${orderNo}/ship`, {
      token: buyerToken, body: { logisticsCompany: 'SF', trackingNo: `Y${suffix}` }
    }), 40902, '非 PAID 发货')
    await expectCode(call('POST', `/api/admin/refunds/${refundNo}/arbitrate`, {
      token: adminToken, body: { approved: true, reason: '' }
    }), 40902, '非仲裁中裁决')
    // PAID 确认收货
    const cbOrder = await call('GET', `/api/orders?status=PAID&page=1&size=50`, { token: buyerToken })
    const paidOrder = cbOrder.data.list[0]
    assert(paidOrder, '应存在 PAID 订单用于非法流转')
    await expectCode(call('POST', `/api/orders/${paidOrder.orderNo}/confirm`, { token: buyerToken }), 40902, 'PAID 确认收货')
  })

  await step('exception-40001-idempotency-digest-conflict', async () => {
    const idemKey = `e2e-conflict-${suffix}`
    await buyNow(buyerToken, callbackSkuId, 1, buyerPhone, idemKey)
    await expectCode(call('POST', '/api/orders', {
      token: buyerToken,
      headers: { 'Idempotency-Key': idemKey },
      body: { source: 'BUY_NOW', skuId: callbackSkuId, quantity: 2, address: addressFor(buyerPhone) }
    }), 40001, '同键不同摘要')
  })

  await step('response-no-internal-details', async () => {
    const r = await call('GET', '/api/products/999999999', { raw: true })
    const text = r.text || ''
    assert(!/Exception|java\.|com\.tb\.|SQL|stack/i.test(text), '错误响应不应包含堆栈/类名/SQL')
    const r2 = await call('GET', '/api/orders/999999999', { token: buyerToken, raw: true })
    const text2 = r2.text || ''
    assert(!/Exception|java\.|com\.tb\.|SQL|stack/i.test(text2), '订单错误响应不应包含堆栈/类名/SQL')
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
