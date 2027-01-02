<template>
  <div class="card">
    <h2>订单列表</h2>
    <div class="row">
      <select v-model="status" @change="load">
        <option value="">全部</option>
        <option v-for="s in statuses" :key="s" :value="s">{{ s }}</option>
      </select>
    </div>
    <div v-for="o in orders" :key="o.orderNo" class="card">
      <div class="row">
        <span>订单 {{ o.orderNo }}</span>
        <span>{{ o.status }}</span>
        <span>{{ formatMoney(o.payAmount) }}</span>
        <button v-if="o.status === 'PAID'" @click="ship(o)">发货</button>
        <router-link :to="`/orders/${o.orderNo}/logistics`"><button>物流</button></router-link>
      </div>
      <div v-if="shipping[o.orderNo]" class="row">
        <input v-model="shipping[o.orderNo].logisticsCompany" placeholder="物流公司" />
        <input v-model="shipping[o.orderNo].trackingNo" placeholder="运单号（可选）" />
      </div>
    </div>
    <p v-if="!orders.length" class="muted">暂无订单</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { listOrders, shipOrder } from '../api/order'
import { formatMoney } from '../utils/money'

const orders = ref([])
const status = ref('')
const shipping = ref({})
const statuses = ['PENDING_PAYMENT', 'PAID', 'SHIPPED', 'COMPLETED', 'CANCELLED', 'REFUNDING', 'REFUNDED']
async function load() {
  try {
    const data = await listOrders({ status: status.value || undefined, page: 1, size: 50 })
    orders.value = data.list || []
    for (const o of orders.value) {
      if (!shipping.value[o.orderNo]) shipping.value[o.orderNo] = { logisticsCompany: 'SF', trackingNo: '' }
    }
  } catch (e) { /* handled */ }
}
async function ship(o) {
  try {
    const body = shipping.value[o.orderNo]
    await shipOrder(o.orderNo, {
      logisticsCompany: body.logisticsCompany,
      trackingNo: body.trackingNo || undefined
    })
    await load()
  } catch (e) { /* handled */ }
}
onMounted(load)
</script>
