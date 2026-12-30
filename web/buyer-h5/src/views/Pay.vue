<template>
  <div class="card">
    <h2>沙箱收银台</h2>
    <div v-if="info">
      <div>支付单：{{ info.paymentNo }}</div>
      <div>订单：{{ info.orderNo }}</div>
      <div>金额：{{ formatMoney(info.amount) }}</div>
      <div>状态：{{ info.status }}</div>
      <div class="row">
        <button :disabled="!info.canPay" @click="pay('SUCCESS')">模拟支付成功</button>
        <button :disabled="!info.canPay" @click="pay('FAIL')">模拟支付失败</button>
      </div>
    </div>
    <div v-else>加载中...</div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { sandboxInfo, sandboxPay } from '../api/payment'
import { formatMoney } from '../utils/money'

const route = useRoute()
const router = useRouter()
const info = ref(null)
async function load() {
  try { info.value = await sandboxInfo(route.params.paymentNo) } catch (e) { /* handled */ }
}
async function pay(result) {
  try {
    const data = await sandboxPay(route.params.paymentNo, result)
    if (data.result === 'SUCCESS') router.push(`/orders/${info.value.orderNo}`)
    else await load()
  } catch (e) { /* handled */ }
}
onMounted(load)
</script>
