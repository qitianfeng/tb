<template>
  <div class="card">
    <h2>申请仅退款</h2>
    <textarea v-model="reason" placeholder="退款理由" style="width:100%;height:80px"></textarea>
    <button :disabled="loading" @click="submit">提交申请</button>
    <h3>退款记录</h3>
    <div v-for="r in refunds" :key="r.refundNo" class="muted">
      {{ r.refundNo }} {{ r.status }} {{ formatMoney(r.amount) }} {{ r.reason }}
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { applyRefund, orderRefunds } from '../api/order'
import { formatMoney } from '../utils/money'

const route = useRoute()
const reason = ref('')
const refunds = ref([])
const loading = ref(false)
async function load() {
  try {
    const data = await orderRefunds(route.params.orderNo)
    refunds.value = data.list || []
  } catch (e) { /* handled */ }
}
async function submit() {
  loading.value = true
  try {
    await applyRefund(route.params.orderNo, { reason: reason.value })
    reason.value = ''
    await load()
  } catch (e) { /* handled */ } finally {
    loading.value = false
  }
}
onMounted(load)
</script>
