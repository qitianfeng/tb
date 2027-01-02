<template>
  <div class="card">
    <h2>退款处理</h2>
    <div class="row">
      <select v-model="status" @change="load">
        <option value="">全部</option>
        <option value="PENDING_MERCHANT">PENDING_MERCHANT</option>
        <option value="ARBITRATING">ARBITRATING</option>
        <option value="REFUNDED">REFUNDED</option>
        <option value="REJECTED">REJECTED</option>
      </select>
    </div>
    <div v-for="r in refunds" :key="r.refundNo" class="card">
      <div class="row">
        <span>退款单 {{ r.refundNo }}</span>
        <span>订单 {{ r.orderNo }}</span>
        <span>{{ r.status }}</span>
        <span>{{ formatMoney(r.amount) }}</span>
      </div>
      <div class="muted">理由：{{ r.reason }}</div>
      <div v-if="r.status === 'PENDING_MERCHANT'" class="row">
        <input v-model="reasons[r.refundNo]" placeholder="拒绝理由" />
        <button @click="agree(r)">同意</button>
        <button @click="reject(r)">拒绝</button>
      </div>
    </div>
    <p v-if="!refunds.length" class="muted">暂无退款单</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { listRefunds, agreeRefund, rejectRefund } from '../api/refund'
import { formatMoney } from '../utils/money'

const refunds = ref([])
const status = ref('')
const reasons = ref({})
async function load() {
  try {
    const data = await listRefunds({ status: status.value || undefined, page: 1, size: 50 })
    refunds.value = data.list || []
  } catch (e) { /* handled */ }
}
async function agree(r) {
  try { await agreeRefund(r.refundNo); await load() } catch (e) { /* handled */ }
}
async function reject(r) {
  try { await rejectRefund(r.refundNo, reasons.value[r.refundNo] || ''); await load() } catch (e) { /* handled */ }
}
onMounted(load)
</script>
