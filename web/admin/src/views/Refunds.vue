<template>
  <div class="card">
    <h2>退款仲裁</h2>
    <div class="row">
      <select v-model="status" @change="load">
        <option value="">全部</option>
        <option value="PENDING_MERCHANT">PENDING_MERCHANT</option>
        <option value="ARBITRATING">ARBITRATING</option>
        <option value="REFUNDED">REFUNDED</option>
        <option value="REJECTED">REJECTED</option>
      </select>
    </div>
    <table>
      <thead><tr><th>退款单</th><th>订单</th><th>金额</th><th>状态</th><th>理由</th><th>操作</th></tr></thead>
      <tbody>
        <tr v-for="r in list" :key="r.refundNo">
          <td>{{ r.refundNo }}</td>
          <td>{{ r.orderNo }}</td>
          <td>{{ formatMoney(r.amount) }}</td>
          <td>{{ r.status }}</td>
          <td>{{ r.reason }}</td>
          <td class="row" v-if="r.status === 'ARBITRATING'">
            <input v-model="reasons[r.refundNo]" placeholder="驳回理由" />
            <button @click="arbitrate(r, true)">同意</button>
            <button @click="arbitrate(r, false)">驳回</button>
          </td>
        </tr>
      </tbody>
    </table>
    <p v-if="!list.length" class="muted">暂无退款单</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { listRefunds, arbitrateRefund } from '../api/admin'
import { formatMoney } from '../utils/money'

const list = ref([])
const status = ref('ARBITRATING')
const reasons = ref({})
async function load() {
  try {
    const data = await listRefunds({ status: status.value || undefined, page: 1, size: 50 })
    list.value = data.list || []
  } catch (e) { /* handled */ }
}
async function arbitrate(r, approved) {
  try {
    await arbitrateRefund(r.refundNo, { approved, reason: approved ? undefined : (reasons.value[r.refundNo] || '') })
    await load()
  } catch (e) { /* handled */ }
}
onMounted(load)
</script>
