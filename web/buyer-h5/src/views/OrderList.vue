<template>
  <div class="card">
    <h2>我的订单</h2>
    <div class="row">
      <select v-model="status" @change="load">
        <option value="">全部</option>
        <option v-for="s in statuses" :key="s" :value="s">{{ s }}</option>
      </select>
    </div>
    <div v-for="o in orders" :key="o.orderNo" class="card" style="cursor:pointer" @click="open(o.orderNo)">
      <div class="row">
        <span>订单 {{ o.orderNo }}</span>
        <span>{{ o.status }}</span>
        <span>{{ formatMoney(o.payAmount) }}</span>
        <span class="muted">{{ o.shopName }}</span>
      </div>
    </div>
    <p v-if="!orders.length" class="muted">暂无订单</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { listOrders } from '../api/order'
import { formatMoney } from '../utils/money'

const router = useRouter()
const status = ref('')
const orders = ref([])
const statuses = ['PENDING_PAYMENT', 'PAID', 'SHIPPED', 'COMPLETED', 'CANCELLED', 'REFUNDING', 'REFUNDED']
async function load() {
  try {
    const data = await listOrders({ status: status.value || undefined, page: 1, size: 50 })
    orders.value = data.list || []
  } catch (e) { /* handled */ }
}
function open(orderNo) { router.push(`/orders/${orderNo}`) }
onMounted(load)
</script>
