<template>
  <div v-if="order" class="card">
    <h2>订单 {{ order.orderNo }}</h2>
    <div>状态：{{ order.status }}</div>
    <div>店铺：{{ order.shopName }}</div>
    <div>商品金额：{{ formatMoney(order.itemAmount) }} 运费：{{ formatMoney(order.shippingFee) }} 应付：{{ formatMoney(order.payAmount) }}</div>
    <div v-for="i in order.items" :key="i.orderItemId">{{ i.spuTitle }} {{ i.specText }} × {{ i.quantity }} {{ formatMoney(i.itemAmount) }}</div>
    <div v-if="order.address">收货：{{ order.address.receiver }} {{ order.address.phone }} {{ order.address.province }}{{ order.address.city }}{{ order.address.district }}{{ order.address.detail }}</div>
    <div class="row" style="margin-top:8px">
      <button v-if="order.status === 'PENDING_PAYMENT'" @click="toPay">去支付</button>
      <button v-if="order.status === 'SHIPPED'" @click="confirm">确认收货</button>
      <button v-if="['PAID','SHIPPED','COMPLETED'].includes(order.status)" @click="toRefund">申请仅退款</button>
      <button v-if="['SHIPPED','COMPLETED'].includes(order.status)" @click="toLogistics">物流</button>
    </div>
    <h3>状态记录</h3>
    <div v-for="l in order.statusLogs" :key="l.createdAt + l.action" class="muted">
      {{ l.createdAt }} {{ l.fromStatus || '-' }} → {{ l.toStatus }} {{ l.action }} ({{ l.actorType }})
    </div>
  </div>
  <div v-else class="card">加载中...</div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { orderDetail, confirmOrder } from '../api/order'
import { createPayment } from '../api/payment'
import { formatMoney } from '../utils/money'

const route = useRoute()
const router = useRouter()
const order = ref(null)
async function load() {
  try { order.value = await orderDetail(route.params.orderNo) } catch (e) { /* handled */ }
}
async function confirm() {
  try { await confirmOrder(route.params.orderNo); await load() } catch (e) { /* handled */ }
}
async function toPay() {
  try {
    const pay = await createPayment(route.params.orderNo)
    router.push(`/pay/${pay.paymentNo}`)
  } catch (e) { /* handled */ }
}
function toRefund() { router.push(`/orders/${route.params.orderNo}/refund`) }
function toLogistics() { router.push(`/orders/${route.params.orderNo}/logistics`) }
onMounted(load)
</script>
