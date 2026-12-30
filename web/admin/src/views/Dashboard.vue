<template>
  <div class="card">
    <h2>看板</h2>
    <div class="row" v-if="summary">
      <div class="metric">今日订单数：{{ summary.todayOrderCount }}</div>
      <div class="metric">今日 GMV：{{ formatMoney(summary.todayGmv) }}</div>
      <div class="metric">待仲裁退款：{{ summary.pendingArbitrationCount }}</div>
      <div class="metric">待审核店铺：{{ summary.pendingShopCount }}</div>
    </div>
    <p v-else class="muted">暂无数据</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { dashboardSummary } from '../api/admin'
import { formatMoney } from '../utils/money'

const summary = ref(null)
onMounted(async () => {
  try { summary.value = await dashboardSummary() } catch (e) { /* handled */ }
})
</script>

<style scoped>
.metric { background:#f0f5ff; padding:16px 24px; border-radius:8px; }
</style>
